package com.drdisagree.teledrive.presentation.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf

val LocalContactsBackup = staticCompositionLocalOf<(@Composable () -> Unit)?> { null }
