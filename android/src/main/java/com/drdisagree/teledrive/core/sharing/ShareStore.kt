package com.drdisagree.teledrive.core.sharing

import com.drdisagree.teledrive.core.accounts.ProfileRuntime
import android.content.Context
import com.drdisagree.teledrive.domain.model.DriveFile
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.URI
import org.json.JSONObject
import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString

internal class ShareStore(context: Context) {
    private val preferences = context.getSharedPreferences(ProfileRuntime.name("web_sharing"), Context.MODE_PRIVATE)

    val activeChat: Long get() = preferences.getLong("active_chat", 0L)
    val domain: String get() = preferences.getString("domain:$activeChat", "").orEmpty()
    val cloudflare: Boolean get() = preferences.getBoolean("cloudflare:$activeChat", false)

    // Device-only intent; existing configured Cloudflare drives opt in on upgrade.
    fun automaticSharing(chatId: Long, domain: String): Boolean =
        preferences.getBoolean("auto_share:$chatId:$domain", true)

    fun setAutomaticSharing(chatId: Long, domain: String, enabled: Boolean) {
        require(chatId != 0L && normalizeDomain(domain) == domain)
        check(preferences.edit().putBoolean("auto_share:$chatId:$domain", enabled).commit())
    }

    fun pendingRevocations(chatId: Long): Set<String> =
        preferences.getStringSet("share_safety:$chatId", emptySet()).orEmpty().toSet()

    @Synchronized
    fun blockRevocations(chatId: Long, tokens: Set<String>) {
        require(chatId != 0L && tokens.isNotEmpty())
        check(preferences.edit().putStringSet("share_safety:$chatId", pendingRevocations(chatId) + tokens).commit())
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
        preferences.getString("file:$id", null)?.let(::find)?.takeIf { it.chatId == activeChat }

    fun find(token: String): ShareLink? {
        val value = preferences.getString("link:$token", null) ?: return null
        val json = JSONObject(value)
        return ShareLink(token, json.getString("id"), json.getLong("chat"), json.getLong("message"),
            json.getLong("expires"), json.optBoolean("revoked"),
            json.optString("policy").takeIf { it.isNotEmpty() }?.let { Json.decodeFromString<ShareAccessPolicy>(it) } ?: ShareAccessPolicy(),
            json.optString("name").takeIf { it.isNotBlank() })
    }

    fun active(token: String): ShareLink? =
        find(token)?.takeIf { it.chatId == activeChat && !it.revoked && it.token !in pendingRevocations(it.chatId) && (it.expires == 0L || it.expires > System.currentTimeMillis()) }

    fun list(chatId: Long): List<ShareLink> = preferences.all.keys
        .filter { it.startsWith("link:") }.mapNotNull { find(it.removePrefix("link:")) }
        .filter { it.chatId == chatId }

    /** A quota is local to its original serving installation. A recovered quota
     * with no counter fails closed until the owner creates a replacement link. */
    fun remaining(link: ShareLink): Int? = synchronized(usageLock) {
        if (link.policy.maxDownloads == 0) null
        else if (!preferences.contains("usage:${link.token}")) 0
        else (link.policy.maxDownloads - preferences.getInt("usage:${link.token}", 0)).coerceAtLeast(0)
    }

    fun initializeQuota(link: ShareRecoveryLink) = synchronized(usageLock) {
        if (link.policy.maxDownloads > 0 && !preferences.contains("usage:${link.token}"))
            check(preferences.edit().putInt("usage:${link.token}", 0).commit())
    }

    fun claimDownload(link: ShareLink): Boolean = synchronized(usageLock) {
        val current = active(link.token) ?: return@synchronized false
        if (current != link) return@synchronized false
        if (current.policy.maxDownloads == 0) return@synchronized true
        if ((remaining(current) ?: 0) <= 0) return@synchronized false
        preferences.edit().putInt("usage:${link.token}", preferences.getInt("usage:${link.token}", 0) + 1).commit()
    }

    /** A single browser session is claimed atomically, with no reset on restart.
     * A missing counter on a replacement installation always fails closed. */
    fun sessionValid(link: ShareLink, secret: String?): Boolean = synchronized(usageLock) {
        if (!link.policy.requiresSession || active(link.token) != link ||
            secret == null || !secret.matches(Regex("[a-f0-9]{64}"))) return@synchronized false
        val hash = preferences.getString("view_hash:${link.token}", null) ?: return@synchronized false
        val until = preferences.getLong("view_until:${link.token}", 0)
        until > System.currentTimeMillis() && java.security.MessageDigest.isEqual(
            hash.toByteArray(), sessionHash(secret).toByteArray())
    }

    fun claimViewSession(link: ShareLink): String? = synchronized(usageLock) {
        if (!link.policy.requiresSession || active(link.token) != link ||
            remaining(link) != 1) return@synchronized null
        val secret = ByteArray(32).also { java.security.SecureRandom().nextBytes(it) }
            .joinToString("") { "%02x".format(it) }
        val until = minOf(System.currentTimeMillis() + 3_600_000L, link.expires.takeIf { it > 0 } ?: Long.MAX_VALUE)
        if (preferences.edit().putInt("usage:${link.token}", 1)
                .putString("view_hash:${link.token}", sessionHash(secret))
                .putLong("view_until:${link.token}", until).commit()) secret else null
    }

    private fun sessionHash(secret: String): String =
        java.security.MessageDigest.getInstance("SHA-256").digest(secret.toByteArray(Charsets.US_ASCII))
            .joinToString("") { "%02x".format(it) }

    /** Import the previous version's on-device links only into their own drive. */
    fun legacySnapshot(chatId: Long): ShareRecoveryManifest {
        val links = preferences.all.keys.filter { it.startsWith("link:") }
            .mapNotNull { find(it.removePrefix("link:")) }
            .filter { it.chatId == chatId }
            .map { ShareRecoveryLink(it.token, it.fileId, it.chatId, it.messageId, it.expires, it.revoked, it.policy, it.displayName) }
        val oldDomain = preferences.getString("domain", "").orEmpty()
        val oldCloudflare = preferences.getBoolean("cloudflare", false)
        // Legacy settings were global. Migrate them once into the selected drive.
        val config = if (activeChat == 0L && (oldDomain.isNotBlank() || oldCloudflare))
            ShareRecoverySettings(oldCloudflare, oldDomain) else null
        return ShareRecoveryManifest(version = links.maxOfOrNull { it.policy.journalVersion } ?: 1, chatId = chatId, settings = config, links = links)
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
        for (record in state.links) {
            val value = JSONObject().put("id", record.fileId).put("chat", record.chatId)
                .put("message", record.messageId).put("expires", record.expires)
                .put("revoked", record.revoked).put("policy", Json.encodeToString(record.policy))
                .put("name", record.displayName.orEmpty())
            edit.putString("link:${record.token}", value.toString())
            if (!record.revoked) edit.putString("file:${record.fileId}", record.token)
        }
        // A failed revoke keeps the server disabled until the actual token tombstones
        // are recovered. Merely reopening the app must never resurrect those links.
        val unresolved = pendingRevocations(chatId) - state.links.filter { it.revoked }.map { it.token }.toSet()
        edit.putStringSet("share_safety:$chatId", unresolved)
        val config = state.settings ?: ShareRecoverySettings(false, "")
        check(edit.putLong("active_chat", chatId)
            .putBoolean("cloudflare:$chatId", config.cloudflare)
            .putString("domain:$chatId", config.domain)
            .remove("domain").remove("cloudflare").commit())
    }

    companion object {
        private val usageLock = Any()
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
    val expires: Long,
    val revoked: Boolean = false,
    val policy: ShareAccessPolicy = ShareAccessPolicy(),
    val displayName: String? = null
) {
    fun matches(file: DriveFile): Boolean =
        !revoked && file.chatId == chatId && file.messageId == messageId && !file.isTrashed
}
