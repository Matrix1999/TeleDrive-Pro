package com.drdisagree.teledrive.data.repository

import com.drdisagree.teledrive.core.telegram.TelegramClient
import com.drdisagree.teledrive.core.publish.PublishScheduler
import com.drdisagree.teledrive.data.local.dao.*
import com.drdisagree.teledrive.data.local.entity.ExclusionEntity
import com.drdisagree.teledrive.domain.model.ExclusionType
import com.drdisagree.teledrive.domain.model.BackupState
import com.drdisagree.teledrive.domain.repository.SettingsRepository
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal object BackupScanGate { val mutex = Mutex() }

data class CloudDeletionResult(val removed: Int = 0, val failed: Int = 0, val message: String? = null)

/** Never invokes a local-file or thumbnail deleter. Only the selected drive is eligible. */
class CloudBackupDeletion(
    private val activeChannel: ActiveChannel,
    private val telegram: TelegramClient,
    private val fileDao: FileDao,
    private val folderDao: FolderDao,
    private val parts: FilePartDao,
    private val backups: BackupDao,
    private val transfers: TransferDao,
    private val exclusions: ExclusionDao,
    private val settings: SettingsRepository,
    private val publish: PublishScheduler,
    private val tombstones: FolderTombstoneDao
) {
    private val lock = Mutex()

    suspend fun remove(fileIds: Set<String>, folderIds: Set<String>, all: Boolean): CloudDeletionResult =
        lock.withLock {
            BackupScanGate.mutex.withLock {
                removeLocked(fileIds, folderIds, all)
            }
        }

    private suspend fun removeLocked(fileIds: Set<String>, folderIds: Set<String>, all: Boolean): CloudDeletionResult {
        val chat = activeChannel.id() ?: return CloudDeletionResult(message = "Select a Telegram drive first.")
        // Do not race a queued, paused or running transfer against destructive changes.
        if (backups.activeSession() != null || transfers.hasUnfinishedWork()) {
            return CloudDeletionResult(message = "Finish or cancel active and paused transfers before deleting cloud backups.")
        }
        val folders = folderDao.allFolders(chat).filter { it.chatId == chat }
        val tree = folderIds.toMutableSet()
        if (all) tree.addAll(folders.map { it.id })
        var changed: Boolean
        do {
            changed = false
            folders.forEach { if (it.parentId in tree && tree.add(it.id)) changed = true }
        } while (changed)
        val candidates = fileDao.cloudDeletionCandidates(chat).filter {
            all || it.id in fileIds || it.folderId in tree || it.preTrashFolderId in tree
        }
        if (candidates.isEmpty()) return CloudDeletionResult(message = "No Telegram backups in this selection.")

        // Exclude known source paths before remote deletion, including files whose
        // ordinary local copy was previously detached. Rules are visible/removable.
        val paths = candidates.mapNotNull { it.localPath }.toMutableSet()
        candidates.map { it.id }.chunked(400).forEach { batch ->
            paths.addAll(backups.sourcePathsForFiles(batch, chat))
        }
        val existing = exclusions.enabled(chat).filter { it.type == ExclusionType.FILE_PATH && !it.id.startsWith("cancelled-backup:") }.map { it.value }.toSet()
        for (path in paths - existing) {
            exclusions.upsert(ExclusionEntity(UUID.randomUUID().toString(), chat,
                ExclusionType.FILE_PATH, path, true, System.currentTimeMillis()))
        }
        var removed = 0
        var failed = 0
        // Individual batches preserve truthful progress if the connection is interrupted.
        for (entity in candidates) {
            if (activeChannel.id() != chat || settings.preferences.first().storageChatId != chat) {
                return CloudDeletionResult(removed, failed, "Drive changed. Remaining backups were not deleted.")
            }
            val fileParts = parts.partsOfAll(listOf(entity.id))
            val messages = (listOfNotNull(entity.messageId) +
                fileParts.filter { it.chatId == chat }.mapNotNull { it.messageId } +
                listOfNotNull(entity.iconFileId?.substringAfter(":", "")?.toLongOrNull())).distinct()
            if (messages.isEmpty()) continue
            try {
                telegram.deleteMessages(chat, messages)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                failed++
                continue
            }
            parts.deleteFor(listOf(entity.id))
            backups.deleteRecordsForFiles(listOf(entity.id))
            // Remove the drive index entry only. Physical files (including staging
            // and offline copies) are never passed to a filesystem deletion API.
            // Retain known local copies as local-only entries so cache cleanup cannot orphan them.
            if (entity.localPath != null) {
                fileDao.upsert(entity.copy(messageId = null, remoteFileId = null,
                    remoteUniqueId = null, iconFileId = null, partCount = 0,
                    backupState = BackupState.NONE, isEncrypted = false,
                    pendingPublish = false, remoteBase = null))
            } else {
                fileDao.deleteByIds(listOf(entity.id))
            }
            removed++
        }
        if (failed == 0 && tree.isNotEmpty() && activeChannel.id() == chat) {
            // Only remove empty virtual folders, starting with leaves. Folders containing
            // retained local-only entries stay visible and cannot lose their contents.
            val remaining = folders.filter { it.id in tree }.toMutableList()
            var progress: Boolean
            do {
                progress = false
                val leaves = remaining.filter { parent -> remaining.none { it.parentId == parent.id || it.preTrashParentId == parent.id } }
                for (folder in leaves) {
                    if (folderDao.childrenOf(folder.id, chat).isEmpty() &&
                        folderDao.trashedChildrenOf(listOf(folder.id), chat).isEmpty() &&
                        fileDao.countInFolder(folder.id) == 0) {
                        tombstones.upsert(listOf(com.drdisagree.teledrive.data.local.entity.FolderTombstoneEntity(folder.id, chat, System.currentTimeMillis())))
                        folderDao.delete(folder.id)
                        remaining.remove(folder)
                        progress = true
                    }
                }
            } while (progress)
        }
        if (removed > 0) {
            // Invalidate remote index snapshot, without deleting the channel or its recovery documents.
            folderDao.markPendingPublish()
            publish.kick()
        }
        return CloudDeletionResult(removed, failed)
    }
}
