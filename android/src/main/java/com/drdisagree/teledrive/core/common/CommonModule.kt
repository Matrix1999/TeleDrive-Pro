package com.drdisagree.teledrive.core.common

import org.koin.core.module.dsl.singleOf
import org.koin.androidx.workmanager.dsl.workerOf
import com.drdisagree.teledrive.core.remote.RemoteInboxWorker
import com.drdisagree.teledrive.core.remote.WorkspaceTransferWorker
import com.drdisagree.teledrive.core.remote.RemoteInboxPollWorker
import com.drdisagree.teledrive.core.remote.SftpReceivePollWorker
import org.koin.dsl.module

val commonModule = module {
    singleOf(::AppNotifications)
    workerOf(::RemoteInboxWorker)
    workerOf(::WorkspaceTransferWorker)
    workerOf(::RemoteInboxPollWorker)
    workerOf(::SftpReceivePollWorker)
}
