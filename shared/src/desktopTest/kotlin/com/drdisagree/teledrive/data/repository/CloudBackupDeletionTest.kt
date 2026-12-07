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
}
