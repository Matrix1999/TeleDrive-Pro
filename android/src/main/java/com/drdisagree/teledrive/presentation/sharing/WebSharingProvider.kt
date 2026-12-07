package com.drdisagree.teledrive.presentation.sharing

import androidx.compose.foundation.layout.size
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
import androidx.compose.material3.AlertDialog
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.drdisagree.teledrive.core.crypto.StreamCrypto
import com.drdisagree.teledrive.core.crypto.WrappedKeyRepository
import com.drdisagree.teledrive.core.telegram.TelegramAuthState
import com.drdisagree.teledrive.core.telegram.TelegramClient
import com.drdisagree.teledrive.core.sharing.ShareRecovery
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
    val recovery = remember(store, telegram, settings, keys, crypto) {
        ShareRecovery(context.applicationContext, store, telegram, settings, keys, crypto)
    }
    val prefs by settings.preferences.collectAsStateWithLifecycle(initialValue = UserPreferences())
    val auth by telegram.authState.collectAsStateWithLifecycle()
    val chat = prefs.storageChatId
    var recoveredChat by remember { mutableStateOf<Long?>(null) }
    var recoveryMessage by remember { mutableStateOf("Restoring sharing settings…") }
    var retry by remember { mutableStateOf(0) }
    LaunchedEffect(chat, auth, prefs.keyBackupCreated, retry) {
        recoveredChat = null
        if (auth != TelegramAuthState.Ready || chat == null) return@LaunchedEffect
        recoveryMessage = "Restoring encrypted sharing settings…"
        try {
            withContext(Dispatchers.IO) { recovery.restore(chat) }
            recoveredChat = chat
            recoveryMessage = "Sharing recovery is up to date."
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            recoveryMessage = "Sharing recovery unavailable. Set or restore your recovery passphrase in Security settings, then retry online."
        }
    }
    val readyChat = recoveredChat?.takeIf { it == chat && auth == TelegramAuthState.Ready }
    var editingServer by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<String?>(null) }

    CompositionLocalProvider(LocalWebSharingActions provides WebSharingActions(
        openFile = { selected = it },
        openSettings = { editingServer = true }
    ), content = content)

    if (editingServer) key(readyChat) {
        ServerDialog(store, recovery, readyChat, recoveryMessage, { retry++ }) { editingServer = false }
    }
    selected?.let { id ->
        val file by remember(id) { files.observeFile(id) }.collectAsStateWithLifecycle(initialValue = null)
        val target = file
        if (target != null) FileLinkDialog(target, store, recovery, readyChat, recoveryMessage, { retry++ }) {
            selected = null
        } else {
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
    onRetry: () -> Unit, onClose: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val status by ShareServerService.status.collectAsStateWithLifecycle()
    val running = status == ShareServerService.RUNNING
    var cloudflare by remember { mutableStateOf(store.cloudflare) }
    var domain by remember { mutableStateOf(store.domain) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var localUrl by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(running, cloudflare) {
        if (!cloudflare) localUrl = withContext(Dispatchers.IO) { store.localUrl() }
    }
    fun save(start: Boolean) {
        if (chatId == null) return
        val normalized = domain.takeIf { it.isNotBlank() }?.let { ShareStore.normalizeDomain(it) }
        if (cloudflare && normalized == null) {
            error = "Enter an HTTPS domain or subdomain."
            return
        }
        busy = true
        error = null
        scope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) { recovery.configure(chatId, cloudflare, normalized ?: store.domain) }
                if (start) ShareServerService.start(context)
            }
            busy = false
            if (result.isFailure) error = "Could not save or start the sharing server."
            else if (!start) onClose()
        }
    }

    val localPermission = "android.permission.ACCESS_LOCAL_NETWORK"
    val requestLocalNetwork = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) save(start = true)
        else error = "Allow local network access to start LAN sharing."
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onClose() },
        title = { Text("Sharing server") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(status)
                Text(recoveryMessage)
                if (chatId == null) TextButton(onClick = onRetry) { Text("Retry recovery") }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(!cloudflare, { cloudflare = false }, label = { Text("Local network") },
                        enabled = chatId != null && !running && !busy)
                    FilterChip(cloudflare, { cloudflare = true }, label = { Text("Cloudflare domain") },
                        enabled = chatId != null && !running && !busy)
                }
                if (cloudflare) {
                    OutlinedTextField(domain, { domain = it }, label = { Text("Public hostname") },
                        singleLine = true, enabled = chatId != null && !running && !busy)
                    Text("Point a Cloudflare Tunnel running on this device to http://127.0.0.1:${ShareStore.PORT}. Add your hostname as the published application route.")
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
            }) { Text(if (running) "Stop server" else "Start server") }
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = {
                if (running || chatId == null) onClose() else save(start = false)
            }) { Text(if (running || chatId == null) "Close" else "Save settings") }
        }
    )
}

@Composable
private fun FileLinkDialog(
    file: DriveFile, store: ShareStore, recovery: ShareRecovery, chatId: Long?,
    recoveryMessage: String, onRetry: () -> Unit, onClose: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val status by ShareServerService.status.collectAsStateWithLifecycle()
    var link by remember(file.id) { mutableStateOf<ShareLink?>(null) }
    var base by remember(file.id) { mutableStateOf<String?>(null) }
    var hours by remember(file.id) { mutableStateOf("24") }
    var permanent by remember(file.id) { mutableStateOf(false) }
    var loaded by remember(file.id) { mutableStateOf(false) }
    var busy by remember(file.id) { mutableStateOf(false) }
    var feedback by remember(file.id) { mutableStateOf<String?>(null) }
    var copyAnimation by remember(file.id) { mutableStateOf(0) }
    val eligible = chatId != null && file.chatId == chatId && file.hasRemoteCopy && file.remoteFileId != null && !file.isTrashed
    val hoursValue = hours.toLongOrNull()?.takeIf { it in 1..87600 }
    val url = link?.takeIf { it.matches(file) }?.let { existing -> base?.let { "$it/s/${existing.token}" } }
    LaunchedEffect(file.id, status, chatId) {
        if (chatId == null) {
            link = null
            base = null
            loaded = false
            return@LaunchedEffect
        }
        val (saved, address) = withContext(Dispatchers.IO) {
            store.forFile(file.id) to store.baseUrl()
        }
        link = saved?.takeIf { it.matches(file) }
        base = address
        if (!loaded) permanent = saved?.expires == 0L
        loaded = true
    }

    fun change(revoke: Boolean) {
        if (chatId == null) return
        busy = true
        scope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    if (revoke) {
                        recovery.revoke(chatId, file)
                        null
                    } else {
                        val expires = if (permanent) 0L else
                            System.currentTimeMillis() + requireNotNull(hoursValue) * 3_600_000L
                        recovery.save(chatId, file, expires)
                    }
                }
            }
            result.onSuccess {
                link = it
                feedback = if (revoke) "Link revoked." else "Link saved."
            }.onFailure {
                if (it is CancellationException) throw it
                feedback = "Cloud recovery update failed. Retry online."
                if (revoke) ShareServerService.stop(context)
            }
            busy = false
        }
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onClose() },
        title = {
            Column {
                GlacierLogo(Modifier.size(64.dp), animationKey = copyAnimation)
                Text("Share link")
            }
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(file.name)
                Text(recoveryMessage)
                if (chatId == null) TextButton(onClick = onRetry) { Text("Retry recovery") }
                else if (!eligible) Text("This file needs a completed Telegram upload before it can be shared.")
                if (status != ShareServerService.RUNNING) Text("Start the server in Settings → Sharing server to make links reachable.")
                if (base == null && loaded) Text("Set up an address in Settings → Sharing server.")
                if (eligible) {
                    FilterChip(permanent, { permanent = !permanent }, label = { Text("Never expires") })
                    if (!permanent) OutlinedTextField(hours, { hours = it },
                        label = { Text("Expires in hours") }, singleLine = true)
                    link?.let {
                        Text(when {
                            it.expires == 0L -> "Current link has no expiry."
                            it.expires <= System.currentTimeMillis() -> "Current link has expired."
                            else -> "Current link expires ${java.text.DateFormat.getDateTimeInstance().format(java.util.Date(it.expires))}."
                        })
                    }
                }
                if (url != null && link?.let { it.expires == 0L || it.expires > System.currentTimeMillis() } == true) {
                    val downloadUrl = "$url/download"
                    val addressMode = if (url.startsWith("https://")) "Cloudflare domain" else "Local network"
                    val clipboard = context.getSystemService(ClipboardManager::class.java)
                    Text(addressMode, style = androidx.compose.material3.MaterialTheme.typography.labelLarge)
                    Text(downloadUrl)
                    FilledTonalButton(onClick = {
                        clipboard.setPrimaryClip(ClipData.newPlainText("TeleDrive download link", downloadUrl))
                        copyAnimation++
                        feedback = "Download link copied."
                    }) { Text("Copy download link") }
                    TextButton(onClick = {
                        clipboard.setPrimaryClip(ClipData.newPlainText("TeleDrive preview link", url))
                        feedback = "Preview link copied."
                    }) { Text("Copy preview link") }
                }
                if (link != null) TextButton(enabled = eligible && !busy, onClick = { change(revoke = true) }) {
                    Text("Revoke link")
                }
                feedback?.let { Text(it) }
            }
        },
        confirmButton = {
            TextButton(enabled = loaded && !busy && eligible && base != null && (permanent || hoursValue != null),
                onClick = { change(revoke = false) }) {
                Text(if (link == null) "Create link" else "Update expiry")
            }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onClose) { Text("Close") } }
    )
}
