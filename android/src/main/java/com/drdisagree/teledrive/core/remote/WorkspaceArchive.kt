package com.drdisagree.teledrive.core.remote

import java.io.File
import java.io.OutputStream
import java.util.Date
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.apache.commons.compress.archivers.sevenz.SevenZArchiveEntry
import org.apache.commons.compress.archivers.sevenz.SevenZMethod
import org.apache.commons.compress.archivers.sevenz.SevenZMethodConfiguration
import org.apache.commons.compress.archivers.sevenz.SevenZOutputFile
import org.tukaani.xz.LZMA2Options

internal enum class WorkspaceArchiveFormat(val extension: String, val mime: String) {
    ZIP("zip", "application/zip"),
    SEVEN_Z("7z", "application/x-7z-compressed")
}

/** The caller supplies only verified regular-file bytes. No shell, remote writes or extraction. */
internal fun writeWorkspaceArchive(output: File, format: WorkspaceArchiveFormat,
    nodes: List<WorkspaceNode>, stop: () -> Unit, read: (WorkspaceNode, OutputStream) -> Unit) {
    require(nodes.isNotEmpty() && nodes.size <= 2000)
    require(nodes.map { it.relative }.distinct().size == nodes.size)
    require(nodes.all { it.relative.split('/').let { parts -> parts.size in 1..32 && parts.all(WorkspacePath::localName) } })
    when (format) {
        WorkspaceArchiveFormat.ZIP -> ZipOutputStream(output.outputStream().buffered()).use { zip ->
            zip.setLevel(6)
            for (node in nodes) {
                stop()
                val entry = ZipEntry(node.relative + if (node.folder) "/" else "")
                entry.time = node.modified.toLong() * 1000L
                zip.putNextEntry(entry)
                if (!node.folder) read(node, zip)
                zip.closeEntry()
            }
        }
        WorkspaceArchiveFormat.SEVEN_Z -> SevenZOutputFile(output).use { seven ->
            // Bound encoder memory on phones; preset 3 is a practical speed/ratio compromise.
            seven.setContentMethods(listOf(SevenZMethodConfiguration(SevenZMethod.LZMA2, LZMA2Options(3))))
            val sink = object : OutputStream() {
                override fun write(b: Int) { seven.write(b) }
                override fun write(b: ByteArray, off: Int, len: Int) { seven.write(b, off, len) }
            }
            for (node in nodes) {
                stop()
                val entry = SevenZArchiveEntry().apply {
                    setName(node.relative)
                    setDirectory(node.folder)
                    setLastModifiedDate(Date(node.modified.toLong() * 1000L))
                }
                seven.putArchiveEntry(entry)
                if (!node.folder) read(node, sink)
                seven.closeArchiveEntry()
            }
        }
    }
    stop()
}
