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
}
