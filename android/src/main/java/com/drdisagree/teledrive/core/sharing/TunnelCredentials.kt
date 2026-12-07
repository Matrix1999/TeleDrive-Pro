package com.drdisagree.teledrive.core.sharing

import com.drdisagree.teledrive.core.accounts.ProfileRuntime
import android.content.Context
import android.util.AtomicFile
import com.drdisagree.teledrive.core.crypto.CredentialCipher
import java.io.File
import java.security.MessageDigest

/** Device-only, drive/hostname-scoped credentials. Never part of the Telegram journal. */
internal class TunnelCredentials(context: Context, private val cipher: CredentialCipher) {
    private val directory = File(ProfileRuntime.noBackup(context), "tunnel_credentials")

    private fun file(chatId: Long, domain: String): AtomicFile {
        require(chatId != 0L && ShareStore.normalizeDomain(domain) == domain)
        val id = MessageDigest.getInstance("SHA-256")
            .digest("$chatId:$domain".toByteArray())
            .joinToString("") { "%02x".format(it) }
        return AtomicFile(File(directory, "$id.bin"))
    }

    fun has(chatId: Long, domain: String): Boolean =
        runCatching { file(chatId, domain).baseFile.exists() }.getOrDefault(false)

    fun read(chatId: Long, domain: String): String? {
        val file = file(chatId, domain)
        if (!file.baseFile.exists()) return null
        val bytes = cipher.decrypt(file.readFully())
        return try { bytes.decodeToString().also { require(validToken(it)) } }
        finally { bytes.fill(0) }
    }

    fun save(chatId: Long, domain: String, token: String) {
        require(validToken(token)) { "Paste the Cloudflare connector token only." }
        check(directory.isDirectory || directory.mkdirs())
        val bytes = token.toByteArray()
        val sealed = try { cipher.encrypt(bytes) } finally { bytes.fill(0) }
        val file = file(chatId, domain)
        val stream = file.startWrite()
        try {
            stream.write(sealed)
            file.finishWrite(stream)
        } catch (e: Exception) {
            file.failWrite(stream)
            throw e
        }
    }

    fun forget(chatId: Long, domain: String) = file(chatId, domain).delete()

    companion object {
        fun validToken(token: String): Boolean =
            token.length in 32..16384 && token.all { it in 'a'..'z' || it in 'A'..'Z' ||
                it in '0'..'9' || it == '+' || it == '/' || it == '=' || it == '-' || it == '_' }
    }
}
