package com.drdisagree.teledrive.core.sharing

import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.drdisagree.teledrive.R
import com.drdisagree.teledrive.core.common.AppNotifications
import com.drdisagree.teledrive.core.crypto.CredentialCipher
import com.drdisagree.teledrive.core.media.MediaSourceFactory
import com.drdisagree.teledrive.core.telegram.TelegramAuthState
import com.drdisagree.teledrive.core.telegram.TelegramClient
import com.drdisagree.teledrive.domain.repository.FileRepository
import com.drdisagree.teledrive.domain.repository.SettingsRepository
import java.io.File
import java.net.InetSocketAddress
import java.net.ServerSocket
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject

internal class ShareServerService : Service() {
    private val files: FileRepository by inject()
    private val sources: MediaSourceFactory by inject()
    private val telegram: TelegramClient by inject()
    private val settings: SettingsRepository by inject()
    private val notifications: AppNotifications by inject()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var server: ShareHttpServer? = null
    private val cipher: CredentialCipher by inject()
    private var tunnel: NativeTunnel? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) {
            stopSelf()
            return START_NOT_STICKY
        }

        notifications.createChannels()
        val stop = PendingIntent.getService(this, 0, Intent(this, javaClass).setAction(STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notification = NotificationCompat.Builder(this, AppNotifications.CHANNEL_STREAMING)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("TeleDrive sharing server")
            .setOngoing(true)
            .addAction(0, "Stop server", stop)
            .build()
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification,
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        if (server != null) return START_NOT_STICKY

        val store = ShareStore(this)
        val chatId = store.activeChat
        if (chatId == 0L || telegram.authState.value != TelegramAuthState.Ready) {
            state.value = "Select a drive and sign in before starting sharing."
            stopSelf()
            return START_NOT_STICKY
        }
        val token = if (store.cloudflare) {
            if (!File(applicationInfo.nativeLibraryDir, "libcloudflared.so").canExecute()) {
                state.value = "This APK is missing the native Cloudflare connector."
                TunnelConsole.status("Connector not installed")
                stopSelf()
                return START_NOT_STICKY
            }
            runCatching { TunnelCredentials(this, cipher).read(chatId, store.domain) }.getOrNull()
                ?: run {
                    state.value = "Enter your Cloudflare connector token first."
                    TunnelConsole.status("Token required")
                    stopSelf()
                    return START_NOT_STICKY
                }
        } else null
        val listener = ServerSocket()
        try {
            listener.reuseAddress = true
            val address = if (store.cloudflare) InetSocketAddress("127.0.0.1", ShareStore.PORT)
                else InetSocketAddress(ShareStore.PORT)
            listener.bind(address)
        } catch (_: Exception) {
            listener.close()
            state.value = "Could not start the server on port ${ShareStore.PORT}."
            stopSelf()
            return START_NOT_STICKY
        }
        val challenge = java.util.UUID.randomUUID().toString()
        val http = ShareHttpServer(store, files, sources, listener, challenge)
        healthChallenge = challenge
        server = http
        if (token != null) TunnelConsole.status("Connecting")
        state.value = RUNNING
        scope.launch(Dispatchers.IO) {
            http.accept()
        }
        if (token != null) {
            val connector = NativeTunnel(applicationContext)
            tunnel = connector
            scope.launch(Dispatchers.IO) { connector.run(token) }
        }
        scope.launch {
            telegram.authState.collect { auth ->
                if (auth != TelegramAuthState.Ready) stopSelf()
            }
        }
        scope.launch {
            settings.preferences.collect { prefs ->
                if (prefs.storageChatId != chatId) stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        healthChallenge = null
        tunnel?.close()
        tunnel = null
        runCatching { server?.close() }
        scope.cancel()
        if (state.value in setOf(RUNNING, STARTING, STOPPING)) state.value = STOPPED
        super.onDestroy()
    }

    companion object {
        const val RUNNING = "Running"
        const val STOPPED = "Stopped"
        const val STARTING = "Starting sharing server"
        const val STOPPING = "Stopping sharing server"
        private const val STOP = "com.drdisagree.teledrive.STOP_SHARING"
        private const val NOTIFICATION_ID = 1078
        private val state = MutableStateFlow(STOPPED)
        val status = state.asStateFlow()
        @Volatile var healthChallenge: String? = null
            private set

        fun start(context: Context) {
            if (state.value == RUNNING || state.value == STARTING) return
            state.value = STARTING
            try {
                ContextCompat.startForegroundService(context, Intent(context, ShareServerService::class.java))
            } catch (e: Exception) {
                state.value = "Could not start sharing server."
                throw e
            }
        }

        fun stop(context: Context) {
            if (state.value == RUNNING || state.value == STARTING) state.value = STOPPING
            if (!context.stopService(Intent(context, ShareServerService::class.java)) && state.value == STOPPING)
                state.value = STOPPED
        }
    }
}
