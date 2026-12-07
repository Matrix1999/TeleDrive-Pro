package com.drdisagree.teledrive.data.repository

import com.drdisagree.teledrive.domain.model.BackupState
import com.drdisagree.teledrive.domain.model.ExclusionType
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class CloudBackupDeletionTest {
    @Test fun removesOnlyTelegramCopiesAndKeepsPhoneFile() = runBlocking {
        SyncHarness().use { h ->
            val db = h.database
            h.telegram.documents = listOf(document(20, h.caption(manifest("f1","original.jpg"))))
            h.newSync().fullResync()
            val local = File(h.storagePaths.filesDir,"original.jpg").apply { parentFile.mkdirs(); writeText("keep me") }
            db.fileDao().setLocalPath("f1",local.absolutePath)
            val repo = CloudBackupDeletion(h.activeChannel,h.telegram,db.fileDao(),db.folderDao(),
                db.filePartDao(),db.backupDao(),db.transferDao(),db.exclusionDao(),h.settings,h.scheduler,db.folderTombstoneDao())
            val result = repo.remove(setOf("f1"),emptySet(),false)
            assertEquals(1,result.removed)
            assertEquals(0,result.failed)
            assertTrue(h.telegram.deletedMessages.contains(20L))
            assertEquals("keep me",local.readText())
            val retained = db.fileDao().byId("f1")!!
            assertNull(retained.messageId)
            assertEquals(BackupState.NONE,retained.backupState)
            assertTrue(db.exclusionDao().enabled(TEST_CHAT).any { it.type == ExclusionType.FILE_PATH && it.value == local.absolutePath })
        }
    }
    @Test fun progressCountsOnlyConfirmedDeletesAndReportsFailures() = runBlocking {
        SyncHarness().use { h ->
            val db = h.database
            h.telegram.documents = listOf(
                document(20, h.caption(manifest("f1", "photo.jpg"))),
                document(21, h.caption(manifest("f2", "music.mp3")))
            )
            h.newSync().fullResync()
            val repo = CloudBackupDeletion(h.activeChannel,h.telegram,db.fileDao(),db.folderDao(),
                db.filePartDao(),db.backupDao(),db.transferDao(),db.exclusionDao(),h.settings,h.scheduler,db.folderTombstoneDao())
            val observed = mutableListOf<CloudDeletionProgress>()
            h.telegram.onDelete = {
                observed += requireNotNull(repo.progress.value)
                // A second tap must not schedule another destructive operation.
                assertNotNull(repo.remove(emptySet(), emptySet(), true).message)
                if (21L in it) error("Simulated Telegram failure")
            }
            val result = repo.remove(emptySet(), emptySet(), true)
            assertEquals(2, observed.size)
            assertEquals(0, observed[0].processed)
            assertEquals(1, observed[1].processed)
            assertTrue(observed.all { it.total == 2 && it.running && it.currentName != null })
            assertEquals(1, result.removed)
            assertEquals(1, result.failed)
            val final = requireNotNull(repo.progress.value)
            assertFalse(final.running)
            assertEquals(1f, final.fraction, 0f)
            assertEquals(0, final.remaining)
            assertNotNull(db.fileDao().byId("f2"))
            repo.dismissProgress()
            assertNull(repo.progress.value)
        }
    }
}
