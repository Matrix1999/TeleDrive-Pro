package com.drdisagree.teledrive.core.sharing

import android.content.Context
import com.drdisagree.teledrive.domain.model.DriveFile
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.URI
import java.util.UUID
import org.json.JSONObject

internal class ShareStore(context: Context) {
    private val preferences = context.getSharedPreferences("web_sharing", Context.MODE_PRIVATE)

    val domain: String get() = preferences.getString("domain", "").orEmpty()
    val cloudflare: Boolean get() = preferences.getBoolean("cloudflare", false)

    fun configure(cloudflare: Boolean, domain: String) {
        check(preferences.edit().putBoolean("cloudflare", cloudflare).putString("domain", domain).commit())
    }

    fun baseUrl(): String? = if (cloudflare) domain.ifBlank { null } else localUrl()

    fun localUrl(): String? = runCatching {
        val address = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.toList() }
            .filterIsInstance<Inet4Address>()
            .firstOrNull { it.isSiteLocalAddress }
        address?.hostAddress?.let { "http://$it:$PORT" }
    }.getOrNull()

    fun forFile(id: String): ShareLink? =
        preferences.getString("file:$id", null)?.let(::find)

    fun find(token: String): ShareLink? {
        val value = preferences.getString("link:$token", null) ?: return null
        val json = JSONObject(value)
        return ShareLink(token, json.getString("id"), json.getLong("chat"), json.getLong("message"),
            json.getLong("expires"))
    }

    fun active(token: String): ShareLink? =
        find(token)?.takeIf { it.expires == 0L || it.expires > System.currentTimeMillis() }

    @Synchronized
    fun save(file: DriveFile, expires: Long): ShareLink {
        val chat = requireNotNull(file.chatId)
        val message = requireNotNull(file.messageId)
        val previous = forFile(file.id)
        val token = previous?.takeIf { it.matches(file) }?.token
            ?: UUID.randomUUID().toString().replace("-", "")
        val value = JSONObject().put("id", file.id).put("chat", chat)
            .put("message", message).put("expires", expires)
        val edit = preferences.edit()
        if (previous != null && previous.token != token) edit.remove("link:${previous.token}")
        check(edit.putString("file:${file.id}", token).putString("link:$token", value.toString()).commit())
        return ShareLink(token, file.id, chat, message, expires)
    }

    @Synchronized
    fun revoke(id: String) {
        val token = forFile(id)?.token ?: return
        check(preferences.edit().remove("link:$token").remove("file:$id").commit())
    }

    companion object {
        const val PORT = 8787

        fun normalizeDomain(value: String): String? = runCatching {
            val address = value.trim()
            val uri = URI(if ("://" in address) address else "https://$address")
            val host = requireNotNull(uri.host).lowercase()
            require(uri.scheme.equals("https", ignoreCase = true) && "." in host)
            require(uri.port == -1 && uri.userInfo == null && uri.rawQuery == null && uri.rawFragment == null)
            require(uri.rawPath.isNullOrEmpty() || uri.rawPath == "/")
            "https://$host"
        }.getOrNull()
    }
}

internal data class ShareLink(
    val token: String,
    val fileId: String,
    val chatId: Long,
    val messageId: Long,
    val expires: Long
) {
    fun matches(file: DriveFile): Boolean =
        file.chatId == chatId && file.messageId == messageId && !file.isTrashed
}
