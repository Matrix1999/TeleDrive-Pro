package com.drdisagree.teledrive.data.repository

import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class CloudDeletionCheckpointTest {
    @Test fun checkpointSurvivesReopeningAndDoesNotCrossDrives() {
        val dir = Files.createTempDirectory("td-deletion-test").toFile()
        val paths = object : com.drdisagree.teledrive.core.files.AppStoragePaths {
            override val filesDir = dir
            override val cacheDir = dir
            override val externalCacheDir = null
            override val externalStorageRoot = null
        }
        try {
            val initial = CloudDeletionCheckpoint(123, mapOf("file-a" to listOf(1L, 2L), "file-b" to listOf(3L)), 2)
            CloudDeletionCheckpointStore(paths).write(initial)
            val reopened = CloudDeletionCheckpointStore(paths)
            assertEquals(initial, reopened.read(123))
            assertNull(reopened.read(124))
            val progress = initial.copy(pending = mapOf("file-b" to listOf(3L)), removed = 1)
            reopened.write(progress)
            assertEquals(progress, CloudDeletionCheckpointStore(paths).read(123))
            reopened.clear(123)
            assertNull(reopened.read(123))
        } finally { dir.deleteRecursively() }
    }
}
