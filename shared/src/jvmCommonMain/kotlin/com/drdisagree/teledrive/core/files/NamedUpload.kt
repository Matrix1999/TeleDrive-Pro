package com.drdisagree.teledrive.core.files

import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext

/**
 * TDLib InputFileLocal derives the document name from the actual path. Keep
 * the source untouched and only stage when its basename differs from the
 * intended visible document name. Each transfer has its own temporary directory.
 */
fun <T> namedUpload(
    sourcePath: String, requestedName: String, cacheDir: File,
    send: (String) -> Flow<T>
): Flow<T> = flow {
    val source = File(sourcePath)
    val safeName = FileNameUtils.sanitize(requestedName).let {
        if (it == "." || it == "..") "unnamed" else it
    }
    if (source.name == safeName) {
        emitAll(send(sourcePath))
        return@flow
    }
    val root = File(cacheDir, "named-uploads").apply { mkdirs() }
    val directory = Files.createTempDirectory(root.toPath(), "upload-").toFile()
    val target = File(directory, safeName)
    try {
        withContext(Dispatchers.IO) {
            val linked = runCatching { Files.createLink(target.toPath(), source.toPath()) }.isSuccess
            if (!linked) {
                source.inputStream().buffered().use { input ->
                    target.outputStream().buffered().use { output ->
                        val bytes = ByteArray(256 * 1024)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val n = input.read(bytes)
                            if (n < 0) break
                            output.write(bytes, 0, n)
                        }
                    }
                }
            }
        }
        emitAll(send(target.absolutePath))
    } finally {
        directory.deleteRecursively()
    }
}
