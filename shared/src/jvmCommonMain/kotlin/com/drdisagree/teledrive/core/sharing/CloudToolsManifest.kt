package com.drdisagree.teledrive.core.sharing

import com.drdisagree.teledrive.domain.model.*
import kotlinx.serialization.Serializable

/** Portable preferences only. Never restore permissions, local paths, active sessions or secrets. */
@Serializable
data class PortableSettings(
    val theme: String, val emblem: String, val language: String,
    val dynamicColor: Boolean, val grid: Int, val galleryGrid: Int,
    val view: String, val galleryView: String, val density: String,
    val cloudOnly: Boolean, val stream: Boolean, val backgroundPlayback: Boolean,
    val concurrency: Int, val adaptive: Boolean, val retries: Int,
    val backupNotifications: Boolean, val failureNotifications: Boolean,
    val thermalProtection: Boolean = true, val retainFileVersions: Boolean = false
) {
    fun applyTo(p: UserPreferences): UserPreferences = p.copy(
        theme = enumOr(theme, p.theme), homeEmblem = enumOr(emblem, p.homeEmblem),
        language = enumOr(language, p.language), dynamicColor = dynamicColor,
        gridSize = grid.coerceIn(2, 6), galleryGridSize = galleryGrid.coerceIn(2, 6),
        viewMode = enumOr(view, p.viewMode), galleryViewMode = enumOr(galleryView, p.galleryViewMode),
        layoutDensity = enumOr(density, p.layoutDensity), cloudOnlyBrowsing = cloudOnly,
        streamBeforeDownload = stream, backgroundPlayback = backgroundPlayback,
        transferConcurrency = concurrency.coerceIn(1, 6), adaptiveTransfers = adaptive,
        transferRetryCount = retries.coerceIn(0, 10),
        backupNotifications = backupNotifications, failureNotifications = failureNotifications,
        thermalProtection = thermalProtection, retainFileVersions = retainFileVersions
    )
    companion object {
        fun from(p: UserPreferences) = PortableSettings(p.theme.name, p.homeEmblem.name, p.language.name,
            p.dynamicColor, p.gridSize, p.galleryGridSize, p.viewMode.name, p.galleryViewMode.name,
            p.layoutDensity.name, p.cloudOnlyBrowsing, p.streamBeforeDownload, p.backgroundPlayback,
            p.transferConcurrency, p.adaptiveTransfers, p.transferRetryCount,
            p.backupNotifications, p.failureNotifications, p.thermalProtection, p.retainFileVersions)
    }
}
private inline fun <reified T : Enum<T>> enumOr(name: String, fallback: T): T =
    enumValues<T>().firstOrNull { it.name == name } ?: fallback

@Serializable
data class CloudToolsManifest(
    val chatId: Long,
    val version: Int = 1,
    val preferences: PortableSettings? = null,
    val tags: Map<String, List<String>> = emptyMap(),
    val playlists: Map<String, List<String>> = emptyMap()
) {
    fun validate(chat: Long): CloudToolsManifest {
        require(chat != 0L && chatId == chat && version == 1)
        require(tags.size <= 100_000 && playlists.size <= 1_000)
        require((tags.keys + tags.values.flatten() + playlists.keys + playlists.values.flatten()).all {
            it.isNotBlank() && it.length <= 512
        })
        return this
    }
    companion object {
        const val FILE_NAME = "teledrive.tools.bin"
        const val MARKER = "#teledrive-tools-v1"
    }
}
