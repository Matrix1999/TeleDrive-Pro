package com.drdisagree.teledrive.core.sharing

import com.drdisagree.teledrive.core.crypto.StreamCrypto
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Internal encrypted journal. Each document is an immutable delta, not a stale overwrite. */
@Serializable
data class ShareRecoveryManifest(
    val version: Int = 1,
    val chatId: Long,
    val settings: ShareRecoverySettings? = null,
    val links: List<ShareRecoveryLink> = emptyList()
) {
    companion object {
        const val FILE_NAME = "teledrive.sharing.bin"
        const val MARKER = "#teledrive-sharing-v1"
    }
}

@Serializable
data class ShareRecoverySettings(val cloudflare: Boolean, val domain: String)

@Serializable
data class ShareRecoveryLink(
    val token: String,
    val fileId: String,
    val chatId: Long,
    val messageId: Long,
    val expires: Long,
    val revoked: Boolean = false,
    val policy: ShareAccessPolicy = ShareAccessPolicy(),
    val displayName: String? = null
)

class ShareRecoveryCodec(private val crypto: StreamCrypto) {
    private val magic = byteArrayOf(0x54, 0x44, 0x53, 0x52) // TDSR
    private val json = Json { ignoreUnknownKeys = true }

    fun encode(key: ByteArray, manifest: ShareRecoveryManifest): ByteArray {
        validate(manifest, manifest.chatId)
        return magic + crypto.encryptBytes(key, json.encodeToString(manifest).encodeToByteArray())
    }

    fun decode(key: ByteArray, chatId: Long, blob: ByteArray): ShareRecoveryManifest {
        require(blob.size > magic.size && blob.copyOfRange(0, magic.size).contentEquals(magic))
        val manifest = json.decodeFromString<ShareRecoveryManifest>(
            crypto.decryptBytes(key, blob.copyOfRange(magic.size, blob.size)).decodeToString()
        )
        validate(manifest, chatId)
        return manifest
    }

    private fun validate(manifest: ShareRecoveryManifest, chatId: Long) {
        require(manifest.version in 1..2 && manifest.chatId == chatId && chatId != 0L)
        require(manifest.links.all {
            it.chatId == chatId && it.messageId != 0L && it.fileId.isNotBlank() &&
                it.expires >= 0 && it.token.matches(Regex("[0-9a-f]{32}")) &&
                it.policy.valid() && (manifest.version >= 2 || it.policy == ShareAccessPolicy())
        })
    }
}

/** Replay in Telegram message-id order. A revoked token can never be revived by a stale device. */
fun mergeShareRecovery(
    previous: ShareRecoveryManifest,
    next: ShareRecoveryManifest
): ShareRecoveryManifest {
    require(previous.chatId == next.chatId)
    val records = previous.links.associateBy { it.token }.toMutableMap()
    for (record in next.links) {
        if (records[record.token]?.revoked != true) records[record.token] = record
    }
    return previous.copy(version = maxOf(previous.version, next.version), settings = next.settings ?: previous.settings, links = records.values.toList())
}
