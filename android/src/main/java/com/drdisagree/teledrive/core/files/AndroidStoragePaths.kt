package com.drdisagree.teledrive.core.files

import com.drdisagree.teledrive.core.accounts.ProfileRuntime
import android.content.Context
import android.os.Environment
import java.io.File

class AndroidStoragePaths(
    private val context: Context
) : AppStoragePaths {

    override val filesDir: File
        get() = ProfileRuntime.files(context)

    override val cacheDir: File
        get() = ProfileRuntime.cache(context)

    override val externalCacheDir: File?
        get() = ProfileRuntime.externalCache(context)

    override val externalStorageRoot: File?
        get() = Environment.getExternalStorageDirectory()
}
