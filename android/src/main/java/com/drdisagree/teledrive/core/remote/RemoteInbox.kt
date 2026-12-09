package com.drdisagree.teledrive.core.remote

import android.content.Context
import android.net.Uri
import android.util.AtomicFile
import androidx.documentfile.provider.DocumentFile
import com.drdisagree.teledrive.core.accounts.ProfileRuntime
import com.drdisagree.teledrive.core.crypto.CredentialCipher
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient

@Serializable
internal data class RemoteOffer(val id: String, val name: String, val size: Long, val sha256: String,
    val folder: String = "") {
    fun valid(): Boolean = runCatching {
        require(UUID.fromString(id).toString() == id)
        require(validSegment(name))
        require(size in 1..10L * 1024 * 1024 * 1024)
        require(sha256.matches(Regex("[a-f0-9]{64}")))
        folderSegments()
    }.isSuccess

    fun folderSegments(): List<String> = if (folder.isEmpty()) emptyList() else
        folder.split('/').also { require(it.size <= 8 && it.all(::validSegment)) }

    companion object {
        fun validSegment(value: String): Boolean =
            value.isNotBlank() && value.length <= 120 && value != "." && value != ".." &&
                !value.startsWith('.') && !value.endsWith('.') && !value.endsWith(' ') &&
                value.none { it.code < 32 || it.code == 127 || it.code in setOf(47, 92, 58, 60, 62, 124, 34, 63, 42) || Character.getType(it) == Character.FORMAT.toInt() }
    }
}

@Serializable
internal data class RemoteInboxConfig(val origin: String, val token: String) {
    override fun toString(): String = "RemoteInboxConfig(origin=$origin)"
    fun valid(): Boolean {
        val url = origin.toHttpUrlOrNull() ?: return false
        return url.isHttps && url.encodedPath == "/" && url.query == null && url.fragment == null &&
            url.username.isEmpty() && url.password.isEmpty() &&
            token.length in 32..256 && token.all { it.isLetterOrDigit() || it == '-' || it == '_' }
    }
    fun endpoint(vararg parts: String) = requireNotNull(origin.toHttpUrlOrNull()).newBuilder().apply {
        parts.forEach { addPathSegment(it) }
    }.build()
}

@Serializable
internal data class InboxSnapshot(val config: RemoteInboxConfig, val offers: List<RemoteOffer>)

@Serializable
internal data class ApprovedRemoteFile(val offer: RemoteOffer, val config: RemoteInboxConfig, val tree: String,
    val autoGrantId: String? = null)

@Serializable
internal data class AutoReceiveGrant(val config: RemoteInboxConfig, val tree: String, val id: String) {
    // Auto delivery is limited to the exact approved folder, not server-chosen subdirectories.
    fun accepts(offer: RemoteOffer): Boolean = offer.valid() && offer.folder.isEmpty() &&
        offer.size <= 512L * 1024 * 1024
}

internal object RemoteInboxProtocol {
    val json = Json { ignoreUnknownKeys = false }
    val http = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS)
        .pingInterval(25, TimeUnit.SECONDS).build()

    fun digest(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val bytes = ByteArray(128 * 1024)
            while (true) { val n = input.read(bytes); if (n < 0) break; md.update(bytes, 0, n) }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}

internal class RemoteInboxStore(context: Context, private val cipher: CredentialCipher) {
    private val directory = File(ProfileRuntime.noBackup(context), "remote_inbox").apply { mkdirs() }
    private val appContext = context.applicationContext
    private fun grantFile() = AtomicFile(File(directory, "auto-receive.bin"))
    fun autoGrant(): AutoReceiveGrant? = synchronized(inboxLock) {
        runCatching {
            RemoteInboxProtocol.json.decodeFromString<AutoReceiveGrant>(read(grantFile())).takeIf {
                it.config == config() && appContext.contentResolver.persistedUriPermissions.any { p ->
                    p.uri == Uri.parse(it.tree) && p.isWritePermission
                }
            }
        }.getOrNull()
    }
    fun enableAutoReceive(tree: Uri) = synchronized(inboxLock) {
        val active = requireNotNull(config())
        require(appContext.contentResolver.persistedUriPermissions.any { it.uri == tree && it.isWritePermission })
        val folder = requireNotNull(DocumentFile.fromTreeUri(appContext, tree))
        require(folder.isDirectory && folder.canWrite())
        val grant = AutoReceiveGrant(active, tree.toString(), UUID.randomUUID().toString())
        write(grantFile(), RemoteInboxProtocol.json.encodeToString(AutoReceiveGrant.serializer(), grant))
        setBackground(true)
    }
    fun disableAutoReceive() = synchronized(inboxLock) { grantFile().delete() }
    fun authorized(job: ApprovedRemoteFile): Boolean = synchronized(inboxLock) {
        if (config() != job.config) false
        else if (job.autoGrantId == null) true
        else autoGrant()?.let { it.id == job.autoGrantId && it.tree == job.tree && it.accepts(job.offer) && backgroundEnabled() } == true
    }
    fun approveAutomatically(config: RemoteInboxConfig, offer: RemoteOffer): String? = synchronized(inboxLock) {
        val grant = autoGrant() ?: return@synchronized null
        if (grant.config != config || !backgroundEnabled() || !grant.accepts(offer) || !eligible(offer)) return@synchronized null
        // Bound outstanding unattended work and avoid replacing any existing file.
        if (pending().size >= 10) return@synchronized null
        val folder = DocumentFile.fromTreeUri(appContext, Uri.parse(grant.tree)) ?: return@synchronized null
        if (!folder.isDirectory || !folder.canWrite() || folder.findFile(offer.name) != null) return@synchronized null
        approve(offer.id, ApprovedRemoteFile(offer, config, grant.tree, grant.id))
        offer.id
    }
    private fun configFile() = AtomicFile(File(directory, "connection.bin"))
    private fun jobFile(id: String): AtomicFile {
        require(UUID.fromString(id).toString() == id)
        return AtomicFile(File(directory, "$id.job"))
    }
    private fun write(file: AtomicFile, text: String) = synchronized(inboxLock) {
        val bytes = text.toByteArray()
        val encrypted = try { cipher.encrypt(bytes) } finally { bytes.fill(0) }
        val out = file.startWrite()
        try { out.write(encrypted); file.finishWrite(out) }
        catch (e: Exception) { file.failWrite(out); throw e }
    }
    private fun read(file: AtomicFile): String = synchronized(inboxLock) {
        val bytes = cipher.decrypt(file.readFully())
        try { bytes.decodeToString() } finally { bytes.fill(0) }
    }
    fun config(): RemoteInboxConfig? = runCatching {
        RemoteInboxProtocol.json.decodeFromString<RemoteInboxConfig>(read(configFile())).takeIf { it.valid() }
    }.getOrNull()
    fun save(config: RemoteInboxConfig) {
        require(config.valid())
        if (config != config()) {
            setBackground(false)
            AtomicFile(File(directory, "offers.bin")).delete()
        }
        write(configFile(), RemoteInboxProtocol.json.encodeToString(RemoteInboxConfig.serializer(), config))
    }
    fun forget() { setBackground(false); configFile().delete(); AtomicFile(File(directory, "offers.bin")).delete() }
    fun backgroundEnabled(): Boolean = File(directory, "background.enabled").exists()
    fun setBackground(enabled: Boolean) {
        val flag = File(directory, "background.enabled")
        if (enabled) { check(config() != null); check(flag.createNewFile() || flag.exists()) }
        else { disableAutoReceive(); flag.delete() }
    }
    fun cachedOffers(): List<RemoteOffer> = runCatching {
        val snapshot = RemoteInboxProtocol.json.decodeFromString<InboxSnapshot>(read(AtomicFile(File(directory, "offers.bin"))))
        if (snapshot.config != config()) emptyList() else snapshot.offers.filter { eligible(it) }
    }.getOrDefault(emptyList())
    fun eligible(offer: RemoteOffer): Boolean =
        offer.valid() && !delivered(offer.id) && !jobFile(offer.id).baseFile.exists() &&
            !File(directory, "${offer.id}.dismissed").exists()
    fun dismiss(offer: RemoteOffer) {
        require(offer.valid())
        File(directory, "${offer.id}.dismissed").createNewFile()
    }
    fun cacheOffers(config: RemoteInboxConfig, offers: List<RemoteOffer>): Int {
        if (config != config() || !backgroundEnabled()) return 0
        val previous = cachedOffers().map { it.id }.toSet()
        val filtered = offers.filter(::eligible).distinctBy { it.id }.take(500)
        write(AtomicFile(File(directory, "offers.bin")), RemoteInboxProtocol.json.encodeToString(
            InboxSnapshot.serializer(), InboxSnapshot(config, filtered)))
        return filtered.count { it.id !in previous }
    }
    fun approve(id: String, job: ApprovedRemoteFile) = synchronized(inboxLock) {
        require(id == job.offer.id && job.offer.valid() && job.config.valid() && authorized(job))
        require(eligible(job.offer))
        write(jobFile(id), RemoteInboxProtocol.json.encodeToString(ApprovedRemoteFile.serializer(), job))
    }
    fun job(id: String): ApprovedRemoteFile =
        RemoteInboxProtocol.json.decodeFromString<ApprovedRemoteFile>(read(jobFile(id)))
    fun part(id: String): File { jobFile(id); return File(directory, "$id.part") }
    fun remove(id: String) { jobFile(id).delete(); part(id).delete() }
    fun delivered(id: String): Boolean { jobFile(id); return File(directory, "$id.received").exists() }
    fun markDelivered(id: String) {
        jobFile(id)
        check(File(directory, "$id.received").createNewFile() || delivered(id))
    }
    private companion object { val inboxLock = Any() }
    fun pending(): List<String> = directory.listFiles().orEmpty()
        .filter { it.name.endsWith(".job") }.map { it.name.removeSuffix(".job") }
        .filter { runCatching { UUID.fromString(it).toString() == it }.getOrDefault(false) }
}

internal fun destinationFolder(context: Context, job: ApprovedRemoteFile): DocumentFile {
    val uri = Uri.parse(job.tree)
    require(context.contentResolver.persistedUriPermissions.any { it.uri == uri && it.isWritePermission })
    var folder = requireNotNull(DocumentFile.fromTreeUri(context, uri))
    require(folder.isDirectory && folder.canWrite())
    for (name in job.offer.folderSegments()) {
        val current = folder.findFile(name)
        folder = current ?: requireNotNull(folder.createDirectory(name))
        require(folder.isDirectory && folder.canWrite())
    }
    // Never overwrite an existing file. No remote absolute path or arbitrary filesystem access.
    require(folder.findFile(job.offer.name) == null) { "A file with that name already exists." }
    return folder
}
