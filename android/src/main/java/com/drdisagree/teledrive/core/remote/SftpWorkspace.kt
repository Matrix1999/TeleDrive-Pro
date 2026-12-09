package com.drdisagree.teledrive.core.remote

import android.content.Context
import android.util.AtomicFile
import com.drdisagree.teledrive.core.accounts.ProfileRuntime
import com.drdisagree.teledrive.core.crypto.CredentialCipher
import com.jcraft.jsch.ChannelSftp
import com.jcraft.jsch.HostKey
import com.jcraft.jsch.HostKeyRepository
import com.jcraft.jsch.JSch
import com.jcraft.jsch.JSchException
import com.jcraft.jsch.SftpException
import com.jcraft.jsch.SftpProgressMonitor
import com.jcraft.jsch.UserInfo
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.Base64
import java.util.UUID
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
internal data class WorkspaceProfile(
    val id: String = UUID.randomUUID().toString(),
    val label: String,
    val host: String,
    val port: Int = 22,
    val user: String,
    val fingerprint: String,
    val password: String = "",
    val privateKey: String = "",
    val keyPassphrase: String = "",
    val favorites: List<String> = emptyList()
) {
    override fun toString(): String = "WorkspaceProfile(id=$id, label=$label, host=$host, port=$port)"

    fun valid(): Boolean = runCatching {
        require(UUID.fromString(id).toString() == id)
        require(label.isNotBlank() && label.length <= 100)
        require(host.isNotBlank() && host.length <= 253 && host.none { it.isWhitespace() || it in "/@?#" })
        require(port in 1..65535 && user.isNotBlank() && user.length <= 128 && user.none { it.isWhitespace() || it.isISOControl() })
        require(fingerprint.matches(Regex("SHA256:[A-Za-z0-9+/]{43}")))
        require((password.isNotEmpty() xor privateKey.isNotEmpty()))
        require(password.length <= 4096 && privateKey.length <= 65536 && keyPassphrase.length <= 4096)
        require(favorites.size <= 100 && favorites.distinct() == favorites && favorites.all { WorkspacePath.checked(it) == it })
    }.isSuccess
}

internal class WorkspaceProfiles(context: Context, private val cipher: CredentialCipher) {
    private val file = AtomicFile(File(ProfileRuntime.noBackup(context), "workspace_profiles.bin"))
    fun list(): List<WorkspaceProfile> = synchronized(profileLock) {
        if (!file.baseFile.exists()) return@synchronized emptyList()
        val clear = cipher.decrypt(file.readFully())
        try { Json.decodeFromString<List<WorkspaceProfile>>(clear.decodeToString()) }
        finally { clear.fill(0) }
    }
    fun save(profile: WorkspaceProfile) = synchronized(profileLock) {
        require(profile.valid())
        write(list().filterNot { it.id == profile.id } + profile)
    }
    fun toggleFavorite(id: String, path: String): WorkspaceProfile = synchronized(profileLock) {
        WorkspacePath.checked(path)
        val profiles = list()
        val current = profiles.first { it.id == id }
        val updated = current.copy(favorites = if (path in current.favorites) current.favorites - path
            else (current.favorites + path).takeLast(100))
        write(profiles.map { if (it.id == id) updated else it })
        updated
    }
    fun remove(id: String) = synchronized(profileLock) { write(list().filterNot { it.id == id }) }
    private companion object { val profileLock = Any() }
    private fun write(profiles: List<WorkspaceProfile>) {
        val clear = Json.encodeToString(profiles).toByteArray()
        val sealed = try { cipher.encrypt(clear) } finally { clear.fill(0) }
        val output = file.startWrite()
        try { output.write(sealed); file.finishWrite(output) }
        catch (e: Exception) { file.failWrite(output); throw e }
    }
}

/** A locally supplied fingerprint is mandatory. No trust-on-first-use or disabled verification. */
internal class PinnedWorkspaceHostKey(private val expected: String) : HostKeyRepository {
    var mismatch: Boolean = false
        private set
    override fun check(host: String, key: ByteArray): Int {
        if (MessageDigest.isEqual(expected.toByteArray(), fingerprint(key).toByteArray()))
            return HostKeyRepository.OK
        mismatch = true
        return HostKeyRepository.CHANGED
    }
    override fun add(hostkey: HostKey, ui: UserInfo?) = Unit
    override fun remove(host: String?, type: String?) = Unit
    override fun remove(host: String?, type: String?, key: ByteArray?) = Unit
    override fun getKnownHostsRepositoryID() = "TeleDrive pinned host"
    override fun getHostKey(): Array<HostKey> = emptyArray()
    override fun getHostKey(host: String?, type: String?): Array<HostKey> = emptyArray()
    companion object {
        fun fingerprint(key: ByteArray): String = "SHA256:" +
            Base64.getEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(key))
    }
}

internal data class WorkspaceEntry(val name: String, val folder: Boolean, val regular: Boolean,
    val size: Long, val modified: Long, val permissions: String)

internal object WorkspacePath {
    fun safeName(name: String): Boolean = name.isNotBlank() && name.length <= 255 &&
        name != "." && name != ".." && name.none {
            it.isISOControl() || it.code in setOf(47, 92, 42, 63, 91, 93)
        }
    fun localName(name: String): Boolean = safeName(name) &&
        !name.endsWith(' ') && !name.endsWith('.') && name.none {
            it.code in setOf(58, 60, 62, 124, 34) || Character.getType(it) == Character.FORMAT.toInt()
        }
    fun checked(path: String): String {
        require(path.startsWith("/") && path.length <= 4096)
        require(path == "/" || path.removePrefix("/").split('/').all(::safeName))
        return path
    }
    fun child(parent: String, name: String): String {
        require(safeName(name))
        return checked(checked(parent).trimEnd('/') + "/" + name)
    }
    fun parent(path: String): String = checked(path).substringBeforeLast('/').ifEmpty { "/" }
}

internal class WorkspaceConnectionException(message: String, cause: Throwable? = null) :
    java.io.IOException(message, cause)

internal fun workspaceConnectionError(error: Exception, hostMismatch: Boolean, sftpStage: Boolean): WorkspaceConnectionException {
    val causes = generateSequence<Throwable>(error) { it.cause }.take(8).toList()
    val messages = causes.mapNotNull { it.message }.joinToString(" ").lowercase(java.util.Locale.ROOT)
    val message = when {
        hostMismatch || "reject hostkey" in messages || "hostkey has been changed" in messages ->
            "SSH host fingerprint mismatch. Verify the negotiated host key with your server provider."
        causes.any { it is ReflectiveOperationException } ->
            "SSH library initialization failed (" +
                causes.filterIsInstance<ReflectiveOperationException>().first().javaClass.simpleName +
                "). Update TeleDrive to a corrected release."
        "auth fail" in messages || "auth cancel" in messages || "authentication fail" in messages ->
            "SSH authentication failed. Check the username, password or private key and server authentication policy."
        causes.any { it is java.net.UnknownHostException } ->
            "Server hostname could not be resolved. Check the address."
        causes.any { it is java.net.SocketTimeoutException } || "timeout" in messages || "timed out" in messages ->
            "SSH connection timed out. Check the network, server address, port and firewall."
        "algorithm negotiation" in messages ->
            "No compatible SSH algorithms. Check the server's supported secure SSH algorithms."
        causes.any { it is java.net.ConnectException } || "connection refused" in messages ->
            "SSH connection refused. Check the server address, port and SSH service."
        sftpStage -> "SSH connected, but the SFTP subsystem could not be opened. Check server SFTP configuration."
        else -> "SSH connection could not be established. Check server availability, credentials and host fingerprint."
    }
    return WorkspaceConnectionException(message, error)
}

/** Bounded in-flight request budget; chosen before channel connect allocates its pipe.
 * A request is approximately 32 KiB. Keep ordinary browsing at the library default.
 * This is a size/heap heuristic, not a measured bandwidth guarantee.
 */
internal fun workspaceBulkRequests(bytes: Long, heapBytes: Long): Int {
    if (bytes < 1024L * 1024) return 16
    val desired = if (bytes < 16L * 1024 * 1024) 32 else if (bytes < 128L * 1024 * 1024) 64 else 128
    val budget = (heapBytes / 64 / (32 * 1024)).coerceIn(16L, 128L).toInt()
    return minOf(desired, budget)
}

/** Only SFTP, never exec, shell, port forwarding, or unattended actions. */
internal class SftpWorkspace(private val profile: WorkspaceProfile) {
    fun <T> useConnection(transferBytes: Long = 0L, action: (ChannelSftp) -> T): T =
        openConnection(transferBytes).use { action(it.channel) }

    internal fun openConnection(transferBytes: Long = 0L): WorkspaceSftpConnection {
        require(profile.valid() && !ProfileRuntime.switching)
        val jsch = JSch()
        val pinnedHost = PinnedWorkspaceHostKey(profile.fingerprint)
        jsch.setHostKeyRepository(pinnedHost)
        val session = jsch.getSession(profile.user, profile.host, profile.port)
        var sftp: ChannelSftp? = null
        var sshConnected = false
        var handedOff = false
        try {
            session.setConfig("StrictHostKeyChecking", "yes")
            session.setConfig("PreferredAuthentications", if (profile.privateKey.isNotEmpty()) "publickey" else "password")
            if (profile.privateKey.isNotEmpty()) {
                val key = profile.privateKey.toByteArray()
                val pass = profile.keyPassphrase.toByteArray()
                try { jsch.addIdentity(profile.id, key, null, pass.takeIf { it.isNotEmpty() }) }
                finally { key.fill(0); pass.fill(0) }
            } else {
                val secret = profile.password.toByteArray()
                try { session.setPassword(secret) } finally { secret.fill(0) }
            }
            session.timeout = 30_000
            session.setServerAliveInterval(15_000)
            session.setServerAliveCountMax(3)
            session.connect(15_000)
            sshConnected = true
            sftp = session.openChannel("sftp") as ChannelSftp
            sftp.setBulkRequests(workspaceBulkRequests(transferBytes, Runtime.getRuntime().maxMemory()))
            sftp.connect(15_000)
            val connection = WorkspaceSftpConnection(sftp, session) { jsch.removeAllIdentity() }
            handedOff = true
            return connection
        } catch (e: JSchException) {
            throw workspaceConnectionError(e, pinnedHost.mismatch, sshConnected)
        } finally {
            if (!handedOff) {
                runCatching { sftp?.disconnect() }
                runCatching { session.disconnect() }
                runCatching { jsch.removeAllIdentity() }
            }
        }
    }

    fun home(): String = useConnection { WorkspacePath.checked(it.realpath(".")) }
    fun list(path: String): List<WorkspaceEntry> = useConnection {
        workspaceList(it, path).sortedWith(compareByDescending<WorkspaceEntry> { it.folder }.thenBy { it.name.lowercase() })
    }

    fun mkdir(path: String) = useConnection { it.mkdir(WorkspacePath.checked(path)) }

    fun rename(from: String, to: String) = useConnection { sftp ->
        val src = WorkspacePath.checked(from)
        val dst = WorkspacePath.checked(to)
        require(src != "/" && dst != "/" && WorkspacePath.parent(src) == WorkspacePath.parent(dst))
        val attrs = sftp.lstat(src)
        require(!attrs.isLink && (attrs.isReg || attrs.isDir))
        requireAbsent(sftp, dst)
        sftp.rename(src, dst)
    }

    fun download(path: String, output: OutputStream, progress: SftpProgressMonitor) = useConnection { sftp ->
        val src = WorkspacePath.checked(path)
        val attrs = sftp.lstat(src)
        require(attrs.isReg && !attrs.isLink)
        sftp.get(src, output, progress, ChannelSftp.OVERWRITE, 0)
    }

    fun upload(path: String, input: InputStream, progress: SftpProgressMonitor, complete: () -> Boolean) = useConnection { sftp ->
        val dst = WorkspacePath.checked(path)
        require(dst != "/")
        requireAbsent(sftp, dst)
        val temp = WorkspacePath.child(WorkspacePath.parent(dst), ".teledrive-${UUID.randomUUID()}.partial")
        requireAbsent(sftp, temp)
        var published = false
        try {
            sftp.put(input, temp, progress, ChannelSftp.OVERWRITE)
            require(complete()) { "Upload interrupted" }
            requireAbsent(sftp, dst)
            sftp.rename(temp, dst)
            published = true
        } finally {
            if (!published) runCatching { sftp.rm(temp) }
        }
    }

    private fun requireAbsent(sftp: ChannelSftp, path: String) {
        try { sftp.lstat(path); error("Destination already exists") }
        catch (e: SftpException) { if (e.id != ChannelSftp.SSH_FX_NO_SUCH_FILE) throw e }
    }
}


internal class WorkspaceSftpConnection(
    val channel: ChannelSftp,
    private val session: com.jcraft.jsch.Session,
    private val cleanup: () -> Unit
) : java.io.Closeable {
    private val closed = java.util.concurrent.atomic.AtomicBoolean(false)
    fun connected(): Boolean = !closed.get() && session.isConnected && channel.isConnected
    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        runCatching { channel.disconnect() }
        runCatching { session.disconnect() }
        runCatching(cleanup)
    }
}

private fun workspaceList(sftp: ChannelSftp, path: String): List<WorkspaceEntry> {
        val result = mutableListOf<WorkspaceEntry>()
        sftp.ls(WorkspacePath.checked(path)) { entry ->
            val name = entry.filename
            if (name != "." && name != "..") {
                val a = entry.attrs
                result.add(WorkspaceEntry(name, a.isDir && !a.isLink, a.isReg && !a.isLink,
                    a.size, a.mTime.toLong() * 1000, a.permissionsString))
            }
            ChannelSftp.LsEntrySelector.CONTINUE
        }
        return result
}

/** Screen-scoped, serialized read-only browsing. No transfer or mutation shares this channel. */
internal class WorkspaceBrowser : java.io.Closeable {
    private data class Lease(val profile: WorkspaceProfile, val connection: WorkspaceSftpConnection)
    private val lease = java.util.concurrent.atomic.AtomicReference<Lease?>(null)
    private val closed = java.util.concurrent.atomic.AtomicBoolean(false)

    @Synchronized
    private fun <T> read(profile: WorkspaceProfile, action: (ChannelSftp) -> T): T {
        check(!closed.get() && !ProfileRuntime.switching)
        val previous = lease.get()
        val reusable = previous?.takeIf { it.profile == profile && it.connection.connected() }
        fun connect(): Lease {
            check(!closed.get() && !ProfileRuntime.switching)
            val next = Lease(profile, SftpWorkspace(profile).openConnection())
            lease.getAndSet(next)?.connection?.close()
            if (closed.get() || ProfileRuntime.switching) {
                disconnect()
                error("Workspace closed")
            }
            return next
        }
        val current = reusable ?: run { disconnect(); connect() }
        return try { action(current.connection.channel) }
        catch (e: Exception) {
            disconnect()
            // Only retry a read once on a stale transport, never on permission/path failures.
            val transport = e is JSchException || e is java.io.IOException ||
                (e is SftpException && e.id in setOf(ChannelSftp.SSH_FX_NO_CONNECTION, ChannelSftp.SSH_FX_CONNECTION_LOST))
            if (reusable == null || !transport || closed.get() || ProfileRuntime.switching) throw e
            val next = connect()
            try { action(next.connection.channel) } catch (failure: Exception) { disconnect(); throw failure }
        }
    }

    fun home(profile: WorkspaceProfile): Pair<String, List<WorkspaceEntry>> = read(profile) { sftp ->
        val path = WorkspacePath.checked(sftp.realpath("."))
        path to workspaceList(sftp, path)
    }
    fun list(profile: WorkspaceProfile, path: String): List<WorkspaceEntry> =
        read(profile) { workspaceList(it, path) }
    fun disconnect() { lease.getAndSet(null)?.connection?.close() }
    override fun close() { closed.set(true); disconnect() }
}
