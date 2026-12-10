package com.drdisagree.teledrive.core.remote

import com.jcraft.jsch.ChannelSftp
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.security.MessageDigest
import java.util.UUID

internal data class WorkspaceNode(val path: String, val relative: String, val folder: Boolean,
    val size: Long, val modified: Int)

internal class WorkspaceFileOps(private val profile: WorkspaceProfile) {
    private val client = SftpWorkspace(profile)

    fun inspect(parent: String, names: List<String>, stop: () -> Unit): List<WorkspaceNode> =
        client.useConnection { inspect(it, parent, names, stop) }

    private fun inspect(sftp: ChannelSftp, parent: String, names: List<String>, stop: () -> Unit): List<WorkspaceNode> {
        val result = mutableListOf<WorkspaceNode>()
        workspaceDirectory(sftp, parent)
        fun visit(path: String, relative: String) {
            stop()
            require(result.size < 2000 && relative.split('/').size <= 32)
            val a = requireNotNull(workspaceAttributes(sftp, path))
            require(!a.isLink && (a.isDir || a.isReg)) { "Special files and symlinks are not supported" }
            result += WorkspaceNode(path, relative, a.isDir, a.size, a.mTime)
            if (a.isDir) {
                workspaceDirectory(sftp, path)
                sftp.ls(path).map { it.filename }.filterNot { it == "." || it == ".." }.sorted().forEach {
                    visit(WorkspacePath.child(path, it), "$relative/$it")
                }
            }
        }
        names.distinct().sorted().forEach { visit(WorkspacePath.child(parent, it), it) }
        return result
    }

    private fun checkNode(sftp: ChannelSftp, node: WorkspaceNode) {
        val a = requireNotNull(workspaceAttributes(sftp, node.path))
        require(!a.isLink && a.isDir == node.folder &&
            (node.folder || (a.isReg && a.size == node.size && a.mTime == node.modified))) { "Source changed" }
    }

    fun deleteConfirmed(parent: String, names: List<String>, approved: List<WorkspaceNode>, stop: () -> Unit) =
        client.useConnection { sftp ->
            require(approved.isNotEmpty() && inspect(sftp, parent, names, stop) == approved) { "Selection changed; confirm again" }
            for (node in approved.asReversed()) {
                stop()
                workspaceDirectory(sftp, WorkspacePath.parent(node.path))
                checkNode(sftp, node)
                if (node.folder) sftp.rmdir(node.path) else sftp.rm(node.path)
            }
        }

    fun move(parent: String, names: List<String>, destination: String, stop: () -> Unit) =
        client.useConnection { sftp ->
            workspaceDirectory(sftp, parent)
            workspaceDirectory(sftp, destination)
            val pairs = names.distinct().map {
                val from = WorkspacePath.child(parent, it)
                val to = WorkspacePath.child(destination, it)
                val a = requireNotNull(workspaceAttributes(sftp, from))
                require(!a.isLink && (a.isDir || a.isReg))
                require(!destination.startsWith("$from/") && destination != from && to != from)
                workspaceAbsent(sftp, to)
                from to to
            }
            for ((from, to) in pairs) {
                stop()
                workspaceDirectory(sftp, WorkspacePath.parent(from))
                workspaceDirectory(sftp, WorkspacePath.parent(to))
                val a = requireNotNull(workspaceAttributes(sftp, from))
                require(!a.isLink && (a.isDir || a.isReg))
                workspaceAbsent(sftp, to)
                sftp.rename(from, to)
            }
        }

    fun copy(parent: String, names: List<String>, destination: String, cache: File, stop: () -> Unit) =
        client.useConnection { sftp ->
            workspaceDirectory(sftp, destination)
            val plan = inspect(sftp, parent, names, stop)
            for (name in names.distinct()) {
                val source = WorkspacePath.child(parent, name)
                require(destination != source && !destination.startsWith("$source/"))
                workspaceAbsent(sftp, WorkspacePath.child(destination, name))
            }
            for (node in plan) {
                stop()
                checkNode(sftp, node)
                val target = node.relative.split('/').fold(destination, WorkspacePath::child)
                workspaceDirectory(sftp, WorkspacePath.parent(node.path))
                workspaceDirectory(sftp, WorkspacePath.parent(target))
                workspaceAbsent(sftp, target)
                if (node.folder) {
                    sftp.mkdir(target)
                } else {
                    require(node.size <= cache.usableSpace)
                    val staged = File.createTempFile("workspace-copy-", ".part", cache)
                    val temp = WorkspacePath.child(WorkspacePath.parent(target), ".teledrive-${UUID.randomUUID()}.partial")
                    var published = false
                    try {
                        sftp.get(node.path).use { input ->
                            staged.outputStream().use { output -> workspaceCopy(input, output, stop) { require(it <= node.size) } }
                        }
                        require(staged.length() == node.size)
                        checkNode(sftp, node)
                        workspaceAbsent(sftp, temp)
                        staged.inputStream().use { input ->
                            sftp.put(temp, ChannelSftp.OVERWRITE).use { output -> workspaceCopy(input, output, stop) }
                        }
                        require(workspaceAttributes(sftp, temp)?.size == node.size)
                        sftp.get(temp).use { remote ->
                            staged.inputStream().use { local -> workspacePrefix(remote, local, node.size, stop) }
                        }
                        stop()
                        workspaceAbsent(sftp, target)
                        sftp.rename(temp, target)
                        published = true
                    } finally {
                        staged.delete()
                        if (!published) runCatching { sftp.rm(temp) }
                    }
                }
            }
        }

    /** Explicit read-only archive of a selected folder. Stream into a local seekable file. */
    fun archive(parent: String, name: String, format: WorkspaceArchiveFormat, output: File,
                stop: () -> Unit, progress: (Long, Long) -> Unit = { _, _ -> }) {
        require(WorkspacePath.localName(name))
        val plan = inspect(parent, listOf(name), stop)
        require(plan.firstOrNull()?.folder == true)
        require(plan.all { node -> node.relative.split('/').all(WorkspacePath::localName) })
        val total = plan.filterNot { it.folder }.fold(0L) { sum, node ->
            require(node.size >= 0 && node.size <= Long.MAX_VALUE - sum)
            sum + node.size
        }
        require(total <= output.parentFile!!.usableSpace) { "Not enough space for archive" }
        try {
            client.useConnection(total) { sftp ->
                require(inspect(sftp, parent, listOf(name), stop) == plan) { "Folder changed before archive" }
                var done = 0L
                writeWorkspaceArchive(output, format, plan, stop) { node, sink ->
                    workspaceDirectory(sftp, WorkspacePath.parent(node.path))
                    checkNode(sftp, node)
                    var received = 0L
                    sftp.get(node.path).use { input ->
                        workspaceCopy(input, sink, stop) {
                            require(it <= node.size)
                            received = it
                            progress(done + it, total)
                        }
                    }
                    require(received == node.size)
                    checkNode(sftp, node)
                    done += received
                }
                require(inspect(sftp, parent, listOf(name), stop) == plan) { "Folder changed during archive" }
                require(done == total)
                stop()
            }
        } catch (e: Exception) {
            output.delete()
            throw e
        }
    }

    fun readPreview(path: String, maxBytes: Int, stop: () -> Unit): ByteArray = client.useConnection { sftp ->
        workspaceDirectory(sftp, WorkspacePath.parent(path))
        readBounded(sftp, path, maxBytes, stop)
    }

    fun stagePreview(path: String, cache: File, extension: String, limit: Long, stop: () -> Unit): File =
        client.useConnection { sftp ->
            workspaceDirectory(sftp, WorkspacePath.parent(path))
            val before = requireNotNull(workspaceAttributes(sftp, path))
            require(before.isReg && !before.isLink && before.size in 1..limit &&
                before.size <= cache.usableSpace && extension.matches(Regex("[a-z0-9]{1,8}")))
            val file = File.createTempFile("workspace-preview-", ".$extension", cache)
            try {
                sftp.get(path).use { input ->
                    file.outputStream().use { output -> workspaceCopy(input, output, stop) { require(it <= before.size) } }
                }
                val after = requireNotNull(workspaceAttributes(sftp, path))
                require(after.isReg && !after.isLink && after.size == before.size &&
                    after.mTime == before.mTime && file.length() == before.size)
                stop()
                file
            } catch (e: Exception) { file.delete(); throw e }
        }

    private fun readBounded(sftp: ChannelSftp, path: String, maxBytes: Int, stop: () -> Unit): ByteArray {
        val attrs = requireNotNull(workspaceAttributes(sftp, path))
        require(attrs.isReg && !attrs.isLink && attrs.size in 0..maxBytes.toLong()) { "File too large for preview" }
        val out = ByteArrayOutputStream()
        sftp.get(path).use { input -> workspaceCopy(input, out, stop) { require(it <= maxBytes) } }
        require(out.size().toLong() == attrs.size)
        val after = requireNotNull(workspaceAttributes(sftp, path))
        require(after.isReg && !after.isLink && after.size == attrs.size && after.mTime == attrs.mTime)
        return out.toByteArray()
    }

    /** Explicit editor save; keep the original as a sibling backup instead of overwriting it in-place. */
    fun saveText(path: String, original: ByteArray, edited: String, stop: () -> Unit): String =
        client.useConnection { sftp ->
            val bytes = edited.toByteArray(Charsets.UTF_8)
            require(bytes.size <= TEXT_LIMIT && decodeText(original) != null)
            workspaceDirectory(sftp, WorkspacePath.parent(path))
            require(MessageDigest.isEqual(readBounded(sftp, path, TEXT_LIMIT, stop), original)) { "File changed since preview" }
            val attrs = requireNotNull(workspaceAttributes(sftp, path))
            val parent = WorkspacePath.parent(path)
            val id = UUID.randomUUID().toString()
            val temp = WorkspacePath.child(parent, ".teledrive-$id.partial")
            val backup = WorkspacePath.child(parent, ".teledrive-$id.backup")
            workspaceAbsent(sftp, temp)
            workspaceAbsent(sftp, backup)
            var saved = false
            var backedUp = false
            try {
                bytes.inputStream().use { input -> sftp.put(temp, ChannelSftp.OVERWRITE).use { workspaceCopy(input, it, stop) } }
                require(MessageDigest.isEqual(readBounded(sftp, temp, TEXT_LIMIT, stop), bytes))
                sftp.chmod(attrs.permissions and 0x1ff, temp)
                require(MessageDigest.isEqual(readBounded(sftp, path, TEXT_LIMIT, stop), original))
                stop()
                sftp.rename(path, backup)
                backedUp = true
                workspaceAbsent(sftp, path)
                sftp.rename(temp, path)
                saved = true
                backup
            } finally {
                if (!saved) {
                    if (backedUp && workspaceAttributes(sftp, path) == null) runCatching { sftp.rename(backup, path) }
                    runCatching { sftp.rm(temp) }
                }
            }
        }

    companion object {
        const val TEXT_LIMIT = 512 * 1024
        const val IMAGE_LIMIT = 12 * 1024 * 1024
        fun decodeText(bytes: ByteArray): String? = runCatching {
            require(bytes.size <= TEXT_LIMIT && bytes.none { it == 0.toByte() })
            Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString()
        }.getOrNull()
    }
}
