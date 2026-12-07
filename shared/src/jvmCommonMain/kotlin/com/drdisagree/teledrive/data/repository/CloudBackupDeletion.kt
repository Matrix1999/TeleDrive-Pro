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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal object BackupScanGate { val mutex = Mutex() }

data class CloudDeletionResult(val removed: Int = 0, val failed: Int = 0, val message: String? = null)

enum class CloudDeletionPhase { PREPARING, DELETING, FINALIZING, FINISHED }

data class CloudDeletionProgress(
    val phase: CloudDeletionPhase = CloudDeletionPhase.PREPARING,
    val total: Int = 0,
    val removed: Int = 0,
    val failed: Int = 0,
    val currentName: String? = null,
    val message: String? = null
) {
    val running: Boolean get() = phase != CloudDeletionPhase.FINISHED
    val processed: Int get() = removed + failed
    val remaining: Int get() = (total - processed).coerceAtLeast(0)
    val fraction: Float get() = if (total == 0) 0f else (processed.toFloat() / total).coerceIn(0f, 1f)
}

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
    private val tombstones: FolderTombstoneDao,
    private val checkpointStore: CloudDeletionCheckpointStore? = null
) {
    private val lock = Mutex()

    private val _progress = MutableStateFlow<CloudDeletionProgress?>(null)
    val progress = _progress.asStateFlow()

    fun dismissProgress() {
        val current = _progress.value
        if (current != null && !current.running) _progress.compareAndSet(current, null)
    }

    private fun finish(result: CloudDeletionResult) {
        _progress.value = (_progress.value ?: CloudDeletionProgress()).copy(
            phase = CloudDeletionPhase.FINISHED, removed = result.removed, failed = result.failed,
            currentName = null, message = result.message
        )
    }

    suspend fun checkpoint(chat: Long): CloudDeletionCheckpoint? =
        if (activeChannel.id() == chat) checkpointStore?.read(chat) else null

    suspend fun discardCheckpoint(chat: Long) = lock.withLock {
        check(activeChannel.id() == chat)
        checkpointStore?.clear(chat)
    }

    suspend fun resumeCheckpoint(chat: Long): CloudDeletionResult {
        val saved = checkpoint(chat) ?: return CloudDeletionResult(message = "No interrupted deletion.")
        return remove(saved.pending.keys, emptySet(), false, saved)
    }

    suspend fun remove(fileIds: Set<String>, folderIds: Set<String>, all: Boolean): CloudDeletionResult =
        remove(fileIds, folderIds, all, null)

    private suspend fun remove(fileIds: Set<String>, folderIds: Set<String>, all: Boolean,
        resume: CloudDeletionCheckpoint?): CloudDeletionResult {
        if (!lock.tryLock()) return CloudDeletionResult(message = "A Telegram deletion is already running.")
        _progress.value = CloudDeletionProgress()
        try {
            val result = BackupScanGate.mutex.withLock { removeLocked(fileIds, folderIds, all, resume) }
            finish(result)
            return result
        } catch (e: CancellationException) {
            val current = _progress.value ?: CloudDeletionProgress()
            finish(CloudDeletionResult(current.removed, current.failed, "Deletion interrupted. Refresh the drive to verify remaining files."))
            throw e
        } catch (e: Exception) {
            val current = _progress.value ?: CloudDeletionProgress()
            val result = CloudDeletionResult(current.removed, current.failed,
                "Deletion interrupted. Some changes may not be indexed yet. Refresh the drive before retrying.")
            finish(result)
            return result
        } finally {
            lock.unlock()
        }
    }

    private suspend fun messageIds(entity: com.drdisagree.teledrive.data.local.entity.FileEntity, chat: Long): List<Long> =
        (listOfNotNull(entity.messageId) +
            parts.partsOfAll(listOf(entity.id)).filter { it.chatId == chat }.mapNotNull { it.messageId } +
            listOfNotNull(entity.iconFileId?.substringAfter(":", "")?.toLongOrNull())).distinct().sorted()

    private suspend fun removeLocked(fileIds: Set<String>, folderIds: Set<String>, all: Boolean, resume: CloudDeletionCheckpoint?): CloudDeletionResult {
        val chat = activeChannel.id() ?: return CloudDeletionResult(message = "Select a Telegram drive first.")
        if (resume != null && (resume.chatId != chat || checkpointStore?.read(chat) != resume))
            return CloudDeletionResult(message = "Deletion checkpoint changed. Reload the checkpoint.")
        if (resume == null && checkpointStore?.read(chat) != null)
            return CloudDeletionResult(message = "An interrupted deletion is saved. Review it in Cloud tools before starting another.")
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
            (all || it.id in fileIds || it.folderId in tree || it.preTrashFolderId in tree) &&
                (resume == null || it.id in resume.pending)
        }
        if (resume != null && candidates.size != resume.pending.size)
            return CloudDeletionResult(message = "Some saved files changed or disappeared. Refresh and discard the old checkpoint before choosing a new selection.")
        _progress.value = CloudDeletionProgress(total = candidates.size)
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
        val identities = candidates.associate { item -> item.id to messageIds(item, chat) }
        if (identities.values.any { it.isEmpty() } || (resume != null && identities != resume.pending))
            return CloudDeletionResult(message = "Some saved Telegram message identities changed. No deletion was performed.")
        var saved = resume ?: CloudDeletionCheckpoint(chat, identities, candidates.size)
        checkpointStore?.write(saved)
        var removed = 0
        var failed = 0
        // Individual batches preserve truthful progress if the connection is interrupted.
        for (entity in candidates) {
            if (activeChannel.id() != chat || settings.preferences.first().storageChatId != chat) {
                return CloudDeletionResult(removed, failed, "Drive changed. Remaining backups were not deleted.")
            }
            _progress.value = CloudDeletionProgress(CloudDeletionPhase.DELETING, candidates.size, removed, failed, entity.name)
            val current = fileDao.byId(entity.id)
            val messages = if (current?.chatId == chat) messageIds(current, chat) else emptyList()
            if (messages.isEmpty() || messages != saved.pending[entity.id]) {
                failed++
                _progress.value = CloudDeletionProgress(CloudDeletionPhase.DELETING, candidates.size, removed, failed)
                continue
            }
            try {
                telegram.deleteMessages(chat, messages)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                failed++
                _progress.value = CloudDeletionProgress(CloudDeletionPhase.DELETING, candidates.size, removed, failed)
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
            saved = saved.copy(pending = saved.pending - entity.id, removed = saved.removed + 1)
            checkpointStore?.write(saved)
            _progress.value = CloudDeletionProgress(CloudDeletionPhase.DELETING, candidates.size, removed, failed)
        }
        _progress.value = CloudDeletionProgress(CloudDeletionPhase.FINALIZING, candidates.size, removed, failed)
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
        if (saved.pending.isEmpty()) checkpointStore?.clear(chat)
        return CloudDeletionResult(removed, failed)
    }
}
