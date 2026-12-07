package com.drdisagree.teledrive.core.media

import com.drdisagree.teledrive.core.telegram.TelegramFileInfo
import org.junit.Assert.*
import org.junit.Test

class LocalCopyRangeTest {
    @Test fun completedCacheAndPartialRangeAreBounded() {
        val file = kotlin.io.path.createTempFile().toFile()
        try {
            file.writeBytes(ByteArray(20) { it.toByte() })
            val info = TelegramFileInfo(1, 20, file.absolutePath, true, false, 0, 20)
            assertArrayEquals(byteArrayOf(5, 6, 7), info.readAvailableRange(5, 3))
            assertNull(info.readAvailableRange(19, 2))
            val partial = info.copy(isDownloadingCompleted = false, downloadOffset = 5, downloadedPrefixSize = 4)
            assertArrayEquals(byteArrayOf(5, 6, 7, 8), partial.readAvailableRange(5, 4))
            assertNull(partial.readAvailableRange(4, 1))
            assertNull(partial.readAvailableRange(8, 2))
            file.writeBytes(ByteArray(6))
            assertNull(info.readAvailableRange(5, 3))
        } finally { file.delete() }
    }
}
