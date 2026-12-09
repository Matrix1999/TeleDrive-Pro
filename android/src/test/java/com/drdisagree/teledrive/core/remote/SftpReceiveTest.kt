package com.drdisagree.teledrive.core.remote

import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

class SftpReceiveTest {
    private val grant = SftpReceiveGrant(profileId = UUID.randomUUID().toString(), identity = "test",
        source = "/outgoing", tree = "content://test/tree/dest")
    private val item = WorkspaceItem("/outgoing/test.txt", "test.txt", false, 88, 1)
    @Test fun acceptsOnlyFlatBoundedRegularFiles() {
        assertTrue(grant.accepts(item))
        assertFalse(grant.accepts(item.copy(remote = "/elsewhere/test.txt")))
        assertFalse(grant.accepts(item.copy(relative = "../test.txt")))
        assertFalse(grant.accepts(item.copy(remote = "/outgoing/.hidden", relative = ".hidden")))
        assertFalse(grant.accepts(item.copy(directory = true)))
        assertFalse(grant.accepts(item.copy(size = 512L * 1024 * 1024 + 1)))
        val largeGrant = grant.copy(maxBytes = 2L * 1024 * 1024 * 1024)
        assertTrue(largeGrant.accepts(item.copy(size = 1024L * 1024 * 1024)))
        assertTrue(largeGrant.accepts(item.copy(size = 2L * 1024 * 1024 * 1024)))
        assertFalse(largeGrant.accepts(item.copy(size = 2L * 1024 * 1024 * 1024 + 1)))
        assertFalse(grant.copy(maxBytes = Long.MAX_VALUE).accepts(item))
    }
    @Test fun oldGrantKeepsOriginalSizeLimit() {
        val json = kotlinx.serialization.json.Json.encodeToString(SftpReceiveGrant.serializer(), grant)
        val old = kotlinx.serialization.json.Json.decodeFromString(SftpReceiveGrant.serializer(), json)
        assertEquals(512L * 1024 * 1024, old.maxBytes)
    }
    @Test fun batchIsBoundToExactGrantAndDestination() {
        val batch = grant.batch(item)
        assertTrue(batch.valid())
        assertTrue(grant.accepts(batch))
        assertEquals(batch.id, grant.batch(item).id)
        assertNotEquals(batch.id, grant.batch(item.copy(modified = 2)).id)
        assertFalse(grant.accepts(batch.copy(tree = "content://test/tree/other")))
        assertFalse(grant.accepts(batch.copy(upload = true)))
        assertFalse(grant.accepts(batch.copy(identity = "other")))
        assertFalse(grant.accepts(batch.copy(receiveGrantId = UUID.randomUUID().toString())))
    }
}
