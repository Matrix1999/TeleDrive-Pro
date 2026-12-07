package com.drdisagree.teledrive.presentation.platform

import androidx.compose.runtime.staticCompositionLocalOf

fun interface FolderPicker {

    fun pick(onPicked: (PickResult) -> Unit)
}

val LocalFolderPicker = staticCompositionLocalOf<FolderPicker> {
    error("FolderPicker is not provided")
}


/** A separate contract so download destinations remain single-folder choices. */
fun interface MultiFolderPicker {
    fun pick(onPicked: (List<String>?) -> Unit)
}

val LocalMultiFolderPicker = staticCompositionLocalOf<MultiFolderPicker?> { null }
