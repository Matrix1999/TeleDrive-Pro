package com.drdisagree.teledrive

import android.app.Application
import android.app.Activity
import android.app.NotificationManager
import android.content.Intent
import android.os.Process
import androidx.work.WorkManager
import com.drdisagree.teledrive.core.accounts.AccountProfiles
import com.drdisagree.teledrive.core.accounts.ProfileRuntime
import com.drdisagree.teledrive.core.media.LocalStreamServer
import com.drdisagree.teledrive.core.media.StreamingService
import com.drdisagree.teledrive.core.sharing.ShareServerService
import com.drdisagree.teledrive.core.telegram.TdLibTelegramClient
import com.drdisagree.teledrive.core.transfer.MediaTriggerScheduler
import com.drdisagree.teledrive.presentation.accounts.AccountSwitchActivity
import kotlinx.coroutines.cancel
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.TimeUnit
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import com.drdisagree.teledrive.core.common.AppNotifications
import com.drdisagree.teledrive.core.common.SafeLog
import com.drdisagree.teledrive.core.logging.DebugLogController
import com.drdisagree.teledrive.core.proxy.ProxyFailover
import com.drdisagree.teledrive.core.publish.PublishScheduler
import com.drdisagree.teledrive.core.transfer.MaintenanceScheduler
import com.drdisagree.teledrive.core.transfer.MediaStoreWatcher
import com.drdisagree.teledrive.di.appModules
import com.drdisagree.teledrive.data.repository.FolderOwnershipRepair
import com.drdisagree.teledrive.domain.repository.FileRepository
import com.drdisagree.teledrive.domain.repository.SettingsRepository
import com.drdisagree.teledrive.domain.repository.TransferRepository
import com.drdisagree.teledrive.domain.repository.TrashRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject
import org.koin.android.ext.koin.androidContext
import org.koin.androidx.workmanager.koin.workManagerFactory
import org.koin.core.context.startKoin

class TeleDriveApplication : Application(), SingletonImageLoader.Factory {

    private val imageLoader: ImageLoader by inject()

    private val appNotifications: AppNotifications by inject()

    private val maintenanceScheduler: MaintenanceScheduler by inject()

    private val settingsRepository: SettingsRepository by inject()

    private val transferRepository: TransferRepository by inject()

    private val fileRepository: FileRepository by inject()

    private val folderOwnershipRepair: FolderOwnershipRepair by inject()

    private val trashRepository: TrashRepository by inject()

    private val mediaStoreWatcher: MediaStoreWatcher by inject()

    private val publishScheduler: PublishScheduler by inject()

    private val proxyFailover: ProxyFailover by inject()

    private val debugLogController: DebugLogController by inject()

    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val mediaTriggerScheduler: MediaTriggerScheduler by inject()
    private val telegramClient: TdLibTelegramClient by inject()
    private val streamServer: LocalStreamServer by inject()

    internal suspend fun switchAccount(activity: Activity, target: String) = withContext(NonCancellable) {
        val registry = AccountProfiles(this@TeleDriveApplication)
        require(registry.read().accounts.any { it.id == target })
        check(!ProfileRuntime.switching)
        ProfileRuntime.beginSwitch()
        applicationScope.cancel()
        mediaStoreWatcher.stop()
        mediaTriggerScheduler.cancel()
        ShareServerService.stop(this@TeleDriveApplication, rememberPause = false)
        stopService(Intent(this@TeleDriveApplication, StreamingService::class.java))
        stopService(Intent(this@TeleDriveApplication, com.drdisagree.teledrive.core.media.MusicPlaybackService::class.java))
        streamServer.stopAll()
        withTimeoutOrNull(5_000) { ShareServerService.status.first { it != ShareServerService.RUNNING && it != ShareServerService.STARTING && it != ShareServerService.STOPPING } }
        withContext(Dispatchers.IO) {
            // Cancelling WorkManager preserves Room queue records; startup requeues interrupted rows.
            runCatching { WorkManager.getInstance(this@TeleDriveApplication).cancelAllWork().result.get(8, TimeUnit.SECONDS) }
            runCatching { telegramClient.closeForAccountSwitch() }
            registry.select(target)
        }
        getSystemService(NotificationManager::class.java).cancelAll()
        activity.startActivity(Intent(activity, AccountSwitchActivity::class.java).apply {
            putExtra(AccountSwitchActivity.EXTRA_PROFILE, target)
            putExtra(AccountSwitchActivity.EXTRA_PID, Process.myPid())
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        })
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader = imageLoader

    override fun onCreate() {
        super.onCreate()
        if (ProfileRuntime.isHelperProcess(this)) return
        ProfileRuntime.initialize(this)
        SafeLog.verbose = BuildConfig.DEBUG
        startKoin {
            androidContext(this@TeleDriveApplication)
            workManagerFactory()
            modules(appModules)
        }
        appNotifications.createChannels()
        mediaStoreWatcher.start()
        proxyFailover.start(applicationScope)
        debugLogController.start(applicationScope, alwaysVerbose = BuildConfig.DEBUG)
        applicationScope.launch {
            transferRepository.recoverOrphanedTransfers()
            fileRepository.sweepImportOrphans()
            folderOwnershipRepair.runOnce()
            folderOwnershipRepair.refileStrayFiles()
            publishScheduler.kick()
            trashRepository.repairTrashTree()
            settingsRepository.preferences.map { prefs ->
                listOf(prefs.autoBackupEnabled, prefs.backupIntervalHours, prefs.backupWifiOnly,
                    prefs.backupChargingOnly, prefs.instantBackupEnabled, prefs.updateCheckEnabled)
            }.distinctUntilChanged().collect {
            val prefs = settingsRepository.preferences.first()
            maintenanceScheduler.scheduleAll(
                backupEnabled = prefs.autoBackupEnabled && prefs.backupIntervalHours > 0,
                backupIntervalHours = prefs.backupIntervalHours,
                wifiOnly = prefs.backupWifiOnly,
                chargingOnly = prefs.backupChargingOnly,
                instantBackup = prefs.instantBackupEnabled,
                updateChecks = prefs.updateCheckEnabled
            )
            }
        }
    }
}
