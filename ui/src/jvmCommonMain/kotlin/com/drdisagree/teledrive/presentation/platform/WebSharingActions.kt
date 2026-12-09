package com.drdisagree.teledrive.presentation.platform

import androidx.compose.runtime.staticCompositionLocalOf

data class WebSharingActions(
    val openFile: (String) -> Unit,
    val openSettings: () -> Unit,
    val copyFileLink: (String) -> Unit = openFile,
    val openManager: () -> Unit = openSettings,
    val openHealth: () -> Unit = openSettings,
    val openRestore: () -> Unit = openSettings,
    val openTools: () -> Unit = openSettings,
    val openVault: () -> Unit = openSettings,
    val openRemoteInbox: (() -> Unit)? = null,
    val openRemoteWorkspace: (() -> Unit)? = null
)

val LocalWebSharingActions = staticCompositionLocalOf<WebSharingActions?> { null }
