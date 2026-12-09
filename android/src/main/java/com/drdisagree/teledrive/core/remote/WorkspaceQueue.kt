package com.drdisagree.teledrive.core.remote

import android.content.Context
import android.net.Uri
import android.util.AtomicFile
import androidx.documentfile.provider.DocumentFile
import androidx.work.*
import com.drdisagree.teledrive.core.accounts.ProfileRuntime
import com.drdisagree.teledrive.core.accounts.forProfile
import com.drdisagree.teledrive.core.accounts.profileWorkName
import com.drdisagree.teledrive.core.crypto.CredentialCipher
import com.jcraft.jsch.ChannelSftp
import com.jcraft.jsch.SftpException
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
internal data class WorkspaceItem(
    val remote: String, val relative: String, val directory: Boolean,
    val size: Long = 0, val modified: Long = 0, val uri: String = ""
)

@Serializable
internal data class WorkspaceBatch(
    val id: String = UUID.randomUUID().toString(),
    val profileId: String, val identity: String, val upload: Boolean,
    val tree: String, val items: List<WorkspaceItem>,
    val index: Int = 0, val publishing: Boolean = false,
    val temporaryUri: String = "", val message: String = "Queued",
    val receiveGrantId: String? = null
) {
    fun valid(): Boolean = runCatching {
        require(UUID.fromString(id).toString() == id && UUID.fromString(profileId).toString() == profileId)
        require(items.isNotEmpty() && items.size <= 2000 && index in 0..items.size)
        require(items.all { item ->
            WorkspacePath.checked(item.remote) != "/" && item.size >= 0 &&
                item.relative.split('/').let { parts -> parts.size in 1..32 && parts.all(WorkspacePath::localName) }
        })
        require(items.map { it.remote }.distinct().size == items.size)
        if (receiveGrantId != null) require(!upload && items.size == 1 && !items.single().directory &&
            UUID.fromString(receiveGrantId).toString() == receiveGrantId)
    }.isSuccess
}

internal fun WorkspaceProfile.identity(): String = "$host:$port/$user/$fingerprint"

internal class WorkspaceQueue(context: Context, private val cipher: CredentialCipher) {
    private val directory = File(ProfileRuntime.noBackup(context), "workspace_queue").apply { mkdirs() }
    private fun record(id: String): AtomicFile {
        require(UUID.fromString(id).toString() == id)
        return AtomicFile(File(directory, "$id.json"))
    }
    fun part(id: String): File { record(id); return File(directory, "$id.part") }
    fun ready(id: String): File { record(id); return File(directory, "$id.ready") }
    fun read(id: String): WorkspaceBatch = synchronized(recordLock) {
        val bytes = cipher.decrypt(record(id).readFully())
        try { Json.decodeFromString<WorkspaceBatch>(bytes.decodeToString()).also { require(it.valid() && it.id == id) } }
        finally { bytes.fill(0) }
    }
    fun write(batch: WorkspaceBatch) = synchronized(recordLock) {
        require(batch.valid())
        val bytes = Json.encodeToString(batch).toByteArray()
        val sealed = try { cipher.encrypt(bytes) } finally { bytes.fill(0) }
        val file = record(batch.id)
        val out = file.startWrite()
        try { out.write(sealed); file.finishWrite(out) }
        catch (e: Exception) { file.failWrite(out); throw e }
    }
    fun writeNew(batch: WorkspaceBatch): Boolean = synchronized(recordLock) {
        if (record(batch.id).baseFile.exists()) false else { write(batch); true }
    }
    fun list(): List<WorkspaceBatch> = directory.listFiles().orEmpty()
        .filter { it.name.endsWith(".json") }.mapNotNull { runCatching { read(it.name.removeSuffix(".json")) }.getOrNull() }
    fun cleanPart(id: String) { part(id).delete(); ready(id).delete() }
    fun forgetCompleted(id: String) = synchronized(recordLock) { require(read(id).let { it.index == it.items.size }); cleanPart(id); record(id).delete() }
    companion object {
        private val recordLock = Any()
        fun workName(id: String) = profileWorkName("workspace:$id")
        fun enqueue(context: Context, id: String) {
            val request = OneTimeWorkRequestBuilder<WorkspaceTransferWorker>()
                .setInputData(workDataOf("id" to id))
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS).forProfile().build()
            WorkManager.getInstance(context).enqueueUniqueWork(workName(id), ExistingWorkPolicy.KEEP, request)
        }
        fun pause(context: Context, id: String) {
            WorkManager.getInstance(context).cancelUniqueWork(workName(id))
        }
    }
}

internal object WorkspacePlans {
    private fun check(items: List<WorkspaceItem>, relative: String) {
        require(items.size < 2000 && relative.split('/').let { it.size <= 32 && it.all(WorkspacePath::localName) }) {
            "Folder limit or unsupported filename"
        }
    }
    fun download(profile: WorkspaceProfile, parent: String, names: List<String>, tree: Uri): WorkspaceBatch {
        val items = mutableListOf<WorkspaceItem>()
        SftpWorkspace(profile).useConnection { sftp ->
            fun visit(path: String, relative: String) {
                check(items, relative)
                val attrs = sftp.lstat(path)
                require(!attrs.isLink && (attrs.isDir || attrs.isReg)) { "Symbolic links and special files are not transferred" }
                items += WorkspaceItem(path, relative, attrs.isDir, attrs.size, attrs.mTime.toLong())
                if (attrs.isDir) {
                    require(sftp.realpath(path) == path)
                    sftp.ls(path).forEach {
                        if (it.filename != "." && it.filename != "..")
                            visit(WorkspacePath.child(path, it.filename), "$relative/${it.filename}")
                    }
                }
            }
            names.distinct().forEach { visit(WorkspacePath.child(parent, it), it) }
        }
        return WorkspaceBatch(profileId = profile.id, identity = profile.identity(), upload = false,
            tree = tree.toString(), items = items)
    }
    fun upload(context: Context, profile: WorkspaceProfile, parent: String, uris: List<Uri>, folder: Boolean): WorkspaceBatch {
        val items = mutableListOf<WorkspaceItem>()
        fun visit(doc: DocumentFile, remoteParent: String, relativeParent: String) {
            val name = requireNotNull(doc.name)
            val relative = if (relativeParent.isEmpty()) name else "$relativeParent/$name"
            check(items, relative)
            val remote = WorkspacePath.child(remoteParent, name)
            require(doc.isDirectory || doc.isFile)
            items += WorkspaceItem(remote, relative, doc.isDirectory, doc.length(), doc.lastModified(), doc.uri.toString())
            if (doc.isDirectory) doc.listFiles().forEach { visit(it, remote, relative) }
        }
        uris.distinct().forEach { uri ->
            val doc = if (folder) DocumentFile.fromTreeUri(context, uri) else DocumentFile.fromSingleUri(context, uri)
            visit(requireNotNull(doc), parent, "")
        }
        return WorkspaceBatch(profileId = profile.id, identity = profile.identity(), upload = true,
            tree = if (folder) uris.single().toString() else "", items = items)
    }
}

internal fun workspaceAttributes(sftp: ChannelSftp, path: String): com.jcraft.jsch.SftpATTRS? =
    try { sftp.lstat(WorkspacePath.checked(path)) }
    catch (e: SftpException) { if (e.id == ChannelSftp.SSH_FX_NO_SUCH_FILE) null else throw e }

internal fun workspaceDirectory(sftp: ChannelSftp, path: String) {
    require(sftp.realpath(path) == path)
    val a = requireNotNull(workspaceAttributes(sftp, path))
    require(a.isDir && !a.isLink)
}
internal fun workspaceCreateDirectory(sftp: ChannelSftp, path: String) {
    workspaceDirectory(sftp, WorkspacePath.parent(path))
    if (workspaceAttributes(sftp, path) == null) sftp.mkdir(path)
    workspaceDirectory(sftp, path)
}
internal fun workspaceAbsent(sftp: ChannelSftp, path: String) {
    require(workspaceAttributes(sftp, path) == null) { "Destination already exists" }
}
internal fun workspaceCopy(input: InputStream, output: OutputStream, stop: () -> Unit, update: (Long) -> Unit = {}) {
    val buffer = ByteArray(128 * 1024)
    var count = 0L
    while (true) {
        stop()
        val n = input.read(buffer)
        if (n < 0) break
        output.write(buffer, 0, n)
        count += n
        update(count)
    }
}
internal fun workspacePrefix(remote: InputStream, local: InputStream, length: Long, stop: () -> Unit) {
    val left = ByteArray(64 * 1024)
    val right = ByteArray(64 * 1024)
    var remaining = length
    fun fill(input: InputStream, array: ByteArray, count: Int) {
        var offset = 0
        while (offset < count) {
            val n = input.read(array, offset, count - offset)
            require(n > 0) { "Partial data changed" }
            offset += n
        }
    }
    while (remaining > 0) {
        stop()
        val n = minOf(remaining, left.size.toLong()).toInt()
        fill(remote, left, n); fill(local, right, n)
        require((0 until n).all { left[it] == right[it] }) { "Partial data does not match source" }
        remaining -= n
    }
}
