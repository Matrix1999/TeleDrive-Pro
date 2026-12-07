package com.drdisagree.teledrive.core.files

import com.drdisagree.teledrive.core.accounts.ProfileRuntime
import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.net.toUri
import com.drdisagree.teledrive.core.common.SafeLog
import java.io.File

/**
 * Files the app can already read are used in place so nothing is duplicated; anything else is
 * copied, since a content URI grant may not survive a reboot.
 */
class AndroidFileImporter(
    private val context: Context
) : FileImporter {

    override fun import(reference: String): ImportedFile? {
        val direct = runCatching { File(reference) }.getOrNull()?.takeIf { it.isFile }
        if (direct != null) {
            return ImportedFile(direct.absolutePath, direct.name, direct.length())
        }
        return import(reference.toUri())
    }

    private fun import(uri: Uri): ImportedFile? {
        if (uri.scheme == ContentResolver.SCHEME_FILE) {
            val direct = uri.path?.let(::File)?.takeIf { it.isFile }
            if (direct != null) {
                return ImportedFile(direct.absolutePath, direct.name, direct.length())
            }
        }
        // A content provider can expose a meaningful DISPLAY_NAME while the
        // underlying path is a generated storage alias.
        val providerMetadata = runCatching { queryMetadata(uri) }.getOrNull()
        readablePath(uri)?.let { source ->
            val visibleName = providerMetadata?.first?.takeIf { it.isNotBlank() }?.let(FileNameUtils::sanitize) ?: source.name
            return ImportedFile(source.absolutePath, visibleName, source.length())
        }

        val metadata = providerMetadata ?: run {
            SafeLog.w(TAG, "Import failed: the provider returned no metadata")
            return null
        }
        val displayName = FileNameUtils.sanitize(metadata.first.ifBlank { "unnamed" }).let { if (it == "." || it == "..") "unnamed" else it }
        val targetDir = File(ProfileRuntime.files(context), IMPORT_DIR).apply { mkdirs() }

        val target = runCatching {
            synchronized(importLock) {
                val stagingName = FileNameUtils.uniqueName(displayName) { File(targetDir, it).exists() }
                File(targetDir, stagingName).also { check(it.createNewFile()) }
            }
        }.getOrElse { return null }

        return runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                target.outputStream().buffered().use { output -> input.copyTo(output) }
            } ?: run {
                SafeLog.w(TAG, "Import failed: the provider refused to open the document")
                return null
            }
            ImportedFile(target.absolutePath, displayName, target.length())
        }.getOrElse {
            SafeLog.w(TAG, "Import failed", it)
            target.delete()
            null
        }
    }

    override fun discard(imported: ImportedFile) {
        if (isStaged(imported.path)) File(imported.path).delete()
    }

    override fun expand(reference: String): List<ImportSource> =
        expandDirectory(reference) ?: listOf(ImportSource(reference, ""))

    override fun isStaged(path: String): Boolean =
        File(path).parentFile == File(ProfileRuntime.files(context), IMPORT_DIR)

    override fun sweepOrphans(referencedPaths: Set<String>) {
        val staged = File(ProfileRuntime.files(context), IMPORT_DIR).listFiles() ?: return
        staged.filter { it.isFile && it.absolutePath !in referencedPaths }
            .forEach { orphan ->
                SafeLog.d(TAG, "Dropping an orphaned import of ${orphan.length()} bytes")
                orphan.delete()
            }
    }

    private fun readablePath(uri: Uri): File? {
        val candidate = DocumentTreePaths.documentToFilePath(context, uri) ?: return null
        val file = File(candidate)
        return file.takeIf { it.isFile && it.canRead() && it.length() > 0 }
    }

    private fun queryMetadata(uri: Uri): Pair<String, Long>? =
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            if (!cursor.moveToFirst()) return@use null
            val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
            val name = if (nameIndex >= 0) cursor.getString(nameIndex) else null
            val size = if (sizeIndex >= 0) cursor.getLong(sizeIndex) else 0L
            name.orEmpty() to size
        }

    companion object {
        private val importLock = Any()
        private const val TAG = "FileImporter"
        private const val IMPORT_DIR = "imports"
    }
}
