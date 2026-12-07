package com.drdisagree.teledrive.core.sharing

import com.drdisagree.teledrive.core.crypto.StreamCrypto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShareRecoveryCodecTest {
    private val codec = ShareRecoveryCodec(StreamCrypto())
    private val key = ByteArray(32) { it.toByte() }
    private val chat = -100123L
    private val link = ShareRecoveryLink("a".repeat(32), "file-id", chat, 42, 0)
    private val config = ShareRecoverySettings(true, "https://example.invalid")
    private val initial = ShareRecoveryManifest(chatId = chat, settings = config, links = listOf(link))

    @Test
    fun roundTripPreservesOriginalTokenAndSettings() {
        val encrypted = codec.encode(key, initial)
        assertFalse(encrypted.decodeToString().contains(link.token))
        assertFalse(encrypted.decodeToString().contains(config.domain))
        assertEquals(initial, codec.decode(key, chat, encrypted))
    }

    @Test
    fun rejectsWrongKeyWrongDriveAndCorruptCiphertext() {
        val encrypted = codec.encode(key, initial)
        assertTrue(runCatching { codec.decode(ByteArray(32), chat, encrypted) }.isFailure)
        assertTrue(runCatching { codec.decode(key, chat - 1, encrypted) }.isFailure)
        encrypted[encrypted.lastIndex] = (encrypted.last().toInt() xor 1).toByte()
        assertTrue(runCatching { codec.decode(key, chat, encrypted) }.isFailure)
    }

    @Test
    fun expiryChangesAndRevocationsSurviveReplay() {
        val expiry = link.copy(expires = 123456)
        val updated = mergeShareRecovery(initial, ShareRecoveryManifest(chatId = chat, links = listOf(expiry)))
        assertEquals(expiry, updated.links.single())
        val revoked = expiry.copy(revoked = true)
        val removed = mergeShareRecovery(updated, ShareRecoveryManifest(chatId = chat, links = listOf(revoked)))
        val replay = mergeShareRecovery(removed, initial)
        assertEquals(revoked, replay.links.single())
        assertEquals(config, replay.settings)
    }

    @Test
    fun independentConcurrentLinksAreNotLost() {
        val other = link.copy(token = "b".repeat(32), fileId = "another", messageId = 43)
        val combined = mergeShareRecovery(initial, ShareRecoveryManifest(chatId = chat, links = listOf(other)))
        assertEquals(setOf(link, other), combined.links.toSet())
    }
    @Test fun protectedPolicyRoundTripAndWrongPassword() {
        val password = "test-password-123".toCharArray()
        val policy = ShareAccessPolicy.create(password, 5)
        assertTrue(policy.valid())
        assertTrue(policy.verify(password))
        assertFalse(policy.verify("wrong-password".toCharArray()))
        val protected = link.copy(policy = policy, displayName = "document.pdf")
        val manifest = initial.copy(version = 2, links = listOf(protected))
        assertEquals(manifest, codec.decode(key, chat, codec.encode(key, manifest)))
        assertTrue(runCatching { codec.encode(key, manifest.copy(version = 1)) }.isFailure)
        assertFalse(policy.copy(salt = "broken").valid())
        assertFalse(policy.copy(maxDownloads = -1).valid())
    }

    @Test fun revocationOfProtectedLinkCannotBeReplayed() {
        val protected = link.copy(policy = ShareAccessPolicy(maxDownloads = 3))
        val state = initial.copy(version = 2, links = listOf(protected))
        val revoked = protected.copy(revoked = true)
        val updated = mergeShareRecovery(state, state.copy(links = listOf(revoked)))
        assertEquals(revoked, mergeShareRecovery(updated, state).links.single())
        assertEquals(2, mergeShareRecovery(initial, state).version)
    }
    @Test fun advancedAccessRulesRequireVersionThreeAndRoundTrip() {
        val once = ShareAccessPolicy(maxDownloads = 1, accessMode = ShareAccessMode.VIEW_ONCE, allowDownload = false)
        val single = ShareAccessPolicy(maxDownloads = 1, accessMode = ShareAccessMode.SINGLE_DOWNLOAD)
        val preview = ShareAccessPolicy(allowDownload = false)
        for (policy in listOf(once, single, preview)) {
            assertTrue(policy.valid())
            assertEquals(3, policy.journalVersion)
            val record = initial.copy(version = 3, links = listOf(link.copy(policy = policy)))
            assertEquals(record, codec.decode(key, chat, codec.encode(key, record)))
            assertTrue(runCatching { codec.encode(key, record.copy(version = 2)) }.isFailure)
        }
        assertFalse(once.copy(allowDownload = true).valid())
        assertFalse(once.copy(maxDownloads = 0).valid())
        assertFalse(single.copy(maxDownloads = 2).valid())
        assertFalse(single.copy(allowDownload = false).valid())
        assertTrue(ShareAccessPolicy().valid())
        assertEquals(1, ShareAccessPolicy().journalVersion)
        assertEquals(2, ShareAccessPolicy(maxDownloads = 5).journalVersion)
    }
}
