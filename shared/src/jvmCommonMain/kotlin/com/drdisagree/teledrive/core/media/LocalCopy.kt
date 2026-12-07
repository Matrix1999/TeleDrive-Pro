package com.drdisagree.teledrive.core.media

import com.drdisagree.teledrive.core.telegram.TelegramFileInfo
import java.io.File

internal val TelegramFileInfo.hasLocalCopy: Boolean
    get() = isDownloadingCompleted && localPath?.let { File(it).isFile } == true

/** TDLib may reject ReadFilePart on a locally available file. Read only ranges
 * explicitly reported available by TDLib, never an arbitrary original phone path. */
internal fun TelegramFileInfo.readAvailableRange(position: Long, count: Long): ByteArray? {
    if (position < 0 || count <= 0 || count > Int.MAX_VALUE || position > sizeBytes || count > sizeBytes - position) return null
    if (!isDownloadingCompleted && (position < downloadOffset ||
            position - downloadOffset > downloadedPrefixSize ||
            count > downloadedPrefixSize - (position - downloadOffset))) return null
    val path = localPath ?: return null
    return try {
        java.io.RandomAccessFile(path, "r").use { input ->
            if (position > input.length() || count > input.length() - position) return null
            ByteArray(count.toInt()).also { input.seek(position); input.readFully(it) }
        }
    } catch (_: java.io.IOException) { null }
}

internal suspend fun readTelegramRange(
    telegram: com.drdisagree.teledrive.core.telegram.TelegramClient,
    fileId: Int, position: Long, count: Long
): ByteArray? {
    // A complete range is mandatory for encrypted frames and reliable HTTP lengths.
    try {
        telegram.readFilePart(fileId, position, count).takeIf { it.size.toLong() == count }?.let { return it }
    } catch (e: kotlinx.coroutines.CancellationException) { throw e }
    catch (_: Exception) { /* fall back to TDLib's own local file */ }
    return try { telegram.getFileInfo(fileId).readAvailableRange(position, count) }
    catch (e: kotlinx.coroutines.CancellationException) { throw e }
    catch (_: Exception) { null }
}
