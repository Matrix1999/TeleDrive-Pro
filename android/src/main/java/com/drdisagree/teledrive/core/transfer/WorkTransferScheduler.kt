package com.drdisagree.teledrive.core.transfer

import com.drdisagree.teledrive.core.accounts.forProfile
import com.drdisagree.teledrive.core.accounts.profileWorkName
import com.drdisagree.teledrive.core.accounts.ProfileRuntime
import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkInfo
import androidx.work.WorkManager

class WorkTransferScheduler(
    private val context: Context
) : TransferScheduler {

    /**
     * A request keeps its constraints for life, so anything not running is replaced, or Wi-Fi only
     * work would keep waiting after mobile data is allowed.
     */
    override fun kick(allowMetered: Boolean) {
        if (ProfileRuntime.switching) return
        val workManager = WorkManager.getInstance(context)
        val pending = workManager.getWorkInfosForUniqueWork(profileWorkName(TransferQueueWorker.UNIQUE_NAME))
        pending.addListener(
            {
                val states = runCatching { pending.get() }
                    .getOrNull()
                    .orEmpty()
                    .map { it.state }
                enqueue(
                    allowMetered = allowMetered,
                    policy = when {
                        WorkInfo.State.BLOCKED in states -> ExistingWorkPolicy.KEEP
                        WorkInfo.State.RUNNING in states -> ExistingWorkPolicy.APPEND_OR_REPLACE
                        else -> ExistingWorkPolicy.REPLACE
                    },
                    expedited = true
                )
            },
            Runnable::run
        )
    }

    override fun rekick(allowMetered: Boolean) {
        if (ProfileRuntime.switching) return
        enqueue(allowMetered, ExistingWorkPolicy.REPLACE, expedited = false)
    }

    private fun enqueue(
        allowMetered: Boolean,
        policy: ExistingWorkPolicy,
        expedited: Boolean
    ) {
        val request = OneTimeWorkRequestBuilder<TransferQueueWorker>().forProfile()
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(
                        // Keep active TDLib uploads alive across brief disconnections.
                        // The queue checks connectivity before starting work, and the executor
                        // enforces metered/backup policy while an active transfer is waiting.
                        if (allowMetered) NetworkType.NOT_REQUIRED else NetworkType.UNMETERED
                    )
                    .build()
            )
            .apply {
                if (expedited) setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            }
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            profileWorkName(TransferQueueWorker.UNIQUE_NAME),
            policy,
            request
        )
    }
}
