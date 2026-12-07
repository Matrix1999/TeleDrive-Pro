package com.drdisagree.teledrive.core.sharing

import com.drdisagree.teledrive.core.accounts.ProfileRuntime
import android.content.Context
import com.drdisagree.teledrive.core.crypto.CryptoKeys
import com.drdisagree.teledrive.core.crypto.KeyBackupCodec
import com.drdisagree.teledrive.core.crypto.StreamCrypto
import com.drdisagree.teledrive.core.crypto.WrappedKeyRepository
import com.drdisagree.teledrive.core.telegram.RemoteDocument
import com.drdisagree.teledrive.core.telegram.TelegramAuthState
import com.drdisagree.teledrive.core.telegram.TelegramClient
import com.drdisagree.teledrive.core.telegram.TelegramDownloadEvent
import com.drdisagree.teledrive.core.telegram.TelegramUploadEvent
import com.drdisagree.teledrive.domain.model.DriveFile
import com.drdisagree.teledrive.domain.repository.SettingsRepository
import java.io.File
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal class ShareRecoveryNeedsPassphrase : IllegalStateException("Sharing recovery passphrase required")

/** Cloud writes are confirmed before the local share registry is updated. Never overwrite an
 * unreadable backup, and never place a recovery secret in the manifest itself. */
internal class ShareRecovery(
    private val context: Context,
    private val store: ShareStore,
    private val telegram: TelegramClient,
    private val settings: SettingsRepository,
    private val keys: WrappedKeyRepository,
    crypto: StreamCrypto
) {
    private val codec = ShareRecoveryCodec(crypto)
    private val mutex = Mutex()

    suspend fun restore(chatId: Long, progress: suspend (String) -> Unit = {}) = mutex.withLock {
        val state = load(chatId, progress)
        progress("Applying recovered sharing settings")
        apply(chatId, state)
    }

    suspend fun configure(chatId: Long, cloudflare: Boolean, domain: String,
        progress: suspend (String) -> Unit = {}) = mutex.withLock {
        val state = load(chatId, progress)
        val normalized = if (domain.isBlank()) "" else requireNotNull(ShareStore.normalizeDomain(domain))
        require(!cloudflare || normalized.isNotBlank())
        val delta = ShareRecoveryManifest(chatId = chatId,
            settings = ShareRecoverySettings(cloudflare, normalized))
        if (state.settings == delta.settings) {
            progress("Applying verified sharing settings")
            apply(chatId, state)
        } else {
            progress("Uploading encrypted sharing settings")
            commit(chatId, state, delta)
        }
    }

    suspend fun save(chatId: Long, file: DriveFile, expires: Long, policy: ShareAccessPolicy? = null, replaceToken: Boolean = false): ShareLink = mutex.withLock {
        require(file.chatId == chatId && !file.isTrashed && file.hasRemoteCopy)
        val message = requireNotNull(file.messageId)
        val state = load(chatId)
        val existing = state.links.lastOrNull {
            !it.revoked && it.fileId == file.id && it.messageId == message
        }
        val chosenPolicy = policy ?: existing?.policy ?: ShareAccessPolicy()
        require(chosenPolicy.valid())
        require(!(chosenPolicy.passwordProtected || chosenPolicy.restricted || !chosenPolicy.allowDownload) || state.settings?.cloudflare == true) { "Password protection requires HTTPS sharing." }
        val reuse = existing?.takeIf { !replaceToken && it.policy == chosenPolicy }
        val record = ShareRecoveryLink(
            reuse?.token ?: UUID.randomUUID().toString().replace("-", ""),
            file.id, chatId, message, expires, policy = chosenPolicy, displayName = file.name
        )
        val superseded = state.links.filter { !it.revoked && it.fileId == file.id && it.token != record.token }
            .map { it.copy(revoked = true) }
        val delta = ShareRecoveryManifest(version = maxOf(state.version, chosenPolicy.journalVersion),
            chatId = chatId, links = superseded + record)
        publish(chatId, delta)
        if (reuse == null) store.initializeQuota(record)
        apply(chatId, mergeShareRecovery(state, delta))
        requireNotNull(store.find(record.token))
    }

    suspend fun revoke(chatId: Long, file: DriveFile) = mutex.withLock {
        require(file.chatId == chatId)
        val state = load(chatId)
        val records = state.links.filter { !it.revoked && it.fileId == file.id }
            .map { it.copy(revoked = true) }
        if (records.isNotEmpty()) {
            commit(chatId, state, ShareRecoveryManifest(version = state.version, chatId = chatId, links = records))
        } else apply(chatId, state)
    }

    suspend fun revokeToken(chatId: Long, token: String) = mutex.withLock {
        val state = load(chatId)
        val record = state.links.firstOrNull { it.token == token && !it.revoked } ?: return@withLock
        commit(chatId, state, ShareRecoveryManifest(version = state.version, chatId = chatId,
            links = listOf(record.copy(revoked = true))))
    }

    private suspend fun checkDrive(chatId: Long) {
        check(telegram.authState.value == TelegramAuthState.Ready &&
            settings.preferences.first().storageChatId == chatId) { "Select the drive again." }
    }

    private fun contentKey(): ByteArray = keys.get(CryptoKeys.CONTENT)?.copyOf()
        ?: throw ShareRecoveryNeedsPassphrase()

    private suspend fun load(chatId: Long, progress: suspend (String) -> Unit = {}): ShareRecoveryManifest {
        checkDrive(chatId)
        val key = contentKey()
        try {
            val documents = mutableListOf<RemoteDocument>()
            var backupFound = false
            var cursor = 0L
            var pages = 0
            do {
                progress("Checking Telegram recovery history · page ${++pages}")
                val page = telegram.fetchDocuments(chatId, cursor, 100)
                for (document in page.documents) {
                    if (document.fileName == KeyBackupCodec.BACKUP_FILE_NAME ||
                        document.caption.startsWith("#teledrive-keybackup")) backupFound = true
                    if (document.fileName == ShareRecoveryManifest.FILE_NAME ||
                        document.caption.startsWith(ShareRecoveryManifest.MARKER)) documents += document
                }
                val next = page.nextFromMessageId
                check(next == 0L || next != cursor) { "Could not finish recovery lookup." }
                cursor = next
            } while (cursor != 0L)
            if (!backupFound) throw ShareRecoveryNeedsPassphrase()
            var state = ShareRecoveryManifest(chatId = chatId)
            val ordered = documents.distinctBy { it.messageId }.sortedBy { it.messageId }
            for ((index, document) in ordered.withIndex()) {
                progress("Restoring encrypted records · ${index + 1} / ${ordered.size}")
                var path: String? = null
                telegram.downloadDocument(document.remoteFileId).collect { event ->
                    if (event is TelegramDownloadEvent.Completed) path = event.localPath
                }
                val file = path?.let(::File) ?: error("Sharing recovery download incomplete.")
                val delta = codec.decode(key, chatId, file.readBytes())
                val domain = delta.settings?.domain
                require(domain.isNullOrBlank() || ShareStore.normalizeDomain(domain) == domain)
                require(delta.settings?.cloudflare != true || !domain.isNullOrBlank())
                state = mergeShareRecovery(state, delta)
            }
            // Only migrate local legacy records when no cloud journal exists. Otherwise the cloud
            // is authoritative, including tombstones, so a stale local token cannot be revived.
            if (documents.isEmpty()) {
                val legacy = store.legacySnapshot(chatId)
                if (legacy.links.isNotEmpty() || legacy.settings != null) {
                    progress("Uploading recovered legacy sharing settings")
                    publish(chatId, legacy)
                    state = legacy
                }
            }
            checkDrive(chatId)
            return state
        } finally {
            key.fill(0)
        }
    }

    private suspend fun commit(chatId: Long, state: ShareRecoveryManifest, delta: ShareRecoveryManifest) {
        publish(chatId, delta)
        apply(chatId, mergeShareRecovery(state, delta))
    }

    private suspend fun apply(chatId: Long, state: ShareRecoveryManifest) {
        checkDrive(chatId)
        store.replaceRecovered(chatId, state)
    }

    private suspend fun publish(chatId: Long, manifest: ShareRecoveryManifest) {
        checkDrive(chatId)
        val key = contentKey()
        val staging = File.createTempFile("share-recovery-", ".bin", ProfileRuntime.cache(context))
        try {
            staging.writeBytes(codec.encode(key, manifest))
            var completed = false
            telegram.uploadDocument(chatId, staging.absolutePath, ShareRecoveryManifest.FILE_NAME,
                "application/octet-stream", ShareRecoveryManifest.MARKER).collect { event ->
                if (event is TelegramUploadEvent.Completed) completed = true
            }
            check(completed) { "Sharing recovery upload incomplete." }
        } finally {
            key.fill(0)
            staging.delete()
        }
    }
}
