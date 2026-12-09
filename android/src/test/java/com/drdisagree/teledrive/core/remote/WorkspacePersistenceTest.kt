package com.drdisagree.teledrive.core.remote

import java.io.ByteArrayOutputStream
import java.util.UUID
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class WorkspacePersistenceTest {
    private fun plan() = WorkspaceBatch(profileId = UUID.randomUUID().toString(), identity = "example",
        upload = false, tree = "content://provider/tree/selected", items = listOf(
            WorkspaceItem("/project", "project", true),
            WorkspaceItem("/project/data.txt", "project/data.txt", false, 5, 100)
        ))
    @Test fun batchRoundTripRetainsProgressAndPaths() {
        val batch = plan().copy(index = 1, publishing = true, temporaryUri = "content://provider/document/partial")
        assertTrue(batch.valid())
        assertEquals(batch, Json.decodeFromString<WorkspaceBatch>(Json.encodeToString(batch)))
    }
    @Test fun rejectInvalidPathsDuplicateJobsAndIndices() {
        val batch = plan()
        assertFalse(batch.copy(index = 3).valid())
        assertFalse(batch.copy(items = listOf(batch.items[0], batch.items[0])).valid())
        for (relative in listOf("../file", "/file", "a/../file", "a//file")) {
            assertFalse(batch.copy(items = listOf(batch.items[1].copy(relative = relative))).valid())
        }
        assertFalse(batch.copy(items = listOf(batch.items[1].copy(remote = "/a/../file"))).valid())
    }
    @Test fun partialPrefixMustMatchExactly() {
        val data = "abcdefgh".toByteArray()
        workspacePrefix(data.inputStream(), "abcd".byteInputStream(), 4, {})
        assertTrue(runCatching { workspacePrefix(data.inputStream(), "abXd".byteInputStream(), 4, {}) }.isFailure)
        assertTrue(runCatching { workspacePrefix(data.inputStream(), "abc".byteInputStream(), 4, {}) }.isFailure)
    }
    @Test fun copyCountsAndHonorsCancellation() {
        val result = ByteArrayOutputStream()
        var bytes = 0L
        workspaceCopy("hello".byteInputStream(), result, {}, { bytes = it })
        assertEquals(5L, bytes)
        assertEquals("hello", result.toString("UTF-8"))
        assertTrue(runCatching { workspaceCopy("hello".byteInputStream(), result, { error("stop") }) }.isFailure)
    }
    @Test fun strictTextPreviewRejectsBinaryAndOversizedFiles() {
        assertEquals("hello π", WorkspaceFileOps.decodeText("hello π".toByteArray()))
        assertNull(WorkspaceFileOps.decodeText(byteArrayOf(0, 1)))
        assertNull(WorkspaceFileOps.decodeText(byteArrayOf(0xc3.toByte())))
        assertNull(WorkspaceFileOps.decodeText(ByteArray(WorkspaceFileOps.TEXT_LIMIT + 1) { 65 }))
    }
}
