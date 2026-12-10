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
import com.drdisagree.teledrive.core.accounts.ProfileRuntime
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.combine
import com.drdisagree.teledrive.core.common.AppNotifications
import com.drdisagree.teledrive.core.crypto.CredentialCipher
import com.drdisagree.teledrive.core.remote.SftpReceiveSchedule
import com.drdisagree.teledrive.core.remote.SftpReceiveStore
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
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
            try { pauseSavedConfiguration(this) } finally { stopSelf() }
            return START_NOT_STICKY
        }

        notifications.createChannels()
        val stop = PendingIntent.getService(this, 0, Intent(this, javaClass).setAction(STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notificationBuilder = NotificationCompat.Builder(this, AppNotifications.CHANNEL_STREAMING)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("TeleDrive sharing server")
            .setContentText("Connecting…")
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .addAction(0, "Stop server", stop)
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notificationBuilder.build(),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        if (server != null) return START_NOT_STICKY

        val store = ShareStore(this)
        val chatId = store.activeChat
        if (chatId == 0L || ProfileRuntime.switching || telegram.authState.value != TelegramAuthState.Ready ||
            intent == null || intent.getLongExtra(EXTRA_CHAT, 0L) != chatId ||
            intent.getStringExtra(EXTRA_DOMAIN) != store.domain ||
            intent.getBooleanExtra(EXTRA_CLOUDFLARE, false) != store.cloudflare ||
            (store.cloudflare && !store.automaticSharing(chatId, store.domain)) ||
            store.pendingRevocations(chatId).isNotEmpty()) {
            state.value = NOT_READY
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
            state.value = BIND_FAILED
            stopSelf()
            return START_NOT_STICKY
        }
        val challenge = java.util.UUID.randomUUID().toString()
        val http = ShareHttpServer(store, files, sources, listener, challenge)
        healthChallenge = challenge
        activeDrive = chatId
        activeOrigin.value = if (store.cloudflare) store.domain else null
        server = http
        if (token != null) TunnelConsole.status("Connecting")
        state.value = RUNNING
        scope.launch(Dispatchers.IO) {
            try { http.accept() } finally {
                kotlinx.coroutines.withContext(Dispatchers.Main) {
                    if (server === http) stopSelf()
                }
            }
        }
        if (token != null) {
            val connector = NativeTunnel(applicationContext)
            tunnel = connector
            scope.launch(Dispatchers.IO) { connector.run(token) }
            scope.launch {
                TunnelConsole.status.collect { tunnelStatus ->
                    if (server === http) {
                        runCatching {
                            getSystemService(android.app.NotificationManager::class.java).notify(
                                NOTIFICATION_ID, notificationBuilder.setContentText(tunnelStatus).build()
                            )
                        }
                    }
                }
            }
        }
        // Only while the existing, explicitly started sharing service runs.
        // Use the current local receive grant without widening its scope.
        // Unique work and the scanner's file lock serialize receive checks.
        scope.launch {
            while (isActive && server === http && !ProfileRuntime.switching) {
                val enabled = withContext(Dispatchers.IO) {
                    !ProfileRuntime.switching &&
                        SftpReceiveStore(applicationContext, cipher).grant() != null
                }
                if (enabled && server === http && !ProfileRuntime.switching) {
                    runCatching { SftpReceiveSchedule.checkNow(applicationContext) }
                }
                delay(RECEIVE_CHECK_INTERVAL_MS)
            }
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
        activeOrigin.value = null
        activeDrive = 0L
        server?.let { runCatching { it.close() } }
        server = null
        tunnel?.close()
        tunnel = null
        scope.cancel()
        if (state.value in setOf(RUNNING, STARTING, STOPPING)) state.value = STOPPED
        super.onDestroy()
    }

    companion object {
        const val RUNNING = "Running"
        const val STOPPED = "Stopped"
        const val STARTING = "Starting sharing server"
        const val STOPPING = "Stopping sharing server"
        const val NOT_READY = "Sharing is not ready. Verify the active drive and pending revocations."
        const val LAUNCH_FAILED = "Could not start sharing server."
        val BIND_FAILED = "Could not start the server on port ${ShareStore.PORT}."

        internal fun canRetryStartup(status: String): Boolean =
            status == STOPPED || status == NOT_READY || status == LAUNCH_FAILED || status == BIND_FAILED
        private const val STOP = "com.drdisagree.teledrive.STOP_SHARING"
        private const val NOTIFICATION_ID = 1078
        private const val RECEIVE_CHECK_INTERVAL_MS = 20_000L
        private const val EXTRA_CHAT = "sharing_chat"
        private const val EXTRA_DOMAIN = "sharing_domain"
        private const val EXTRA_CLOUDFLARE = "sharing_cloudflare"
        private val activeOrigin = MutableStateFlow<String?>(null)
        @Volatile private var activeDrive = 0L
        private val state = MutableStateFlow(STOPPED)
        val status = state.asStateFlow()
        @Volatile var healthChallenge: String? = null
            private set

        /** All launches are explicit and drive-scoped. Automatic starts occur only while
         * the app is visible and the encrypted sharing registry has been recovered. */
        fun start(context: Context, chatId: Long, enableAutomatic: Boolean = true) {
            val store = ShareStore(context)
            check(!ProfileRuntime.switching && chatId != 0L && store.activeChat == chatId)
            check(store.pendingRevocations(chatId).isEmpty()) { "Retry pending revocations first." }
            if (store.cloudflare && !enableAutomatic) check(store.automaticSharing(chatId, store.domain))
            if (store.cloudflare && enableAutomatic) store.setAutomaticSharing(chatId, store.domain, true)
            if (state.value == RUNNING) {
                check(activeDrive == chatId && activeOrigin.value == if (store.cloudflare) store.domain else null)
                return
            }
            if (state.value == STARTING) return
            check(state.value != STOPPING)
            state.value = STARTING
            try {
                ContextCompat.startForegroundService(context, Intent(context, ShareServerService::class.java)
                    .putExtra(EXTRA_CHAT, chatId).putExtra(EXTRA_DOMAIN, store.domain)
                    .putExtra(EXTRA_CLOUDFLARE, store.cloudflare))
            } catch (e: Exception) {
                state.value = LAUNCH_FAILED
                throw e
            }
        }

        fun pauseSavedConfiguration(context: Context) {
            val store = ShareStore(context)
            if (store.activeChat != 0L && store.cloudflare && ShareStore.normalizeDomain(store.domain) == store.domain)
                store.setAutomaticSharing(store.activeChat, store.domain, false)
        }

        fun stop(context: Context, rememberPause: Boolean = true) {
            try {
                if (rememberPause) pauseSavedConfiguration(context)
            } finally {
                if (state.value == RUNNING || state.value == STARTING) state.value = STOPPING
                if (!context.stopService(Intent(context, ShareServerService::class.java)) && state.value == STOPPING)
                    state.value = STOPPED
            }
        }

        fun stopForRevocation(context: Context, chatId: Long, tokens: Set<String>) {
            val store = ShareStore(context)
            try {
                if (tokens.isNotEmpty()) store.blockRevocations(chatId, tokens)
            } finally {
                if (store.activeChat == chatId) stop(context)
            }
        }

        /** Explicit copy is also a request to resume a previously paused connector. */
        fun ensureCloudflare(context: Context, chatId: Long, domain: String, credentials: TunnelCredentials) {
            val store = ShareStore(context)
            check(store.activeChat == chatId && store.cloudflare && store.domain == domain)
            check(store.pendingRevocations(chatId).isEmpty()) { "Retry pending revocations first." }
            check(credentials.has(chatId, domain)) { "Configure the Cloudflare connector token first." }
            if (state.value == RUNNING) check(activeOrigin.value == domain)
            start(context, chatId)
        }

        fun isCloudflareConnecting(domain: String): Boolean =
            state.value == STARTING || (state.value == RUNNING && activeOrigin.value == domain &&
                TunnelConsole.status.value in setOf("Connecting", "Reconnecting"))

        suspend fun awaitCloudflare(domain: String): Boolean =
            withTimeoutOrNull(20_000) {
                combine(status, TunnelConsole.status, activeOrigin) { server, tunnel, origin ->
                    when {
                        server == RUNNING && tunnel == "Connected to Cloudflare" && origin == domain -> true
                        server != RUNNING && server != STARTING -> false
                        server == RUNNING && tunnel in setOf("Token required", "Connector not installed", "Invalid connector token") -> false
                        else -> null
                    }
                }.first { it != null } == true
            } ?: false
    }
}
