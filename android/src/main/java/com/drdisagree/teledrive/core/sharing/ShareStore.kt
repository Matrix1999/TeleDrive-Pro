package com.drdisagree.teledrive.core.sharing

import com.drdisagree.teledrive.core.accounts.ProfileRuntime
import android.content.Context
import com.drdisagree.teledrive.domain.model.DriveFile
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.URI
import org.json.JSONObject

internal class ShareStore(context: Context) {
    private val preferences = context.getSharedPreferences(ProfileRuntime.name("web_sharing"), Context.MODE_PRIVATE)

    val activeChat: Long get() = preferences.getLong("active_chat", 0L)
    val domain: String get() = preferences.getString("domain:$activeChat", "").orEmpty()
    val cloudflare: Boolean get() = preferences.getBoolean("cloudflare:$activeChat", false)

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
        preferences.getString("file:$id", null)?.let(::find)?.takeIf { it.chatId == activeChat }

    fun find(token: String): ShareLink? {
        val value = preferences.getString("link:$token", null) ?: return null
        val json = JSONObject(value)
        return ShareLink(token, json.getString("id"), json.getLong("chat"), json.getLong("message"),
            json.getLong("expires"))
    }

    fun active(token: String): ShareLink? =
        find(token)?.takeIf { it.chatId == activeChat && (it.expires == 0L || it.expires > System.currentTimeMillis()) }

    /** Import the previous version's on-device links only into their own drive. */
    fun legacySnapshot(chatId: Long): ShareRecoveryManifest {
        val links = preferences.all.keys.filter { it.startsWith("link:") }
            .mapNotNull { find(it.removePrefix("link:")) }
            .filter { it.chatId == chatId }
            .map { ShareRecoveryLink(it.token, it.fileId, it.chatId, it.messageId, it.expires) }
        val oldDomain = preferences.getString("domain", "").orEmpty()
        val oldCloudflare = preferences.getBoolean("cloudflare", false)
        // Legacy settings were global. Migrate them once into the selected drive.
        val config = if (activeChat == 0L && (oldDomain.isNotBlank() || oldCloudflare))
            ShareRecoverySettings(oldCloudflare, oldDomain) else null
        return ShareRecoveryManifest(chatId = chatId, settings = config, links = links)
    }

    @Synchronized
    fun replaceRecovered(chatId: Long, state: ShareRecoveryManifest) {
        require(state.chatId == chatId)
        val edit = preferences.edit()
        for (key in preferences.all.keys.filter { it.startsWith("link:") }) {
            val link = find(key.removePrefix("link:")) ?: continue
            if (link.chatId != chatId) continue
            edit.remove(key)
            if (preferences.getString("file:${link.fileId}", null) == link.token)
                edit.remove("file:${link.fileId}")
        }
        for (record in state.links.filterNot { it.revoked }) {
            val value = JSONObject().put("id", record.fileId).put("chat", record.chatId)
                .put("message", record.messageId).put("expires", record.expires)
            edit.putString("link:${record.token}", value.toString())
                .putString("file:${record.fileId}", record.token)
        }
        val config = state.settings ?: ShareRecoverySettings(false, "")
        check(edit.putLong("active_chat", chatId)
            .putBoolean("cloudflare:$chatId", config.cloudflare)
            .putString("domain:$chatId", config.domain)
            .remove("domain").remove("cloudflare").commit())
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
