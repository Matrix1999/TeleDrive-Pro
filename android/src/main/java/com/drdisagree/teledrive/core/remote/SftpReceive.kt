package com.drdisagree.teledrive.core.remote

import android.content.Context
import android.net.Uri
import android.util.AtomicFile
import androidx.documentfile.provider.DocumentFile
import androidx.work.*
import com.drdisagree.teledrive.core.accounts.ProfileRuntime
import com.drdisagree.teledrive.core.accounts.belongsToActiveProfile
import com.drdisagree.teledrive.core.accounts.forProfile
import com.drdisagree.teledrive.core.accounts.profileWorkName
import com.drdisagree.teledrive.core.crypto.CredentialCipher
import com.jcraft.jsch.ChannelSftp
import java.io.File
import java.io.RandomAccessFile
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
internal data class SftpReceiveGrant(
    val id: String = UUID.randomUUID().toString(),
    val profileId: String,
    val identity: String,
    val source: String,
    val tree: String,
    val maxBytes: Long = 512L * 1024 * 1024,
    val requestRoots: List<String> = emptyList()
) {
    fun allowsRequestedPath(path: String): Boolean = runCatching {
        WorkspacePath.checked(path)
        require(requestRoots.size <= 16)
        require(path.removePrefix("/").split('/').none { it.startsWith('.') })
        requestRoots.any { root ->
            root != "/" && WorkspacePath.checked(root) == root && path.startsWith("$root/")
        }
    }.getOrDefault(false)

    fun accepts(item: WorkspaceItem): Boolean = runCatching {
        require(maxBytes in 1..2L * 1024 * 1024 * 1024)
        require(!item.directory && item.size in 1..maxBytes)
        require(WorkspacePath.localName(item.relative) && !item.relative.startsWith('.'))
        require(item.remote.substringAfterLast('/') == item.relative)
        require(item.remote == WorkspacePath.child(source, item.relative) || allowsRequestedPath(item.remote))
    }.isSuccess

    fun accepts(batch: WorkspaceBatch): Boolean =
        batch.receiveGrantId == id && batch.profileId == profileId && batch.identity == identity &&
            batch.tree == tree && !batch.upload && batch.items.size == 1 && accepts(batch.items.single())

    fun batch(item: WorkspaceItem): WorkspaceBatch {
        require(accepts(item))
        val key = UUID.nameUUIDFromBytes(Json.encodeToString(WorkspaceItem.serializer(), item)
            .let { "$id:$it" }.toByteArray()).toString()
        return WorkspaceBatch(id = key, profileId = profileId, identity = identity, upload = false,
            tree = tree, items = listOf(item), message = "Auto Receive queued", receiveGrantId = id)
    }
}

internal class SftpReceiveStore(context: Context, private val cipher: CredentialCipher) {
    private val app = context.applicationContext
    private val directory = ProfileRuntime.noBackup(app)
    private val file = AtomicFile(File(directory, "sftp_receive.bin"))
    fun lockFile() = File(directory, "sftp_receive.poll.lock")
    private val statusFile = AtomicFile(File(directory, "sftp_receive.status"))
    fun status(): String = synchronized(lock) {
        val active = grant() ?: return@synchronized "Auto Receive is off"
        runCatching {
            val lines = statusFile.readFully().decodeToString().split('\n', limit = 2)
            if (lines.size == 2 && lines[0] == active.id) lines[1] else "Waiting for first check"
        }.getOrDefault("Waiting for first check")
    }
    fun report(expected: SftpReceiveGrant, message: String) = synchronized(lock) {
        if (grant() != expected) return@synchronized
        runCatching {
            val now = java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date())
            val out = statusFile.startWrite()
            try {
                out.write(("${expected.id}\n$now · $message").toByteArray())
                statusFile.finishWrite(out)
            } catch (e: Exception) { statusFile.failWrite(out); throw e }
        }
        Unit
    }
    fun grant(): SftpReceiveGrant? = synchronized(lock) {
        runCatching {
            val bytes = cipher.decrypt(file.readFully())
            try { Json.decodeFromString<SftpReceiveGrant>(bytes.decodeToString()) }
            finally { bytes.fill(0) }
        }.getOrNull()
    }

    fun destination(grant: SftpReceiveGrant): DocumentFile {
        val uri = Uri.parse(grant.tree)
        require(app.contentResolver.persistedUriPermissions.any {
            it.uri == uri && it.isReadPermission && it.isWritePermission
        })
        return requireNotNull(DocumentFile.fromTreeUri(app, uri)).also { require(it.isDirectory && it.canWrite()) }
    }

    fun authorized(batch: WorkspaceBatch): Boolean {
        if (batch.receiveGrantId == null) return true
        val grant = grant() ?: return false
        return grant.accepts(batch) && runCatching { destination(grant); true }.getOrDefault(false)
    }

    fun enable(profile: WorkspaceProfile, source: String, tree: Uri) {
        require(!ProfileRuntime.switching)
        require(WorkspacePath.checked(source) != "/")
        require(WorkspaceProfiles(app, cipher).list().any { it.id == profile.id && it.identity() == profile.identity() })
        val proposed = SftpReceiveGrant(profileId = profile.id, identity = profile.identity(),
            source = source, tree = tree.toString(), maxBytes = 2L * 1024 * 1024 * 1024)
        destination(proposed)
        // This is a local authorization, not a network operation. The worker
        // validates the actual canonical directory and login home before listing.
        // A temporary network failure must not silently discard the grant.
        synchronized(lock) { saveGrant(proposed) }
    }

    fun addRequestRoot(profile: WorkspaceProfile, root: String) {
        require(!ProfileRuntime.switching)
        require(WorkspacePath.checked(root) != "/" && root.removePrefix("/").split('/').none { it.startsWith('.') })
        val current = requireNotNull(grant())
        require(current.profileId == profile.id && current.identity == profile.identity())
        require(WorkspaceProfiles(app, cipher).list().any { it.id == profile.id && it.identity() == profile.identity() })
        destination(current)
        SftpWorkspace(profile).useConnection { sftp ->
            require(root != sftp.realpath(".")) { "Select a dedicated project or media folder, not the login home." }
            workspaceDirectory(sftp, root)
        }
        synchronized(lock) {
            require(grant() == current)
            val roots = (current.requestRoots + root).distinct()
            require(roots.size <= 16)
            saveGrant(current.copy(requestRoots = roots, maxBytes = 2L * 1024 * 1024 * 1024))
        }
    }

    private fun saveGrant(proposed: SftpReceiveGrant) {
            val clear = Json.encodeToString(SftpReceiveGrant.serializer(), proposed).toByteArray()
            val encrypted = try { cipher.encrypt(clear) } finally { clear.fill(0) }
            val out = file.startWrite()
            try { out.write(encrypted); file.finishWrite(out) }
            catch (e: Exception) { file.failWrite(out); throw e }
    }

    fun disable() = synchronized(lock) { file.delete(); statusFile.delete() }

    private companion object { val lock = Any() }
}

// Reference records contain just an exact source path, never instructions or commands.
internal fun sftpRequestRecord(name: String): Boolean = runCatching {
    val prefix = ".teledrive-request-"
    require(name.startsWith(prefix) && name.endsWith(".path"))
    val id = name.removePrefix(prefix).removeSuffix(".path")
    UUID.fromString(id).toString() == id
}.getOrDefault(false)

internal fun reviewableRequestPath(path: String): Boolean = runCatching {
    WorkspacePath.checked(path)
    require(path != "/" && path.removePrefix("/").split('/').none { it.startsWith('.') })
    require(WorkspacePath.localName(path.substringAfterLast('/')))
}.isSuccess

private fun readRequestPath(sftp: ChannelSftp, record: String): String? {
    val attrs = workspaceAttributes(sftp, record) ?: return null
    if (!attrs.isReg || attrs.isLink || attrs.size !in 1..8192L) return null
    val path = sftp.get(record).use { input ->
        val buffer = ByteArray(8193)
        var count = 0
        while (count < buffer.size) {
            val n = input.read(buffer, count, buffer.size - count)
            if (n < 0) break
            if (n == 0) return null
            count += n
        }
        if (count.toLong() != attrs.size || count > 8192) return null
        buffer.decodeToString(0, count, throwOnInvalidSequence = true).removeSuffix("\n")
    }
    return path.takeIf(::reviewableRequestPath)
}

private fun requestedItem(sftp: ChannelSftp, grant: SftpReceiveGrant, record: String): WorkspaceItem? {
    val path = readRequestPath(sftp, record) ?: return null
    if (!grant.allowsRequestedPath(path)) return null
    val name = path.substringAfterLast('/')
    workspaceDirectory(sftp, WorkspacePath.parent(path))
    val source = workspaceAttributes(sftp, path) ?: return null
    if (!source.isReg || source.isLink) return null
    return WorkspaceItem(path, name, false, source.size, source.mTime.toLong()).takeIf(grant::accepts)
}

/** Unapproved references are displayed as text only. No source read occurs until
 * the device user explicitly selects an individual request. */
internal object SftpRequestReview {
    fun list(profile: WorkspaceProfile, grant: SftpReceiveGrant): List<String> {
        require(profile.id == grant.profileId && profile.identity() == grant.identity)
        return SftpWorkspace(profile).useConnection { sftp ->
            workspaceDirectory(sftp, grant.source)
            val records = mutableListOf<String>()
            var seen = 0
            sftp.ls(grant.source) { entry ->
                val a = entry.attrs
                if (a.isReg && !a.isLink && a.size in 1..8192L && sftpRequestRecord(entry.filename))
                    records += WorkspacePath.child(grant.source, entry.filename)
                seen++
                if (records.size >= 64 || seen >= 2000) ChannelSftp.LsEntrySelector.BREAK
                else ChannelSftp.LsEntrySelector.CONTINUE
            }
            records.mapNotNull { record ->
                try { readRequestPath(sftp, record) }
                catch (_: IllegalArgumentException) { null }
                catch (_: java.nio.charset.CharacterCodingException) { null }
                catch (e: com.jcraft.jsch.SftpException) {
                    if (e.id in setOf(ChannelSftp.SSH_FX_NO_SUCH_FILE, ChannelSftp.SSH_FX_PERMISSION_DENIED)) null else throw e
                }
            }.distinct()
        }
    }

    // Only called by the foreground UI after a local, explicit selection.
    fun prepare(profile: WorkspaceProfile, grant: SftpReceiveGrant, path: String): WorkspaceBatch {
        require(profile.id == grant.profileId && profile.identity() == grant.identity)
        require(reviewableRequestPath(path))
        val item = SftpWorkspace(profile).useConnection { sftp ->
            workspaceDirectory(sftp, WorkspacePath.parent(path))
            val a = requireNotNull(workspaceAttributes(sftp, path))
            require(a.isReg && !a.isLink && a.size in 1..2L * 1024 * 1024 * 1024)
            WorkspaceItem(path, path.substringAfterLast('/'), false, a.size, a.mTime.toLong())
        }
        return WorkspaceBatch(profileId = profile.id, identity = profile.identity(), upload = false,
            tree = grant.tree, items = listOf(item), message = "User selected direct request")
    }
}

/** Read-only discovery of locally authorized regular files and bounded path references. */
class SftpReceivePollWorker(context: Context, params: WorkerParameters,
    private val cipher: CredentialCipher
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        if (!belongsToActiveProfile()) return@withContext Result.success()
        val store = SftpReceiveStore(applicationContext, cipher)
        val grant = store.grant() ?: return@withContext Result.success()
        val profile = WorkspaceProfiles(applicationContext, cipher).list().firstOrNull {
            it.id == grant.profileId && it.identity() == grant.identity
        } ?: run { store.report(grant, "Saved server changed or was removed; authorize again"); return@withContext Result.failure() }
        try {
            RandomAccessFile(store.lockFile(), "rw").use { leaseFile ->
                val lease = runCatching { leaseFile.channel.tryLock() }.getOrNull() ?: return@withContext Result.success()
                lease.use {
                    store.report(grant, "Checking outgoing folder…")
                    val target = store.destination(grant)
                    val queue = WorkspaceQueue(applicationContext, cipher)
                    val existing = queue.list()
                    val outstanding = existing.count { it.receiveGrantId == grant.id && it.index < it.items.size }
                    val capacity = (10 - outstanding).coerceIn(0, 5)
                    if (capacity == 0) { store.report(grant, "Transfer queue full; open Transfers to review"); return@withContext Result.success() }
                    val known = existing.mapTo(HashSet()) { it.id }
                    val job = currentCoroutineContext()[Job]!!
                    val candidates = mutableListOf<WorkspaceBatch>()
                    val client = SftpWorkspace(profile)
                    client.useConnection { sftp ->
                        require(grant.source != sftp.realpath(".")) { "Choose a dedicated outgoing subfolder" }
                        workspaceDirectory(sftp, grant.source)
                        var seen = 0
                        val references = mutableListOf<String>()
                        sftp.ls(grant.source) { entry ->
                            job.ensureActive()
                            if (isStopped || !belongsToActiveProfile() || store.grant() != grant)
                                throw CancellationException()
                            val attrs = entry.attrs
                            val name = entry.filename
                            if (grant.requestRoots.isNotEmpty() && attrs.isReg && !attrs.isLink &&
                                attrs.size in 1..8192L && sftpRequestRecord(name) && references.size < 64) {
                                references += WorkspacePath.child(grant.source, name)
                            }
                            if (attrs.isReg && !attrs.isLink && WorkspacePath.localName(name) && !name.startsWith('.')) {
                                val item = WorkspaceItem(WorkspacePath.child(grant.source, name), name, false,
                                    attrs.size, attrs.mTime.toLong())
                                if (grant.accepts(item)) {
                                    val batch = grant.batch(item)
                                    if (candidates.size < capacity && batch.id !in known && target.findFile(name) == null) candidates += batch
                                }
                            }
                            seen++
                            if (seen >= 2000) ChannelSftp.LsEntrySelector.BREAK
                            else ChannelSftp.LsEntrySelector.CONTINUE
                        }
                        // Resolve only after ls returns; JSch channels cannot nest SFTP operations in an ls callback.
                        val direct = mutableListOf<WorkspaceBatch>()
                        for (record in references) {
                            job.ensureActive()
                            if (isStopped || !belongsToActiveProfile() || store.grant() != grant) throw CancellationException()
                            val item = try { requestedItem(sftp, grant, record) }
                                catch (e: CancellationException) { throw e }
                                catch (_: IllegalArgumentException) { null }
                                catch (_: java.nio.charset.CharacterCodingException) { null }
                                catch (e: com.jcraft.jsch.SftpException) {
                                    if (e.id in setOf(ChannelSftp.SSH_FX_NO_SUCH_FILE, ChannelSftp.SSH_FX_PERMISSION_DENIED)) null else throw e
                                } ?: continue
                            val batch = grant.batch(item)
                            if (batch.id !in known && target.findFile(item.relative) == null &&
                                direct.none { it.id == batch.id || it.items.single().relative == item.relative }) direct += batch
                            if (direct.size >= capacity) break
                        }
                        // Explicit references take priority over ordinary outgoing files.
                        val combined = (direct + candidates).distinctBy { it.items.single().relative }.take(capacity)
                        candidates.clear()
                        candidates.addAll(combined)
                    }
                    var queued = 0
                    for (batch in candidates) {
                        ensureActive()
                        if (!belongsToActiveProfile() || !store.authorized(batch)) break
                        if (queue.writeNew(batch)) {
                            WorkspaceQueue.enqueue(applicationContext, batch.id)
                            queued++
                        }
                    }
                    store.report(grant, if (queued > 0) "$queued file(s) queued · see Transfers"
                        else if (outstanding > 0) "$outstanding pending transfer(s) · see Transfers"
                        else "Checked · no new eligible files")
                }
            }
            Result.success()
        } catch (e: CancellationException) { throw e }
        catch (e: WorkspaceConnectionException) {
            store.report(grant, e.message ?: "SSH connection failed")
            if (runAttemptCount < 3) Result.retry() else Result.failure()
        } catch (e: Exception) {
            store.report(grant, when (e) {
                is SecurityException -> "Destination permission denied; authorize again"
                is IllegalArgumentException -> "Check authorized destination and canonical outgoing folder"
                is com.jcraft.jsch.SftpException -> "SFTP listing failed; check folder permissions"
                else -> "Check failed (${e.javaClass.simpleName}); retry available"
            })
            if (runAttemptCount < 3) Result.retry() else Result.failure()
        }
    }
}

internal object SftpReceiveSchedule {
    private fun constraints() = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
    fun update(context: Context, enabled: Boolean) {
        if (ProfileRuntime.switching) return
        val manager = WorkManager.getInstance(context)
        val name = profileWorkName("sftp-receive-poll")
        if (!enabled) {
            manager.cancelUniqueWork(name)
            manager.cancelUniqueWork(profileWorkName("sftp-receive-now"))
            return
        }
        val request = PeriodicWorkRequestBuilder<SftpReceivePollWorker>(15, TimeUnit.MINUTES)
            .setConstraints(constraints()).forProfile().build()
        manager.enqueueUniquePeriodicWork(name, ExistingPeriodicWorkPolicy.KEEP, request)
    }
    fun checkNow(context: Context) {
        if (ProfileRuntime.switching) return
        val request = OneTimeWorkRequestBuilder<SftpReceivePollWorker>()
            .setConstraints(constraints()).forProfile().build()
        WorkManager.getInstance(context).enqueueUniqueWork(profileWorkName("sftp-receive-now"), ExistingWorkPolicy.KEEP, request)
    }
    fun revoke(context: Context, store: SftpReceiveStore, queue: WorkspaceQueue) {
        val grant = store.grant()
        store.disable()
        update(context, false)
        if (grant != null) queue.list().filter { it.receiveGrantId == grant.id && it.index < it.items.size }
            .forEach { WorkspaceQueue.pause(context, it.id) }
    }
}
