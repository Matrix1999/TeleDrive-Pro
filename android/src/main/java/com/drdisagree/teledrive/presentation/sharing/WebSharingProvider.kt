package com.drdisagree.teledrive.presentation.sharing

import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.FilledTonalButton
import com.drdisagree.teledrive.presentation.theme.GlacierLogo
import android.content.ClipData
import android.content.ClipboardManager
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.delay
import kotlinx.coroutines.awaitCancellation
import com.drdisagree.teledrive.core.common.AppNotifications
import kotlinx.coroutines.flow.first
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.font.FontFamily
import com.drdisagree.teledrive.core.crypto.CredentialCipher
import com.drdisagree.teledrive.core.sharing.TunnelCredentials
import com.drdisagree.teledrive.core.sharing.TunnelConsole
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import android.widget.Toast
import com.drdisagree.teledrive.core.accounts.ProfileRuntime
import com.drdisagree.teledrive.core.crypto.StreamCrypto
import com.drdisagree.teledrive.core.crypto.WrappedKeyRepository
import com.drdisagree.teledrive.core.telegram.TelegramAuthState
import com.drdisagree.teledrive.core.telegram.TelegramClient
import com.drdisagree.teledrive.core.sharing.ShareAccessPolicy
import com.drdisagree.teledrive.core.sharing.ShareAccessMode
import com.drdisagree.teledrive.core.sharing.ShareHttpServer
import com.drdisagree.teledrive.core.sharing.ShareRecovery
import com.drdisagree.teledrive.core.sharing.ShareRecoveryNeedsPassphrase
import com.drdisagree.teledrive.core.common.AppResult
import com.drdisagree.teledrive.domain.repository.KeyBackupRepository
import com.drdisagree.teledrive.domain.model.UserPreferences
import com.drdisagree.teledrive.domain.repository.SettingsRepository
import com.drdisagree.teledrive.core.sharing.ShareLink
import com.drdisagree.teledrive.core.sharing.ShareServerService
import com.drdisagree.teledrive.core.sharing.ShareStore
import com.drdisagree.teledrive.domain.model.DriveFile
import com.drdisagree.teledrive.domain.repository.FileRepository
import com.drdisagree.teledrive.presentation.platform.LocalWebSharingActions
import com.drdisagree.teledrive.presentation.platform.WebSharingActions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject

@Composable
internal fun ProvideWebSharing(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val store = remember(context) { ShareStore(context.applicationContext) }
    val files = koinInject<FileRepository>()
    val telegram = koinInject<TelegramClient>()
    val settings = koinInject<SettingsRepository>()
    val keys = koinInject<WrappedKeyRepository>()
    val crypto = koinInject<StreamCrypto>()
    val cipher = koinInject<CredentialCipher>()
    val credentials = remember(context, cipher) { TunnelCredentials(context.applicationContext, cipher) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val notifications = koinInject<AppNotifications>()
    val recovery = remember(store, telegram, settings, keys, crypto) {
        ShareRecovery(context.applicationContext, store, telegram, settings, keys, crypto)
    }
    val prefs by settings.preferences.collectAsStateWithLifecycle(initialValue = UserPreferences())
    val auth by telegram.authState.collectAsStateWithLifecycle()
    val chat = prefs.storageChatId
    var recoveredChat by remember { mutableStateOf<Long?>(null) }
    var recoveryMessage by remember { mutableStateOf("Restoring sharing settings…") }
    var retry by remember { mutableStateOf(0) }
    var recoveryStage by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(chat, auth, prefs.keyBackupCreated, retry) {
        recoveredChat = null
        if (auth != TelegramAuthState.Ready || chat == null) {
            recoveryStage = null
            recoveryMessage = "Sign in and select a Telegram drive first."
            return@LaunchedEffect
        }
        var backoff = 2_000L
        while (!ProfileRuntime.switching) {
            recoveryStage = "Checking sharing recovery"
            recoveryMessage = "Restoring encrypted sharing settings…"
            try {
                withContext(Dispatchers.IO) {
                    recovery.restore(chat) { stage -> withContext(Dispatchers.Main) { recoveryStage = stage } }
                }
                recoveredChat = chat
                recoveryMessage = "Sharing recovery is up to date."
                break
            } catch (e: CancellationException) {
                throw e
            } catch (e: ShareRecoveryNeedsPassphrase) {
                recoveryMessage = "Sharing requires a recovery passphrase. Set or restore it below; file encryption can remain off."
                break
            } catch (_: Exception) {
                recoveryMessage = "Could not read your sharing backup from Telegram. Existing links have not been replaced."
                recoveryMessage += " Retrying automatically when the app is open."
            } finally {
                recoveryStage = null
            }
            delay(backoff)
            lifecycle.currentStateFlow.first { it.isAtLeast(Lifecycle.State.RESUMED) }
            backoff = (backoff * 2).coerceAtMost(30_000L)
        }
    }
    val readyChat = recoveredChat?.takeIf { it == chat && auth == TelegramAuthState.Ready }
    val serverStatus by ShareServerService.status.collectAsStateWithLifecycle()
    // A separate progress notification makes recovery visible, but never claims
    // that a public origin is available before the authoritative journal is verified.
    LaunchedEffect(chat, auth, readyChat, serverStatus, recoveryMessage, lifecycle) {
        val drive = chat ?: return@LaunchedEffect
        val domain = store.domain
        if (readyChat != null || serverStatus == ShareServerService.RUNNING ||
            (auth != TelegramAuthState.Ready && auth != TelegramAuthState.Initializing &&
                auth != TelegramAuthState.Uninitialized) ||
            store.activeChat != drive || !store.cloudflare ||
            ShareStore.normalizeDomain(domain) != domain ||
            !store.automaticSharing(drive, domain) ||
            store.pendingRevocations(drive).isNotEmpty() || !credentials.has(drive, domain) ||
            recoveryMessage.startsWith("Sharing requires a recovery passphrase")) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            notifications.showSharingRecovery()
            try { awaitCancellation() } finally { notifications.clearSharingRecovery() }
        }
    }
    // Do not launch a foreground service from an invisible activity or from a stale
    // account. Manual Stop persists across activity recreation; a copy request resumes it.
    LaunchedEffect(readyChat, lifecycle, credentials) {
        val drive = readyChat ?: return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var retryDelay = 1_000L
            while (!ProfileRuntime.switching) {
                val domain = store.domain
                fun eligible(): Boolean =
                    !ProfileRuntime.switching && telegram.authState.value == TelegramAuthState.Ready &&
                        store.activeChat == drive && store.cloudflare && store.domain == domain &&
                        ShareStore.normalizeDomain(domain) == domain &&
                        store.automaticSharing(drive, domain) &&
                        store.pendingRevocations(drive).isEmpty() && credentials.has(drive, domain)

                if (!eligible()) {
                    retryDelay = 1_000L
                    delay(2_000)
                    continue
                }
                val status = ShareServerService.status.value
                if (status == ShareServerService.RUNNING) {
                    retryDelay = 1_000L
                    delay(2_000)
                } else if (ShareServerService.canRetryStartup(status)) {
                    // First attempt is immediate after recovery/on resume. Only retry
                    // failed attempts with backoff; manual stop and stale profiles are
                    // rechecked immediately before every launch.
                    if (eligible()) {
                        try {
                            ShareServerService.start(context, drive, enableAutomatic = false)
                        } catch (e: CancellationException) { throw e }
                        catch (_: Exception) { /* A transient launch failure is retried. */ }
                    }
                    delay(retryDelay)
                    retryDelay = (retryDelay * 2).coerceAtMost(30_000L)
                } else {
                    // Starting/stopping or a configuration failure. Never spin on an
                    // invalid token, missing connector, or explicitly paused server.
                    delay(2_000)
                }
            }
        }
    }
    var editingServer by remember { mutableStateOf(false) }
    var managingLinks by remember { mutableStateOf(false) }
    var checkingHealth by remember { mutableStateOf(false) }
    var restoringFiles by remember { mutableStateOf(false) }
    var cloudTools by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        val enabled = withContext(Dispatchers.IO) {
            com.drdisagree.teledrive.core.remote.RemoteInboxStore(context.applicationContext, cipher).let {
                it.backgroundEnabled() && it.config() != null
            }
        }
        com.drdisagree.teledrive.core.remote.RemoteInboxSchedule.update(context.applicationContext, enabled)
        val sftpEnabled = withContext(Dispatchers.IO) {
            com.drdisagree.teledrive.core.remote.SftpReceiveStore(context.applicationContext, cipher).grant() != null
        }
        com.drdisagree.teledrive.core.remote.SftpReceiveSchedule.update(context.applicationContext, sftpEnabled)
        if (sftpEnabled) com.drdisagree.teledrive.core.remote.SftpReceiveSchedule.checkNow(context.applicationContext)
    }
    val receiveLifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(receiveLifecycle) {
        receiveLifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                val enabled = withContext(Dispatchers.IO) {
                    com.drdisagree.teledrive.core.remote.SftpReceiveStore(context.applicationContext, cipher).grant() != null
                }
                if (enabled) com.drdisagree.teledrive.core.remote.SftpReceiveSchedule.checkNow(context.applicationContext)
                delay(60_000L)
            }
        }
    }
    var remoteWorkspaceOpen by remember { mutableStateOf(false) }
    var remoteInboxOpen by remember { mutableStateOf(false) }
    var vaultOpen by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<String?>(null) }
    var copyMode by remember { mutableStateOf(false) }

    CompositionLocalProvider(LocalWebSharingActions provides WebSharingActions(
        openFile = { copyMode = false; selected = it },
        openSettings = { editingServer = true },
        copyFileLink = { copyMode = true; selected = it },
        openManager = { managingLinks = true },
        openHealth = { checkingHealth = true },
        openRestore = { restoringFiles = true },
        openTools = { cloudTools = true },
        openVault = { vaultOpen = true },
        openRemoteInbox = { remoteInboxOpen = true },
        openRemoteWorkspace = { remoteWorkspaceOpen = true }
    ), content = content)

    if (remoteWorkspaceOpen) com.drdisagree.teledrive.presentation.remote.RemoteWorkspaceDialog { remoteWorkspaceOpen = false }
    if (remoteInboxOpen) com.drdisagree.teledrive.presentation.remote.RemoteInboxDialog { remoteInboxOpen = false }
    if (vaultOpen) PrivateVaultScreen(chat, telegram, files, settings) { vaultOpen = false }
    if (cloudTools) CloudToolsScreen(chat, files, telegram, settings) { cloudTools = false }
    if (restoringFiles) RestoreCenterScreen(chat, files) { restoringFiles = false }
    if (checkingHealth) BackupHealthScreen(chat, telegram, files) { checkingHealth = false }
    if (managingLinks && selected == null && !editingServer) key(readyChat) {
        SharedLinksScreen(store, recovery, files, readyChat, recoveryMessage,
            onRetry = { retry++ }, onServer = { editingServer = true },
            onEdit = { copyMode = false; selected = it }, onClose = { managingLinks = false })
    }
    if (editingServer) key(readyChat) {
        ServerDialog(store, recovery, readyChat, recoveryMessage, recoveryStage, { retry++ }) { editingServer = false }
    }
    selected?.let { id ->
        val file by remember(id) { files.observeFile(id) }.collectAsStateWithLifecycle(initialValue = null)
        val target = file
        if (target != null) FileLinkDialog(
            target, store, recovery, readyChat, recoveryMessage, { retry++ },
            copyMode = copyMode,
            onOpenSettings = { selected = null; editingServer = true }
        ) { selected = null } else {
            AlertDialog(
                onDismissRequest = { selected = null },
                title = { Text("Share link") },
                text = { Text("Loading file…") },
                confirmButton = { TextButton(onClick = { selected = null }) { Text("Close") } }
            )
        }
    }
}

@Composable
private fun ServerDialog(
    store: ShareStore, recovery: ShareRecovery, chatId: Long?, recoveryMessage: String,
    recoveryStage: String?, onRetry: () -> Unit, onClose: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val status by ShareServerService.status.collectAsStateWithLifecycle()
    val running = status == ShareServerService.RUNNING
    val cipher = koinInject<CredentialCipher>()
    val keyBackup = koinInject<KeyBackupRepository>()
    val settingsRepository = koinInject<SettingsRepository>()
    var passphrase by remember { mutableStateOf("") }
    var confirmPassphrase by remember { mutableStateOf("") }
    var recoverySetup by remember { mutableStateOf(false) }
    var guideOpen by remember { mutableStateOf(false) }
    var restoreMode by remember { mutableStateOf(false) }
    val credentials = remember(context, cipher) { TunnelCredentials(context.applicationContext, cipher) }
    val tunnelStatus by TunnelConsole.status.collectAsStateWithLifecycle()
    val consoleLines by TunnelConsole.lines.collectAsStateWithLifecycle()
    var token by remember { mutableStateOf("") }
    var credentialRevision by remember { mutableStateOf(0) }
    var terminalOpen by remember { mutableStateOf(false) }
    var testingRoute by remember { mutableStateOf(false) }
    var routeResult by remember { mutableStateOf<String?>(null) }
    var command by remember { mutableStateOf("") }
    var cloudflare by remember { mutableStateOf(store.cloudflare) }
    var domain by remember { mutableStateOf(store.domain) }
    var error by remember { mutableStateOf<String?>(null) }
    var operation by remember { mutableStateOf<String?>(null) }
    val serviceTransition = status == ShareServerService.STARTING || status == ShareServerService.STOPPING
    val busy = operation != null || recoveryStage != null || serviceTransition
    val tunnelConnecting = running && cloudflare && tunnelStatus in setOf("Connecting", "Reconnecting")
    val progressStage = operation ?: recoveryStage ?: when {
        serviceTransition -> status
        testingRoute -> "Testing public HTTPS route"
        tunnelConnecting -> if (tunnelStatus == "Reconnecting") "Reconnecting to Cloudflare" else "Connecting to Cloudflare"
        else -> null
    }
    var localUrl by remember { mutableStateOf<String?>(null) }
    val hostname = ShareStore.normalizeDomain(domain)
    val tokenSaved = remember(chatId, hostname, credentialRevision) {
        chatId != null && hostname != null && credentials.has(chatId, hostname)
    }
    LaunchedEffect(running, cloudflare) {
        if (!cloudflare) localUrl = withContext(Dispatchers.IO) { store.localUrl() }
    }
    fun save(start: Boolean) {
        if (chatId == null || busy || running) return
        if (store.pendingRevocations(chatId).isNotEmpty()) {
            error = "Sharing is paused for safety. Retry the failed revocation in Shared links first."
            return
        }
        val normalized = domain.takeIf { it.isNotBlank() }?.let { ShareStore.normalizeDomain(it) }
        if (cloudflare && normalized == null) {
            error = "Enter an HTTPS domain or subdomain."
            return
        }
        val supplied = token.trim()
        if (cloudflare && supplied.isNotEmpty() && !TunnelCredentials.validToken(supplied)) {
            error = "Paste only the connector token, not a shell command."
            return
        }
        if (cloudflare && start && supplied.isEmpty() && !tokenSaved) {
            error = "Enter your Cloudflare connector token first."
            return
        }
        operation = "Checking sharing configuration"
        error = null
        routeResult = null
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val target = normalized ?: store.domain
                    if (store.activeChat != chatId || store.cloudflare != cloudflare || store.domain != target) {
                        recovery.configure(chatId, cloudflare, target) { stage ->
                            withContext(Dispatchers.Main) { operation = stage }
                        }
                    }
                    if (cloudflare && supplied.isNotEmpty()) {
                        withContext(Dispatchers.Main) { operation = "Saving connector token securely" }
                        credentials.save(chatId, requireNotNull(normalized), supplied)
                    }
                }
                token = ""
                credentialRevision++
                if (start) {
                    operation = "Starting sharing server"
                    ShareServerService.start(context, chatId)
                } else onClose()
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { error = "Could not save or start the sharing server. Check your connection and retry." }
            finally { operation = null }
        }
    }

    val localPermission = "android.permission.ACCESS_LOCAL_NETWORK"
    val requestLocalNetwork = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) save(start = true)
        else error = "Allow local network access to start LAN sharing."
    }

    if (guideOpen) {
        TunnelSetupGuide(
            recoveryReady = chatId != null,
            hostname = hostname,
            onRecovery = { guideOpen = false; recoverySetup = true },
            onConfigure = { guideOpen = false; if (!running) cloudflare = true; if (chatId == null) recoverySetup = true },
            onDismiss = { guideOpen = false }
        )
        return
    }
    AlertDialog(
        onDismissRequest = { if (!busy) onClose() },
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Sharing server")
                progressStage?.let { SharingProgress(it) }
            }
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                FilledTonalButton(enabled = !busy, onClick = { guideOpen = true }, modifier = Modifier.fillMaxWidth()) {
                    Text("Cloudflare setup guide")
                }
                Text(status)
                Text(recoveryMessage)
                if (chatId == null) {
                    TextButton(enabled = !busy, onClick = onRetry) { Text("Retry recovery") }
                    TextButton(enabled = !busy, onClick = { recoverySetup = !recoverySetup }) {
                        Text("Set or restore recovery passphrase")
                    }
                    if (recoverySetup) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(!restoreMode, { restoreMode = false; confirmPassphrase = "" }, label = { Text("Set up") }, enabled = !busy)
                            FilterChip(restoreMode, { restoreMode = true; confirmPassphrase = "" }, label = { Text("Restore") }, enabled = !busy)
                        }
                        Text("Protects your sharing backup. You do not need to enable file encryption.")
                        OutlinedTextField(passphrase, { passphrase = it }, label = { Text("Recovery passphrase") },
                            visualTransformation = PasswordVisualTransformation(), singleLine = true, enabled = !busy)
                        if (!restoreMode) OutlinedTextField(confirmPassphrase, { confirmPassphrase = it },
                            label = { Text("Confirm passphrase") }, visualTransformation = PasswordVisualTransformation(),
                            singleLine = true, enabled = !busy)
                        TextButton(enabled = !busy && if (restoreMode) passphrase.isNotEmpty() else
                            passphrase.length >= 8 && passphrase == confirmPassphrase, onClick = {
                            val secret = passphrase.toCharArray()
                            val restoring = restoreMode
                            operation = if (restoring) "Finding and decrypting recovery backup" else "Checking for an existing recovery backup"
                            error = null
                            scope.launch {
                                try {
                                    val success = withContext(Dispatchers.IO) {
                                        val ok = if (restoring) {
                                            val result = keyBackup.restore(secret)
                                            result is AppResult.Success && result.value == true
                                        } else {
                                            // Never replace an existing recovery secret through this shortcut.
                                            when (val existing = keyBackup.backupHint()) {
                                                is AppResult.Success -> false
                                                is AppResult.Failure -> if (existing.error == com.drdisagree.teledrive.core.common.AppError.NotFound) {
                                                    withContext(Dispatchers.Main) { operation = "Encrypting and uploading recovery backup" }
                                                    keyBackup.createBackup(secret, null) is AppResult.Success
                                                } else false
                                            }
                                        }
                                        if (ok) {
                                            withContext(Dispatchers.Main) { operation = "Saving recovery confirmation" }
                                            settingsRepository.update { it.copy(keyBackupCreated = true) }
                                        }
                                        ok
                                    }
                                    if (success) {
                                        recoverySetup = false
                                        onRetry()
                                    } else error = "Recovery could not be completed. If a backup already exists, use Restore and its original passphrase."
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (_: Exception) {
                                    error = "Recovery request failed. Check your connection and retry."
                                } finally {
                                    secret.fill('\u0000')
                                    passphrase = ""
                                    confirmPassphrase = ""
                                    operation = null
                                }
                            }
                        }) { Text(if (restoreMode) "Restore recovery" else "Create recovery backup") }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(!cloudflare, { cloudflare = false }, label = { Text("Local network") },
                        enabled = chatId != null && !running && !busy)
                    FilterChip(cloudflare, { cloudflare = true }, label = { Text("Cloudflare domain") },
                        enabled = chatId != null && !running && !busy)
                }
                if (cloudflare) {
                    OutlinedTextField(domain, { domain = it }, label = { Text("Public hostname") },
                        singleLine = true, enabled = chatId != null && !running && !busy)
                    Text("Cloudflare: $tunnelStatus")
                    TextButton(enabled = running && hostname != null && !testingRoute && !busy && !tunnelConnecting, onClick = {
                        val challenge = ShareServerService.healthChallenge
                        val address = hostname
                        if (challenge != null && address != null) {
                            testingRoute = true
                            routeResult = null
                            scope.launch {
                                try {
                                    val ok = withContext(Dispatchers.IO) {
                                        val connection = java.net.URL("$address/health/$challenge").openConnection() as javax.net.ssl.HttpsURLConnection
                                        try {
                                            connection.instanceFollowRedirects = false
                                            connection.connectTimeout = 8_000
                                            connection.readTimeout = 8_000
                                            connection.useCaches = false
                                            connection.responseCode == 200 && connection.inputStream.use { input ->
                                                val data = java.io.ByteArrayOutputStream()
                                                repeat(128) {
                                                    val byte = input.read()
                                                    if (byte == -1) return@use data.toByteArray().decodeToString() == "TeleDrive:$challenge"
                                                    data.write(byte)
                                                }
                                                false
                                            }
                                        } finally { connection.disconnect() }
                                    }
                                    routeResult = if (ok) "Public HTTPS route reaches this phone." else "Public route does not reach this connector. Check hostname, tunnel and origin."
                                } catch (e: CancellationException) { throw e }
                                catch (_: Exception) { routeResult = "HTTPS route test failed. Check DNS, tunnel and internet access." }
                                finally { testingRoute = false }
                            }
                        } else routeResult = "The local server is not ready. Try again."
                    }) { Text(if (testingRoute) "Testing public route…" else "Test public HTTPS route") }
                    routeResult?.let { Text(it) }
                    OutlinedTextField(
                        token, { token = it }, label = {
                            Text(if (tokenSaved) "Replace saved connector token" else "Cloudflare connector token")
                        }, singleLine = true, visualTransformation = PasswordVisualTransformation(),
                        enabled = chatId != null && !running && !busy
                    )
                    Text(if (tokenSaved) "Token saved securely on this phone. TeleDrive reconnects automatically when you open the app or copy a public link." else
                        "Paste the token from your existing Cloudflare Tunnel once. It is not backed up.")
                    if (chatId != null && store.pendingRevocations(chatId).isNotEmpty())
                        Text("Sharing paused for safety. Retry failed revocations in Shared links.", color = MaterialTheme.colorScheme.error)
                    if (tokenSaved && chatId != null && hostname != null && !running &&
                        !store.automaticSharing(chatId, hostname))
                        Text("Sharing is paused. Copy a public link or tap Connect tunnel to resume.")
                    if (tokenSaved && chatId != null && hostname != null) {
                        TextButton(enabled = !running && !busy, onClick = {
                            scope.launch {
                                withContext(Dispatchers.IO) {
                                    store.setAutomaticSharing(chatId, hostname, false)
                                    credentials.forget(chatId, hostname)
                                }
                                token = ""
                                credentialRevision++
                            }
                        }) { Text("Forget token") }
                    }
                    Text("Cloudflare public hostname route: http://127.0.0.1:${ShareStore.PORT}. TeleDrive runs the native connector itself.")
                    TextButton(onClick = { terminalOpen = !terminalOpen }) {
                        Text(if (terminalOpen) "Hide tunnel terminal" else "Open tunnel terminal")
                    }
                    if (terminalOpen) {
                        Text("TeleDrive tunnel terminal", fontFamily = FontFamily.Monospace)
                        Text((listOf("Server: $status", "Tunnel: $tunnelStatus") +
                            consoleLines.takeLast(20)).joinToString("\n"), fontFamily = FontFamily.Monospace)
                        OutlinedTextField(command, { command = it }, label = { Text("Command (help)") },
                            singleLine = true, enabled = !busy)
                        TextButton(enabled = !busy, onClick = {
                            val input = command.trim().lowercase()
                            command = ""
                            when (input) {
                                "help" -> TunnelConsole.log("Commands: connect, disconnect, status, logs, clear, help")
                                "connect", "start", "cloudflared tunnel run" -> if (running) TunnelConsole.log("Server already running.") else save(true)
                                "disconnect", "stop", "cloudflared tunnel stop" -> ShareServerService.stop(context)
                                "status" -> TunnelConsole.log("Server: $status; Tunnel: $tunnelStatus")
                                "logs" -> TunnelConsole.log("Showing recent connector events.")
                                "clear" -> TunnelConsole.clear()
                                else -> TunnelConsole.log("Unknown command. Type help. Commands are not sent to a shell.")
                            }
                        }) { Text("Run command") }
                    }
                } else {
                    Text(localUrl ?: "Connect to a local network to get an address.")
                    Text("Recipients need access to the same local network.")
                }
                error?.let { Text(it) }
            }
        },
        confirmButton = {
            TextButton(enabled = !busy && (running || chatId != null), onClick = {
                when {
                    running -> ShareServerService.stop(context)
                    !cloudflare && Build.VERSION.SDK_INT >= 37 &&
                        context.checkSelfPermission(localPermission) != PackageManager.PERMISSION_GRANTED ->
                        requestLocalNetwork.launch(localPermission)
                    else -> save(start = true)
                }
            }) { Text(if (running) "Stop server" else if (cloudflare) "Connect tunnel" else "Start server") }
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = {
                if (running || chatId == null) onClose() else save(start = false)
            }) { Text(if (running || chatId == null) "Close" else "Save settings") }
        }
    )
}

@Composable
private fun SharingProgress(stage: String) {
    var elapsed by remember(stage) { mutableStateOf(0L) }
    LaunchedEffect(stage) {
        val started = android.os.SystemClock.elapsedRealtime()
        while (true) {
            elapsed = (android.os.SystemClock.elapsedRealtime() - started) / 1000
            delay(1000)
        }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        CircularProgressIndicator(Modifier.size(26.dp), strokeWidth = 3.dp)
        Column(Modifier.weight(1f)) {
            Text(stage, style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            Text(if (elapsed < 60) "$elapsed s in this stage" else "${elapsed / 60}m ${elapsed % 60}s in this stage",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun FileLinkDialog(
    file: DriveFile, store: ShareStore, recovery: ShareRecovery, chatId: Long?,
    recoveryMessage: String, onRetry: () -> Unit,
    copyMode: Boolean = false, onOpenSettings: () -> Unit, onClose: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val status by ShareServerService.status.collectAsStateWithLifecycle()
    val tunnelStatus by TunnelConsole.status.collectAsStateWithLifecycle()
    val cipher = koinInject<CredentialCipher>()
    val credentials = remember(context, cipher) { TunnelCredentials(context.applicationContext, cipher) }
    var autoAttempted by remember(file.id, chatId, copyMode) { mutableStateOf(false) }
    var copyStage by remember(file.id) { mutableStateOf("Preparing download link") }
    var domainUrl by remember(file.id) { mutableStateOf<String?>(null) }
    var lanUrl by remember(file.id) { mutableStateOf<String?>(null) }
    var isCloudflare by remember(file.id) { mutableStateOf(false) }
    var link by remember(file.id) { mutableStateOf<ShareLink?>(null) }
    var base by remember(file.id) { mutableStateOf<String?>(null) }
    var hours by remember(file.id) { mutableStateOf("24") }
    var accessMode by remember(file.id) { mutableStateOf(ShareAccessMode.UNLIMITED) }
    var allowDownload by remember(file.id) { mutableStateOf(true) }
    val previewSupported = file.mimeType.lowercase() in ShareHttpServer.PREVIEW_TYPES
    var permanent by remember(file.id) { mutableStateOf(false) }
    var customDate by remember(file.id) { mutableStateOf(false) }
    var expiryDate by remember(file.id) { mutableStateOf("") }
    var password by remember(file.id) { mutableStateOf("") }
    var replacePassword by remember(file.id) { mutableStateOf(false) }
    var replaceLink by remember(file.id) { mutableStateOf(false) }
    var loaded by remember(file.id) { mutableStateOf(false) }
    var busy by remember(file.id) { mutableStateOf(false) }
    var feedback by remember(file.id) { mutableStateOf<String?>(null) }
    var copyAnimation by remember(file.id) { mutableStateOf(0) }
    val eligible = chatId != null && file.chatId == chatId && file.hasRemoteCopy && file.remoteFileId != null && !file.isTrashed
    val hoursValue = hours.toLongOrNull()?.takeIf { it in 1..87600 }
    val customExpiry = parseShareExpiry(expiryDate)
    val expiryValid = permanent || if (customDate) customExpiry != null else hoursValue != null
    val url = link?.takeIf { it.matches(file) }?.let { existing -> base?.let { "$it/s/${existing.token}" } }
    LaunchedEffect(file.id, chatId) {
        if (chatId == null) {
            link = null
            base = null
            loaded = false
            return@LaunchedEffect
        }
        val (saved, address, local) = withContext(Dispatchers.IO) {
            Triple(store.forFile(file.id), store.domain.ifBlank { null }, store.localUrl())
        }
        isCloudflare = store.cloudflare
        domainUrl = address
        lanUrl = local
        link = saved?.takeIf { it.matches(file) }
        base = if (isCloudflare) address else local
        if (!loaded) {
            accessMode = saved?.policy?.accessMode ?: ShareAccessMode.UNLIMITED
            allowDownload = saved?.policy?.allowDownload ?: true
            permanent = saved?.expires == 0L
            saved?.expires?.takeIf { it > 0 }?.let {
                expiryDate = formatShareExpiry(it)
                customDate = true
            }
        }
        loaded = true
    }

    fun change(revoke: Boolean) {
        if (chatId == null) return
        if (busy) return
        busy = true
        val revokeTokens = if (revoke) store.list(chatId).filter { it.fileId == file.id && !it.revoked }.map { it.token }.toSet() else emptySet()
        val secret = password.toCharArray()
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    if (revoke) {
                        recovery.revoke(chatId, file)
                        null
                    } else {
                        val expires = if (permanent) 0L else if (customDate) requireNotNull(customExpiry)
                        else System.currentTimeMillis() + requireNotNull(hoursValue) * 3_600_000L
                        val quota = if (accessMode == ShareAccessMode.UNLIMITED) 0 else 1
                        val policy = (if (replacePassword) ShareAccessPolicy.create(secret, quota)
                            else (link?.policy ?: ShareAccessPolicy()).copy(maxDownloads = quota))
                            .copy(accessMode = accessMode, allowDownload = when (accessMode) {
                                ShareAccessMode.VIEW_ONCE -> false
                                ShareAccessMode.SINGLE_DOWNLOAD -> true
                                ShareAccessMode.UNLIMITED -> allowDownload
                            })
                        recovery.save(chatId, file, expires, policy, replaceLink)
                    }
                }
                link = result
                feedback = if (revoke) "Link revoked." else "Link saved. Copy the current URL."
                replacePassword = false
                replaceLink = false
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                feedback = "Cloud recovery update failed. Retry online."
                if (revoke) ShareServerService.stopForRevocation(context, chatId, revokeTokens)
            } finally {
                secret.fill('\u0000')
                password = ""
                busy = false
            }
        }
    }

    fun copyDirect(address: String, preview: Boolean = false, closeAfterCopy: Boolean = false) {
        val drive = chatId ?: return
        if (!eligible || !loaded || busy) return
        busy = true
        feedback = null
        copyStage = "Preparing download link"
        scope.launch {
            try {
                val public = isCloudflare && address == domainUrl
                if (public) {
                    copyStage = "Starting Cloudflare automatically"
                    ShareServerService.ensureCloudflare(context, drive, address, credentials)
                }
                copyStage = "Preparing download link"
                val current = withContext(Dispatchers.IO) {
                    val existing = store.forFile(file.id)?.takeIf {
                        it.matches(file) && (it.expires == 0L || it.expires > System.currentTimeMillis())
                    }
                    val previous = store.forFile(file.id)
                    check(existing != null || previous?.policy?.restricted != true) { "Replace the expired one-time link explicitly." }
                    existing ?: recovery.save(drive, file, System.currentTimeMillis() + 86_400_000L)
                }
                link = current
                if (public) {
                    copyStage = "Connecting to Cloudflare"
                    val connected = ShareServerService.awaitCloudflare(address)
                    check(connected || ShareServerService.isCloudflareConnecting(address)) { "Sharing server could not start." }
                    feedback = if (connected) "Public link copied." else "Link copied. Cloudflare is still reconnecting."
                } else feedback = "Local link copied."
                check(store.activeChat == drive && !ProfileRuntime.switching &&
                    store.active(current.token) == current)
                check((store.remaining(current) ?: 1) > 0) { "Link already used; explicitly replace it in Share settings." }
                val download = "$address/s/${current.token}" + if (preview || !current.policy.allowDownload) "/preview" else ""
                context.getSystemService(ClipboardManager::class.java)
                    .setPrimaryClip(ClipData.newPlainText("TeleDrive download link", download))
                copyAnimation++
                if (closeAfterCopy) {
                    Toast.makeText(context, feedback, Toast.LENGTH_SHORT).show()
                    onClose()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                feedback = when {
                    store.pendingRevocations(drive).isNotEmpty() -> "Sharing paused for safety. Retry the failed revocation in Shared links."
                    isCloudflare && !credentials.has(drive, address) -> "Set up the Cloudflare connector token once in Sharing server."
                    link?.let { store.remaining(it) == 0 || it.policy.restricted && it.expires > 0 && it.expires <= System.currentTimeMillis() } == true ->
                        "One-time link used or expired. Replace it in Share link settings."
                    else -> "Could not prepare the public link. Check your connection and retry."
                }
            } finally {
                busy = false
            }
        }
    }

    // With one-time Cloudflare setup, the existing file-menu action is genuinely
    // one tap. Leave the dialog open only when configuration or a retry is needed.
    LaunchedEffect(file.id, chatId, loaded, eligible, isCloudflare, domainUrl, copyMode) {
        val drive = chatId
        val address = domainUrl
        if (copyMode && !autoAttempted && loaded && eligible && isCloudflare &&
            drive != null && address != null && credentials.has(drive, address) &&
            store.pendingRevocations(drive).isEmpty()) {
            autoAttempted = true
            copyDirect(address, closeAfterCopy = true)
        }
    }

    if (copyMode) {
        AlertDialog(
            onDismissRequest = { if (!busy) onClose() },
            title = { Column { Text("Copy download link"); if (busy || !loaded && chatId != null) SharingProgress(if (busy) copyStage else "Loading sharing details") } },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(file.name)
                    Text(recoveryMessage)
                    if (chatId == null) TextButton(onClick = onRetry) { Text("Retry recovery") }
                    else if (!eligible) Text("Upload this file to Telegram before sharing.")
                    Text("Cloudflare domain", style = androidx.compose.material3.MaterialTheme.typography.titleSmall)
                    Text(domainUrl ?: "No public hostname configured")
                    Text(if (!isCloudflare) "Switch to Cloudflare in Sharing server." else
                        if (tunnelStatus == "Connected to Cloudflare") "Tunnel connected" else "Tunnel: $tunnelStatus")
                    FilledTonalButton(
                        enabled = loaded && eligible && !busy && isCloudflare && domainUrl != null,
                        onClick = { domainUrl?.let { copyDirect(it, closeAfterCopy = true) } },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Copy Cloudflare link") }
                    Text("Local network", style = androidx.compose.material3.MaterialTheme.typography.titleSmall)
                    Text(lanUrl ?: "No local network address")
                    Text(if (isCloudflare) "Switch to Local network in Sharing server." else "Recipients must be on the same network.")
                    FilledTonalButton(
                        enabled = loaded && eligible && !busy && !isCloudflare && lanUrl != null,
                        onClick = { lanUrl?.let { copyDirect(it, closeAfterCopy = true) } },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Copy local link") }
                    if (isCloudflare) Text("TeleDrive starts sharing automatically. Keep this phone online for downloads.")
                    else if (status != ShareServerService.RUNNING) Text("Start the local sharing server to make the link reachable.")
                    Text("New links expire after 24 hours. Existing active links retain their expiry.")
                    feedback?.let { Text(it) }
                }
            },
            confirmButton = { TextButton(enabled = !busy, onClick = onClose) { Text("Close") } },
            dismissButton = { TextButton(enabled = !busy, onClick = onOpenSettings) { Text("Sharing server") } }
        )
        return
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onClose() },
        title = {
            Column {
                GlacierLogo(Modifier.size(64.dp), animationKey = copyAnimation)
                Text("Share link")
                if (busy || !loaded && chatId != null) SharingProgress(if (busy) "Updating encrypted sharing records" else "Loading sharing details")
            }
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(file.name)
                Text(recoveryMessage)
                if (chatId == null) TextButton(onClick = onRetry) { Text("Retry recovery") }
                else if (!eligible) Text("This file needs a completed Telegram upload before it can be shared.")
                if (isCloudflare) Text("Copying a public link automatically starts sharing. Keep this phone online.")
                else if (status != ShareServerService.RUNNING) Text("Start the local server in Sharing server to make links reachable.")
                if (base == null && loaded) Text("Set up an address in Settings → Sharing server.")
                if (eligible) {
                    Text("Access type", style = androidx.compose.material3.MaterialTheme.typography.titleSmall)
                    FilterChip(accessMode == ShareAccessMode.UNLIMITED, { accessMode = ShareAccessMode.UNLIMITED; allowDownload = true },
                        label = { Text("Unlimited access") }, enabled = !busy)
                    FilterChip(accessMode == ShareAccessMode.VIEW_ONCE, { accessMode = ShareAccessMode.VIEW_ONCE; allowDownload = false },
                        label = { Text("View once") }, enabled = !busy && isCloudflare && previewSupported)
                    FilterChip(accessMode == ShareAccessMode.SINGLE_DOWNLOAD, { accessMode = ShareAccessMode.SINGLE_DOWNLOAD; allowDownload = true },
                        label = { Text("Single download") }, enabled = !busy && isCloudflare)
                    if (accessMode == ShareAccessMode.VIEW_ONCE) Text("One browser session, up to one hour. Screenshots and saving displayed media cannot be prevented.")
                    if (accessMode == ShareAccessMode.SINGLE_DOWNLOAD) Text("One full download start. Interrupted downloads cannot resume.")
                    if (!previewSupported) Text("Browser preview is unavailable for this file type.")
                    if (accessMode == ShareAccessMode.UNLIMITED && isCloudflare && previewSupported) {
                        FilterChip(allowDownload, { allowDownload = !allowDownload }, label = { Text(if (allowDownload) "Direct downloads allowed" else "Preview only") }, enabled = !busy)
                    }
                    Text("Expiration", style = androidx.compose.material3.MaterialTheme.typography.titleSmall)
                    FilterChip(permanent, { permanent = !permanent }, label = { Text("Never expires") }, enabled = !busy)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        listOf("1" to "1 hour", "24" to "24 hours", "168" to "7 days").forEach { (value, label) ->
                            FilterChip(!permanent && !customDate && hours == value, { permanent = false; customDate = false; hours = value },
                                label = { Text(label) }, enabled = !busy)
                        }
                    }
                    if (!permanent) {
                        FilterChip(customDate, { customDate = !customDate }, label = { Text("Custom date and time") })
                        if (customDate) {
                            OutlinedTextField(expiryDate, { expiryDate = it }, label = { Text("YYYY-MM-DD HH:mm (local)") },
                                singleLine = true, isError = expiryDate.isNotBlank() && customExpiry == null)
                        } else OutlinedTextField(hours, { hours = it }, label = { Text("Expires in hours") }, singleLine = true)
                    }
                    Text(if (link?.policy?.passwordProtected == true) "Password protected" else "No password")
                    if (isCloudflare) {
                        FilterChip(replacePassword, { replacePassword = !replacePassword }, label = { Text("Set / replace password") })
                        if (replacePassword) {
                            OutlinedTextField(password, { password = it }, label = { Text("Password (8+ characters; blank removes)") },
                                visualTransformation = PasswordVisualTransformation(), singleLine = true)
                            Text("Recipients use username teledrive and this password. HTTPS only.")
                        }
                    } else Text("Password protection requires Cloudflare HTTPS.")
                    if (link?.policy?.let { it.maxDownloads > 0 && it.accessMode == ShareAccessMode.UNLIMITED } == true)
                        Text("This older link has a download limit. Choose an access type to replace it.")
                    if (link?.let { store.remaining(it) == 0 } == true) Text("This link has already been used. Enable Replace link to issue a new one.")
                    if (link != null) FilterChip(replaceLink, { replaceLink = !replaceLink }, label = { Text("Replace link") })
                    Text("Changing access rules replaces the URL and revokes the old link.")
                    link?.let {
                        Text(when {
                            it.expires == 0L -> "Current link has no expiry."
                            it.expires <= System.currentTimeMillis() -> "Current link has expired."
                            else -> "Current link expires ${java.text.DateFormat.getDateTimeInstance().format(java.util.Date(it.expires))}."
                        })
                    }
                }
                if (url != null && link?.let { it.expires == 0L || it.expires > System.currentTimeMillis() } == true) {
                    val addressMode = if (url.startsWith("https://")) "Cloudflare domain" else "Local network"
                    Text(addressMode, style = androidx.compose.material3.MaterialTheme.typography.labelLarge)
                    Text(url)
                    FilledTonalButton(enabled = !busy && (link?.let { store.remaining(it) } ?: 1) > 0, onClick = { base?.let { copyDirect(it) } }) {
                        Text(if (link?.policy?.allowDownload == false) "Copy viewing link" else if (link?.policy?.accessMode == ShareAccessMode.SINGLE_DOWNLOAD) "Copy single-download link" else "Copy download link")
                    }
                    if (previewSupported && link?.policy?.accessMode != ShareAccessMode.SINGLE_DOWNLOAD)
                        TextButton(enabled = !busy && (link?.let { store.remaining(it) } ?: 1) > 0, onClick = { base?.let { copyDirect(it, preview = true) } }) { Text("Copy preview link") }
                }
                if (link != null) TextButton(enabled = eligible && !busy, onClick = { change(revoke = true) }) {
                    Text("Revoke link")
                }
                feedback?.let { Text(it) }
            }
        },
        confirmButton = {
            TextButton(enabled = loaded && !busy && eligible && base != null && expiryValid &&
                (!replacePassword || password.isEmpty() || password.length in 8..256) &&
                (isCloudflare || accessMode == ShareAccessMode.UNLIMITED && allowDownload) &&
                (accessMode != ShareAccessMode.VIEW_ONCE && allowDownload || previewSupported),
                onClick = { change(revoke = false) }) {
                Text(if (link == null) "Create link" else "Save link settings")
            }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onClose) { Text("Close") } }
    )
}
