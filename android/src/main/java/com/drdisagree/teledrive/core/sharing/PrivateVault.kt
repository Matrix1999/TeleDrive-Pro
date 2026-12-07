package com.drdisagree.teledrive.core.sharing

import android.content.Context
import com.drdisagree.teledrive.core.accounts.ProfileRuntime
import com.drdisagree.teledrive.core.crypto.PassphraseKdf
import com.drdisagree.teledrive.core.crypto.StreamCrypto
import com.drdisagree.teledrive.core.files.DownloadWriter
import com.drdisagree.teledrive.core.files.FileNameUtils
import com.drdisagree.teledrive.core.media.MediaSourceFactory
import com.drdisagree.teledrive.core.telegram.*
import com.drdisagree.teledrive.domain.model.DriveFile
import com.drdisagree.teledrive.domain.repository.SettingsRepository
import java.io.File
import java.io.InputStream
import java.util.Base64
import java.util.UUID
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString
import kotlin.coroutines.ContinuationInterceptor

@Serializable
internal data class VaultMetadata(val id: String, val name: String, val mime: String, val size: Long, val chat: Long)
internal data class VaultEntry(val metadata: VaultMetadata, val document: RemoteDocument, val salt: String)
internal class VaultSession(val chat: Long, internal val keys: MutableMap<String, ByteArray>,
    internal val salt: String, val entries: List<VaultEntry>) : AutoCloseable {
    override fun close() { keys.values.forEach { it.fill(0) }; keys.clear() }
}

internal class PrivateVault(
    private val context: Context, private val telegram: TelegramClient,
    private val sources: MediaSourceFactory, private val writer: DownloadWriter,
    private val settings: SettingsRepository, private val crypto: StreamCrypto
) {
    private val b64 = Base64.getUrlEncoder().withoutPadding()
    private val decoder = Base64.getUrlDecoder()
    private val json = Json { ignoreUnknownKeys = true }
    private suspend fun checkDrive(chat: Long) {
        check(telegram.authState.value == TelegramAuthState.Ready &&
            settings.preferences.first().storageChatId == chat)
    }
    private fun subkey(master: ByteArray, purpose: String): ByteArray =
        Mac.getInstance("HmacSHA256").run {
            init(SecretKeySpec(master, "HmacSHA256")); doFinal(purpose.toByteArray())
        }
    private fun decode(master: ByteArray, payload: String): VaultMetadata {
        val key = subkey(master, "vault-metadata-v1")
        try {
            val clear = crypto.decryptBytes(key, decoder.decode(payload))
            return try { json.decodeFromString<VaultMetadata>(clear.decodeToString()) } finally { clear.fill(0) }
        } finally { key.fill(0) }
    }
    suspend fun unlock(chat: Long, password: CharArray): VaultSession {
        require(password.size in 12..256)
        checkDrive(chat)
        val keys = mutableMapOf<String, ByteArray>()
        val entries = mutableListOf<VaultEntry>()
        val kdf = PassphraseKdf()
        try {
            var cursor = 0L
            do {
                val page = telegram.fetchDocuments(chat, cursor, 100)
                for (doc in page.documents.filter { it.caption.startsWith(MARKER) }) {
                    currentCoroutineContext().ensureActive()
                    val fields = doc.caption.removePrefix(MARKER).split(':', limit = 2)
                    require(fields.size == 2)
                    val salt = fields[0]
                    val key = keys.getOrPut(salt) {
                        val raw = decoder.decode(salt)
                        require(raw.size == 16)
                        kdf.deriveKey(password, raw)
                    }
                    val meta = decode(key, fields[1])
                    require(meta.chat == chat && meta.size >= 0 && meta.id.matches(Regex("[0-9a-f-]{36}")) &&
                        doc.fileName == "td-vault-${meta.id}.bin" && doc.sizeBytes == crypto.storedSize(meta.size))
                    entries += VaultEntry(meta, doc, salt)
                }
                val next = page.nextFromMessageId
                check(next == 0L || next != cursor)
                cursor = next
            } while (cursor != 0L)
            val salt = keys.keys.firstOrNull() ?: b64.encodeToString(kdf.newSalt()).also {
                keys[it] = kdf.deriveKey(password, decoder.decode(it))
            }
            checkDrive(chat)
            return VaultSession(chat, keys, salt, entries.distinctBy { it.metadata.id }.sortedBy { it.metadata.name })
        } catch (e: Throwable) {
            keys.values.forEach { it.fill(0) }
            throw e
        }
    }

    suspend fun add(session: VaultSession, file: DriveFile): VaultEntry {
        checkDrive(session.chat)
        require(file.chatId == session.chat && file.hasRemoteCopy && !file.isTrashed)
        val storedSize = crypto.storedSize(file.sizeBytes)
        val limits = telegram.getLimits()
        require(storedSize <= limits.maxFileBytes) { "Vault copy exceeds Telegram's single-document limit." }
        val cache = ProfileRuntime.cache(context)
        require(cache.usableSpace > storedSize + 32L * 1024 * 1024) { "Insufficient staging space." }
        val master = requireNotNull(session.keys[session.salt])
        val meta = VaultMetadata(UUID.randomUUID().toString(), file.name, file.mimeType, file.sizeBytes, session.chat)
        val metadataKey = subkey(master, "vault-metadata-v1")
        val clear = json.encodeToString(meta).toByteArray()
        val payload = try { b64.encodeToString(crypto.encryptBytes(metadataKey, clear)) }
            finally { metadataKey.fill(0); clear.fill(0) }
        val caption = MARKER + session.salt + ":" + payload
        require(caption.length <= limits.maxCaptionLength)
        val bodyKey = subkey(master, "vault-file-v1:${meta.id}")
        val stage = File.createTempFile("vault-", ".bin", cache)
        try {
            val coroutine = currentCoroutineContext()
            val source = sources.sourceFor(file) ?: error("Source unavailable or locked")
            source.use {
                require(it.size() == file.sizeBytes)
                var offset = 0L
                val input = object : InputStream() {
                    override fun read(): Int {
                        val byte = ByteArray(1)
                        return if (read(byte, 0, 1) < 0) -1 else byte[0].toInt() and 255
                    }
                    override fun read(bytes: ByteArray, start: Int, length: Int): Int {
                        if (length == 0) return 0
                        coroutine.ensureActive()
                        if (offset == meta.size) return -1
                        val chunk = runBlocking(coroutine.minusKey(ContinuationInterceptor)) {
                            source.read(offset, minOf(length.toLong(), meta.size - offset).toInt())
                        }
                        require(chunk.isNotEmpty() && chunk.size <= length)
                        chunk.copyInto(bytes, start)
                        offset += chunk.size
                        chunk.fill(0)
                        return chunk.size
                    }
                }
                stage.outputStream().buffered().use { out -> crypto.encryptStream(bodyKey, input, out) }
                require(offset == meta.size && stage.length() == storedSize)
            }
            checkDrive(session.chat)
            var remote: RemoteDocument? = null
            telegram.uploadDocument(session.chat, stage.absolutePath, "td-vault-${meta.id}.bin",
                "application/octet-stream", caption).collect {
                if (it is TelegramUploadEvent.Completed) remote = it.document
            }
            val doc = requireNotNull(remote)
            require(doc.chatId == session.chat && doc.sizeBytes == storedSize)
            return VaultEntry(meta, doc, session.salt)
        } finally { bodyKey.fill(0); stage.delete() }
    }

    suspend fun restore(session: VaultSession, entry: VaultEntry): String {
        checkDrive(session.chat)
        require(entry.metadata.chat == session.chat)
        val master = requireNotNull(session.keys[entry.salt])
        val key = subkey(master, "vault-file-v1:${entry.metadata.id}")
        try {
            val doc = telegram.getDocument(session.chat, entry.document.messageId) ?: error("Vault file unavailable")
            require(doc.uniqueFileId == entry.document.uniqueFileId && doc.sizeBytes == crypto.storedSize(entry.metadata.size))
            var path: String? = null
            telegram.downloadDocument(doc.remoteFileId).collect {
                if (it is TelegramDownloadEvent.Completed) path = it.localPath
            }
            val file = File(requireNotNull(path))
            require(file.length() == doc.sizeBytes)
            checkDrive(session.chat)
            val job = currentCoroutineContext()
            return requireNotNull(writer.write(FileNameUtils.sanitize(entry.metadata.name),
                entry.metadata.mime, "Private vault exports") { output ->
                var written = 0L
                val counted = object : java.io.OutputStream() {
                    override fun write(b: Int) { job.ensureActive(); output.write(b); written++ }
                    override fun write(b: ByteArray, off: Int, len: Int) {
                        job.ensureActive(); require(written + len <= entry.metadata.size)
                        output.write(b, off, len); written += len
                    }
                }
                file.inputStream().buffered().use { crypto.decryptStream(key, it, counted) }
                require(written == entry.metadata.size)
            })
        } finally { key.fill(0) }
    }
    companion object { const val MARKER = "#teledrive-vault-v1:" }
}
