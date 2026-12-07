package com.drdisagree.teledrive.core.transfer

import com.drdisagree.teledrive.core.accounts.forProfile
import com.drdisagree.teledrive.core.accounts.profileWorkName
import com.drdisagree.teledrive.core.accounts.ProfileRuntime
import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager

class WorkBackupResumeScheduler(
    private val context: Context
) : BackupResumeScheduler {

    override fun resumeWhen(chargingOnly: Boolean, wifiOnly: Boolean) {
        if (ProfileRuntime.switching) return
        val request = OneTimeWorkRequestBuilder<BackupResumeWorker>().forProfile()
            .setConstraints(
                Constraints.Builder()
                    .setRequiresCharging(chargingOnly)
                    .setRequiredNetworkType(
                        if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED
                    )
                    .build()
            )
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            profileWorkName(BackupResumeWorker.UNIQUE_NAME),
            ExistingWorkPolicy.REPLACE,
            request
        )
    }
}
