package com.drdisagree.teledrive.core.sharing

import com.drdisagree.teledrive.domain.model.*
import com.drdisagree.teledrive.core.crypto.StreamCrypto
import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString
import org.junit.Assert.*
import org.junit.Test

class CloudToolsManifestTest {
    @Test fun portablePreferencesNeverOverwriteDeviceSecurityOrAccount() {
        val original = UserPreferences(storageChatId = 123, theme = AppTheme.LIGHT,
            autoBackupEnabled = true, backupFolders = setOf("/phone/original"),
            encryptFiles = true, keyBackupCreated = true, appLockEnabled = true)
        val incoming = PortableSettings.from(UserPreferences(theme = AppTheme.CRIMSON, transferConcurrency = 6))
        val updated = incoming.applyTo(original)
        assertEquals(AppTheme.CRIMSON, updated.theme)
        assertEquals(6, updated.transferConcurrency)
        assertEquals(original.storageChatId, updated.storageChatId)
        assertEquals(original.backupFolders, updated.backupFolders)
        assertTrue(updated.autoBackupEnabled && updated.encryptFiles && updated.keyBackupCreated && updated.appLockEnabled)
    }
    @Test fun manifestRoundTripAndDriveIsolation() {
        val state = CloudToolsManifest(123, preferences = PortableSettings.from(UserPreferences()),
            tags = mapOf("work" to listOf("file-1")), playlists = mapOf("music" to listOf("file-2")))
        val crypto = StreamCrypto()
        val key = ByteArray(32) { 42 }
        val blob = crypto.encryptBytes(key, Json.encodeToString(state).toByteArray())
        val recovered = Json.decodeFromString<CloudToolsManifest>(crypto.decryptBytes(key, blob).decodeToString())
        assertEquals(state, recovered.validate(123))
        assertTrue(runCatching { recovered.validate(124) }.isFailure)
        assertTrue(runCatching { crypto.decryptBytes(ByteArray(32), blob) }.isFailure)
    }
}
