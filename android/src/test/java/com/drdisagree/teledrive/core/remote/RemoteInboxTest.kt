package com.drdisagree.teledrive.core.remote

import org.junit.Assert.*
import org.junit.Test

class RemoteInboxTest {
    private val valid = RemoteOffer("f1c2fbc1-14a2-4b0a-a10f-04c635b3f602", "video.mp4", 10, "a".repeat(64), "Videos/2026")
    @Test fun validOffer() {
        assertTrue(valid.valid())
        assertEquals(listOf("Videos", "2026"), valid.folderSegments())
    }
    @Test fun rejectPathsAndInvalidManifests() {
        for (name in listOf("../a", "/tmp/a", "a/b", "..", ".hidden", "a:b", "a\\b"))
            assertFalse(name, valid.copy(name = name).valid())
        for (folder in listOf("../", "A/../B", "/A", "A//B", "A/"))
            assertFalse(folder, valid.copy(folder = folder).valid())
        assertFalse(valid.copy(size = 0).valid())
        assertFalse(valid.copy(sha256 = "bad").valid())
        assertFalse(valid.copy(id = "wrong").valid())
    }
    @Test fun autoReceiveAcceptsOnlyBoundedFlatOffers() {
        val grant = AutoReceiveGrant(RemoteInboxConfig("https://example.org", "x".repeat(43)), "content://test/tree/dest", "grant")
        val flat = valid.copy(folder = "")
        assertTrue(grant.accepts(flat))
        assertFalse(grant.accepts(valid))
        assertFalse(grant.accepts(flat.copy(name = "../bad")))
        assertFalse(grant.accepts(flat.copy(size = 512L * 1024 * 1024 + 1)))
    }
    @Test fun onlyHttpsFixedOrigin() {
        val token = "x".repeat(43)
        assertTrue(RemoteInboxConfig("https://example.org", token).valid())
        for (url in listOf("http://example.org", "https://user@example.org", "https://example.org/files", "https://example.org/?x=y"))
            assertFalse(url, RemoteInboxConfig(url, token).valid())
    }
}
