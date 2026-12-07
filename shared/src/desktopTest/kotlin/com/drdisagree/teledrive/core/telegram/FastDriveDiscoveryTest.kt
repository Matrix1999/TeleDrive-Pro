package com.drdisagree.teledrive.core.telegram

import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class FastDriveDiscoveryTest {
    @Test fun retainsVerifiedDriveWhenAnotherSourceNeverResponds() = runTest {
        val result = FastDriveDiscovery(budgetMs = 1_000, graceMs = 50).find(
            listOf(
                FastDriveDiscovery.Source { publish -> publish(listOf(11L)); true },
                FastDriveDiscovery.Source(exhaustive = true) { awaitCancellation() }
            )
        ) { StorageChannel(it, "TeleDrive", -1) }
        assertEquals(listOf(11L), result.map { it.chatId })
    }

    @Test fun findsArchivedAndMainDrivesWithoutDuplicateValidation() = runTest {
        val checked = mutableListOf<Long>()
        val result = FastDriveDiscovery(1_000, 100).find(
            listOf(
                FastDriveDiscovery.Source(exhaustive = true) { publish -> publish(listOf(1L, 2L)); true },
                FastDriveDiscovery.Source(exhaustive = true) { publish -> delay(10); publish(listOf(2L, 3L)); true }
            )
        ) { id -> checked.add(id); if (id == 1L) null else StorageChannel(id, "TeleDrive", -1) }
        assertEquals(listOf(2L, 3L), result.map { it.chatId })
        assertEquals(3, checked.size)
    }

    @Test fun incompleteListCannotBeMistakenForEmptyAccount() = runTest {
        try {
            FastDriveDiscovery(100, 20).find(listOf(
                FastDriveDiscovery.Source(exhaustive = true) { true },
                FastDriveDiscovery.Source(exhaustive = true) { awaitCancellation() }
            )) { null }
            fail("Incomplete discovery should fail")
        } catch (e: TelegramException) { assertEquals(408, e.code) }
    }

    @Test fun completeEmptyListsPermitExplicitCreation() = runTest {
        val result = FastDriveDiscovery(100, 20).find(listOf(
            FastDriveDiscovery.Source(exhaustive = true) { true },
            FastDriveDiscovery.Source(exhaustive = true) { true }
        )) { null }
        assertTrue(result.isEmpty())
    }

    @Test fun failedValidationDoesNotProveEmptyAccount() = runTest {
        try {
            FastDriveDiscovery(1_000, 20).find(listOf(
                FastDriveDiscovery.Source(exhaustive = true) { publish -> publish(listOf(9L)); true }
            )) { throw TelegramException(408, "timeout") }
            fail("Unverified candidate must not permit creation")
        } catch (e: TelegramException) { assertEquals(408, e.code) }
    }

    @Test fun timeoutRetriesButRateLimitDoesNot() = runTest {
        var attempts = 0
        assertEquals("ok", discoveryRequest {
            if (++attempts == 1) delay(3_000)
            "ok"
        })
        assertEquals(2, attempts)
        attempts = 0
        try {
            discoveryRequest<String> { attempts++; throw TelegramException(429, "FLOOD_WAIT", 30) }
            fail("Rate limit must propagate")
        } catch (e: TelegramException) { assertEquals(429, e.code) }
        assertEquals(1, attempts)
    }
}
