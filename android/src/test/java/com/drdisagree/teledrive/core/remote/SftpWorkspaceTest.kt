package com.drdisagree.teledrive.core.remote

import com.jcraft.jsch.HostKeyRepository
import org.junit.Assert.*
import org.junit.Test

class SftpWorkspaceTest {
    @Test fun pathNavigation() {
        assertEquals("/", WorkspacePath.parent("/home"))
        assertEquals("/home/projects", WorkspacePath.child("/home", "projects"))
        assertEquals("/home", WorkspacePath.parent("/home/projects"))
        assertEquals("/.hidden", WorkspacePath.child("/", ".hidden"))
        assertTrue(WorkspacePath.localName(".hidden"))
        assertFalse(WorkspacePath.localName("a:b"))
    }

    @Test fun rejectAmbiguousPaths() {
        for (name in listOf("..", ".", "a/b", "a*b", "a?b", "a[b]", "a\\b", "\n"))
            assertFalse(name, WorkspacePath.safeName(name))
        for (path in listOf("relative", "/a/../b", "/a//b", "/a/"))
            assertTrue(path, runCatching { WorkspacePath.checked(path) }.isFailure)
    }

    @Test fun strictHostPin() {
        val known = byteArrayOf(1, 2, 3)
        val pin = PinnedWorkspaceHostKey(PinnedWorkspaceHostKey.fingerprint(known))
        assertEquals(HostKeyRepository.OK, pin.check("server", known))
        assertEquals(HostKeyRepository.CHANGED, pin.check("server", byteArrayOf(4, 5, 6)))
    }

    @Test fun requiresOneCredentialAndValidPin() {
        val p = WorkspaceProfile(label = "Example", host = "example.org", user = "owner",
            fingerprint = PinnedWorkspaceHostKey.fingerprint(byteArrayOf(1)), password = "example")
        assertTrue(p.valid())
        assertFalse(p.copy(fingerprint = "unknown").valid())
        assertFalse(p.copy(password = "").valid())
        assertFalse(p.copy(privateKey = "key").valid())
    }
}
