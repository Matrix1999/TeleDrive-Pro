package com.drdisagree.teledrive.core.sharing

import android.content.Context
import android.util.AtomicFile
import com.drdisagree.teledrive.core.accounts.ProfileRuntime
import com.drdisagree.teledrive.core.crypto.*
import com.drdisagree.teledrive.core.telegram.*
import com.drdisagree.teledrive.domain.repository.SettingsRepository
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString

internal class CloudToolsStore(
    private val context: Context, private val cipher: CredentialCipher,
    private val crypto: StreamCrypto, private val keys: WrappedKeyRepository,
    private val telegram: TelegramClient, private val settings: SettingsRepository
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val mutex = Mutex()
    private fun file(chat: Long) = AtomicFile(File(ProfileRuntime.noBackup(context), "tools-$chat.bin"))
    private suspend fun checkDrive(chat: Long) {
        check(chat != 0L && settings.preferences.first().storageChatId == chat)
    }
    private fun decode(bytes: ByteArray, chat: Long): CloudToolsManifest =
        json.decodeFromString<CloudToolsManifest>(bytes.decodeToString()).validate(chat)

    suspend fun local(chat: Long): CloudToolsManifest = mutex.withLock {
        checkDrive(chat)
        readLocal(chat)
    }
    private fun readLocal(chat: Long): CloudToolsManifest {
        val target = file(chat)
        if (!target.baseFile.exists()) return CloudToolsManifest(chat)
        val clear = cipher.decrypt(target.readFully())
        return try { decode(clear, chat) } finally { clear.fill(0) }
    }
    private fun writeLocal(value: CloudToolsManifest) {
        val clear = json.encodeToString(value.validate(value.chatId)).encodeToByteArray()
        val sealed = try { cipher.encrypt(clear) } finally { clear.fill(0) }
        val target = file(value.chatId)
        val stream = target.startWrite()
        try { stream.write(sealed); target.finishWrite(stream) }
        catch (e: Exception) { target.failWrite(stream); throw e }
    }
    suspend fun edit(chat: Long, transform: (CloudToolsManifest) -> CloudToolsManifest): CloudToolsManifest = mutex.withLock {
        checkDrive(chat)
        transform(readLocal(chat)).validate(chat).also { writeLocal(it) }
    }
    private suspend fun latest(chat: Long, key: ByteArray): CloudToolsManifest? {
        checkDrive(chat)
        check(telegram.authState.value == TelegramAuthState.Ready)
        var cursor = 0L
        var found: RemoteDocument? = null
        var backup = false
        do {
            val page = telegram.fetchDocuments(chat, cursor, 100)
            for (doc in page.documents) {
                if (doc.fileName == KeyBackupCodec.BACKUP_FILE_NAME) backup = true
                if ((doc.fileName == CloudToolsManifest.FILE_NAME || doc.caption.startsWith(CloudToolsManifest.MARKER))
                    && (found == null || doc.messageId > found.messageId)) found = doc
            }
            val next = page.nextFromMessageId
            check(next == 0L || next != cursor)
            cursor = next
            if (backup && found != null) break
        } while (cursor != 0L)
        check(backup) { "Set or restore your recovery passphrase first." }
        val doc = found ?: return null
        check(doc.sizeBytes in 1..MAX_BYTES)
        var path: String? = null
        telegram.downloadDocument(doc.remoteFileId).collect { if (it is TelegramDownloadEvent.Completed) path = it.localPath }
        val source = File(requireNotNull(path))
        check(source.length() in 1..MAX_BYTES)
        val clear = crypto.decryptBytes(key, source.readBytes())
        return try { decode(clear, chat) } finally { clear.fill(0) }
    }
    suspend fun upload(chat: Long) = mutex.withLock {
        checkDrive(chat)
        val key = keys.get(CryptoKeys.CONTENT)?.copyOf() ?: error("Restore recovery passphrase first.")
        try {
            // Refuse to overwrite an unreadable snapshot. Uploads are explicitly user-directed.
            latest(chat, key)
            val state = readLocal(chat).copy(preferences = PortableSettings.from(settings.preferences.first()))
            val clear = json.encodeToString(state).encodeToByteArray()
            val encrypted = try { crypto.encryptBytes(key, clear) } finally { clear.fill(0) }
            check(encrypted.size.toLong() <= MAX_BYTES)
            val temp = File.createTempFile("tools-", ".bin", ProfileRuntime.cache(context))
            try {
                temp.writeBytes(encrypted)
                checkDrive(chat)
                var completed = false
                telegram.uploadDocument(chat, temp.absolutePath, CloudToolsManifest.FILE_NAME,
                    "application/octet-stream", CloudToolsManifest.MARKER).collect {
                    if (it is TelegramUploadEvent.Completed) completed = true
                }
                check(completed)
            } finally { temp.delete() }
        } finally { key.fill(0) }
    }
    suspend fun restore(chat: Long): CloudToolsManifest = mutex.withLock {
        checkDrive(chat)
        val key = keys.get(CryptoKeys.CONTENT)?.copyOf() ?: error("Restore recovery passphrase first.")
        val remote = try { latest(chat, key) ?: error("No settings snapshot found.") } finally { key.fill(0) }
        checkDrive(chat)
        settings.update { prefs ->
            check(prefs.storageChatId == chat)
            remote.preferences?.applyTo(prefs) ?: prefs
        }
        writeLocal(remote)
        remote
    }
    companion object { private const val MAX_BYTES = 8L * 1024 * 1024 }
}
