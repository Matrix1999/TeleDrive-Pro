package com.drdisagree.teledrive.core.accounts

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import com.drdisagree.teledrive.domain.model.HomeEmblem

object LauncherEmblems {
    fun apply(context: Context, emblem: HomeEmblem): Boolean = runCatching {
        val pm = context.packageManager
        fun component(choice: HomeEmblem) = ComponentName(context.packageName,
            "com.drdisagree.teledrive.presentation.Launcher" + choice.name.lowercase().replaceFirstChar { it.uppercase() })
        val target = component(emblem)
        if (Build.VERSION.SDK_INT >= 33) {
            pm.setComponentEnabledSettings(HomeEmblem.entries.map { choice ->
                PackageManager.ComponentEnabledSetting(component(choice),
                    if (choice == emblem) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.DONT_KILL_APP)
            })
        } else {
            pm.setComponentEnabledSetting(target, PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP)
            HomeEmblem.entries.filter { it != emblem }.forEach {
                pm.setComponentEnabledSetting(component(it),PackageManager.COMPONENT_ENABLED_STATE_DISABLED,PackageManager.DONT_KILL_APP)
            }
        }
    }.isSuccess
}
