package com.drdisagree.teledrive.presentation.platform

import androidx.compose.runtime.staticCompositionLocalOf

data class AccountActions(
    val count: Int,
    val activeName: String,
    val add: () -> Unit,
    val switch: () -> Unit
)

val LocalAccountActions = staticCompositionLocalOf<AccountActions?> { null }
