package com.drdisagree.teledrive.core.sharing

import com.drdisagree.teledrive.core.crypto.PassphraseKdf
import java.security.MessageDigest
import java.util.Base64
import kotlinx.serialization.Serializable

@Serializable
enum class ShareAccessMode { UNLIMITED, VIEW_ONCE, SINGLE_DOWNLOAD }

@Serializable
data class ShareAccessPolicy(
    val salt: String = "",
    val verifier: String = "",
    val maxDownloads: Int = 0,
    val accessMode: ShareAccessMode = ShareAccessMode.UNLIMITED,
    val allowDownload: Boolean = true
) {
    val passwordProtected: Boolean get() = salt.isNotEmpty() || verifier.isNotEmpty()

    val requiresSession: Boolean get() = accessMode == ShareAccessMode.VIEW_ONCE
    val restricted: Boolean get() = requiresSession || accessMode == ShareAccessMode.SINGLE_DOWNLOAD
    val journalVersion: Int get() = if (accessMode != ShareAccessMode.UNLIMITED || !allowDownload) 3
        else if (this != ShareAccessPolicy()) 2 else 1

    fun valid(): Boolean = maxDownloads in 0..100_000 &&
        (when (accessMode) {
            ShareAccessMode.UNLIMITED -> maxDownloads == 0 || allowDownload
            ShareAccessMode.VIEW_ONCE -> maxDownloads == 1 && !allowDownload
            ShareAccessMode.SINGLE_DOWNLOAD -> maxDownloads == 1 && allowDownload
        }) &&
        if (!passwordProtected) true else runCatching {
            Base64.getDecoder().decode(salt).size == 16 &&
                Base64.getDecoder().decode(verifier).size == 32
        }.getOrDefault(false)

    fun verify(password: CharArray): Boolean {
        if (!passwordProtected) return true
        if (!valid() || password.size > 256) return false
        val derived = PassphraseKdf().deriveKey(password, Base64.getDecoder().decode(salt))
        return try { MessageDigest.isEqual(derived, Base64.getDecoder().decode(verifier)) }
        finally { derived.fill(0) }
    }

    companion object {
        fun create(password: CharArray, maxDownloads: Int): ShareAccessPolicy {
            require(maxDownloads in 0..100_000)
            if (password.isEmpty()) return ShareAccessPolicy(maxDownloads = maxDownloads)
            require(password.size in 8..256)
            val kdf = PassphraseKdf()
            val salt = kdf.newSalt()
            val derived = kdf.deriveKey(password, salt)
            return try {
                ShareAccessPolicy(Base64.getEncoder().encodeToString(salt),
                    Base64.getEncoder().encodeToString(derived), maxDownloads)
            } finally { derived.fill(0) }
        }
    }
}
