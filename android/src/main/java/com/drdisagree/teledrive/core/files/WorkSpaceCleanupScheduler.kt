package com.drdisagree.teledrive.core.files

import com.drdisagree.teledrive.core.accounts.forProfile
import com.drdisagree.teledrive.core.accounts.profileWorkName
import com.drdisagree.teledrive.core.accounts.ProfileRuntime
import android.content.Context
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager

class WorkSpaceCleanupScheduler(
    private val context: Context
) : SpaceCleanupScheduler {

    override fun freeUpSpace() {
        if (ProfileRuntime.switching) return
        WorkManager.getInstance(context).enqueueUniqueWork(
            profileWorkName(FreeUpSpaceWorker.UNIQUE_NAME),
            ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<FreeUpSpaceWorker>().forProfile()
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .build()
        )
    }
}
