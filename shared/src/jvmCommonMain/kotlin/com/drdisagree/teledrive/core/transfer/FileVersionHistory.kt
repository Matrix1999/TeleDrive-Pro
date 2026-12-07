package com.drdisagree.teledrive.core.transfer

import com.drdisagree.teledrive.core.files.FileNameUtils
import com.drdisagree.teledrive.core.telegram.TelegramClient
import com.drdisagree.teledrive.data.local.dao.FileDao
import com.drdisagree.teledrive.data.local.entity.FileEntity
import com.drdisagree.teledrive.data.remote.telegram.ManifestCodec
import com.drdisagree.teledrive.data.remote.telegram.ExtraFields
import com.drdisagree.teledrive.data.repository.FolderPathResolver
import com.drdisagree.teledrive.data.repository.FileBase
import com.drdisagree.teledrive.domain.model.BackupState
import java.util.UUID
import kotlinx.serialization.json.JsonPrimitive

/** Version copies have a distinct identity, not a second message with the live file's manifest. */
internal suspend fun savePreviousVersion(
    entity: FileEntity, chat: Long, telegram: TelegramClient, dao: FileDao,
    codec: ManifestCodec, folders: FolderPathResolver
) {
    val oldMessage = requireNotNull(entity.messageId)
    require(entity.chatId == chat && entity.partCount == 0)
    val id = UUID.nameUUIDFromBytes("teledrive-version:$chat:$oldMessage".toByteArray()).toString()
    if (dao.byId(id)?.let { it.chatId == chat && it.messageId != null } == true) return
    val old = telegram.getDocument(chat, oldMessage) ?: error("Previous version could not be verified")
    val manifest = codec.decode(old.caption) ?: error("Previous version metadata unavailable")
    require(manifest.fileId == entity.id && !manifest.isPart && manifest.encrypted == entity.isEncrypted)
    val path = "Version history"
    val folder = folders.resolveOrCreate(path, chatId = chat)
    val original = manifest.name
    val extension = original.substringAfterLast('.', "").takeIf { '.' in original && it.isNotEmpty() }
    val stem = if (extension == null) original else original.substringBeforeLast('.')
    val versionName = FileNameUtils.sanitize(stem.take(120) + " [version ${old.dateSeconds}]" +
        (extension?.let { ".$it" } ?: ""))
    val version = manifest.copy(fileId = id, name = versionName, folderPath = path, folderId = folder,
        archived = true, favorite = false, hidden = false, trashedAt = null, iconFileId = null,
        extra = manifest.extra + ("versionOf" to JsonPrimitive(entity.id)))
    val copied = telegram.copyDocument(chat, old.remoteFileId,
        if (version.encrypted) "$id.tde" else versionName,
        if (version.encrypted) "application/octet-stream" else version.mimeType,
        codec.encode(version, version.encrypted))
    dao.upsert(entity.copy(id = id, folderId = folder, name = versionName, localPath = null,
        contentHash = version.contentHash, sizeBytes = version.sizeBytes, mimeType = version.mimeType,
        chatId = chat, messageId = copied.messageId, remoteFileId = copied.remoteFileId,
        remoteUniqueId = copied.uniqueFileId, backupState = BackupState.BACKED_UP,
        isArchived = true, isHidden = false, isFavorite = false, isAvailableOffline = false,
        trashedAt = null, preTrashFolderId = null, pendingPublish = false, partCount = 0,
        iconFileId = null, createdAt = version.createdAt, modifiedAt = version.modifiedAt,
        addedAt = System.currentTimeMillis(), manifestExtra = ExtraFields.toText(version.extra),
        remoteBase = FileBase.of(version).toText()))
}
