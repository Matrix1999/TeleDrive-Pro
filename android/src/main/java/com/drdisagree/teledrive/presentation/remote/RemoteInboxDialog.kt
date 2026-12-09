package com.drdisagree.teledrive.presentation.remote

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Switch
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.work.*
import com.drdisagree.teledrive.core.accounts.forProfile
import com.drdisagree.teledrive.core.accounts.profileWorkName
import com.drdisagree.teledrive.core.crypto.CredentialCipher
import com.drdisagree.teledrive.core.remote.*
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.callbackFlow
import org.koin.compose.koinInject
import okhttp3.*

@Composable
internal fun RemoteInboxDialog(onClose: () -> Unit) {
    val context = LocalContext.current
    val cipher = koinInject<CredentialCipher>()
    val store = remember(context, cipher) { RemoteInboxStore(context.applicationContext, cipher) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var config by remember { mutableStateOf(store.config()) }
    var origin by remember { mutableStateOf(config?.origin.orEmpty()) }
    var token by remember { mutableStateOf("") }
    var listening by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("Disconnected") }
    var offers by remember { mutableStateOf(store.cachedOffers()) }
    var background by remember { mutableStateOf(store.backgroundEnabled()) }
    var autoGrant by remember { mutableStateOf(store.autoGrant()) }
    var confirmAuto by remember { mutableStateOf<Uri?>(null) }
    val autoPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null && runCatching {
                context.contentResolver.takePersistableUriPermission(uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            }.isSuccess) confirmAuto = uri
    }
    val offer = offers.firstOrNull()
    var chosenTree by remember { mutableStateOf<Uri?>(null) }
    var pending by remember { mutableStateOf(store.pending()) }
    val manager = remember(context) { WorkManager.getInstance(context) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        chosenTree = uri?.takeIf {
            runCatching { context.contentResolver.takePersistableUriPermission(it,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }.isSuccess
        }
    }
    LaunchedEffect(config, listening, lifecycle) {
        val active = config ?: return@LaunchedEffect
        if (!listening) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            var backoff = 1000L
            while (true) {
                status = "Connecting"
                events(active).collect { event ->
                    when (event) {
                        is InboxEvent.Online -> { status = "Connected"; backoff = 1000L }
                        is InboxEvent.Offer -> {
                            val received = runCatching {
                                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                    RemoteInboxSchedule.receiveAutomatically(context, store, active, event.value)
                                }
                            }.getOrDefault(false)
                            if (!received && store.eligible(event.value) &&
                                offers.none { it.id == event.value.id } && offers.size < 100)
                                offers = offers + event.value
                        }
                        is InboxEvent.Offline -> status = "Disconnected"
                    }
                }
                delay(backoff)
                backoff = (backoff * 2).coerceAtMost(30_000L)
            }
        }
    }
    LaunchedEffect(Unit) {
        while (true) {
            pending = store.pending()
            autoGrant = store.autoGrant()
            val cached = store.cachedOffers()
            offers = (offers + cached).filter { store.eligible(it) }.distinctBy { it.id }.take(500)
            delay(2000L)
        }
    }
    AlertDialog(onDismissRequest = onClose, title = { Text("Remote inbox") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Receive files from your own HTTPS server. Approve individual files, or authorize one dedicated folder for automatic delivery. Received files are never executed or installed.")
            OutlinedTextField(origin, { origin = it }, label = { Text("HTTPS server origin") }, enabled = !listening, singleLine = true)
            OutlinedTextField(token, { token = it }, label = { Text("Pairing secret") }, enabled = !listening,
                singleLine = true, visualTransformation = PasswordVisualTransformation())
            Text(status)
            Row {
                Switch(checked = background, enabled = config != null, onCheckedChange = { enabled ->
                    runCatching {
                        if (!enabled) RemoteInboxSchedule.revokeAutomatic(context, store)
                        store.setBackground(enabled)
                        autoGrant = store.autoGrant()
                        RemoteInboxSchedule.update(context, enabled)
                        background = enabled
                    }.onFailure { status = "Could not change background checks" }
                })
                Text("Check for offers in background (Android schedules checks)")
            }
            Text(if (autoGrant != null) "Auto Receive enabled · dedicated folder authorized" else "Auto Receive off")
            TextButton(enabled = config != null, onClick = {
                if (autoGrant != null) {
                    RemoteInboxSchedule.revokeAutomatic(context, store)
                    autoGrant = null
                    status = "Automatic receipt disabled"
                } else autoPicker.launch(null)
            }) { Text(if (autoGrant != null) "Disable Auto Receive" else "Choose Auto Receive folder") }
            Text("Automatic files go only into the authorized folder, up to 512 MiB per file. No overwrites or remote folder paths. Background delivery may be delayed by Android.")
            TextButton(onClick = {
                if (listening) { listening = false; offers = emptyList(); status = "Disconnected" }
                else {
                    val proposed = RemoteInboxConfig(origin.trim(), token.ifBlank {
                        config?.takeIf { it.origin == origin.trim() }?.token.orEmpty()
                    })
                    if (proposed.valid()) {
                        if (runCatching { store.save(proposed) }.isSuccess) {
                            config = proposed; token = ""; listening = true; offers = emptyList()
                            background = store.backgroundEnabled()
                            autoGrant = store.autoGrant()
                            RemoteInboxSchedule.update(context, background)
                        } else status = "Could not save server securely"
                    } else status = "Enter an HTTPS origin and a valid pairing secret"
                }
            }) { Text(if (listening) "Disconnect" else "Connect") }
            TextButton(enabled = !listening && config != null, onClick = {
                RemoteInboxSchedule.revokeAutomatic(context, store)
                store.forget()
                autoGrant = null
                RemoteInboxSchedule.update(context, false)
                background = false
                store.pending().forEach { manager.cancelUniqueWork(profileWorkName("remote-inbox:$it")); store.remove(it) }
                pending = store.pending()
                 config = null; token = ""; offers = emptyList(); chosenTree = null
                status = "Disconnected; saved connection removed"
            }) { Text("Forget server and cancel transfers") }
            offer?.let { item ->
                Text("Incoming: ${item.name}")
                Text("${item.size} bytes · Folder: ${item.folder.ifBlank { "(selected folder)" }}")
                TextButton(onClick = { picker.launch(null) }) { Text("Choose destination folder") }
                chosenTree?.let { Text("Folder authorized") }
                TextButton(enabled = chosenTree != null && config != null, onClick = {
                    val active = config ?: return@TextButton
                    val tree = chosenTree ?: return@TextButton
                    val id = item.id
                    runCatching {
                        store.approve(id, ApprovedRemoteFile(item, active, tree.toString()))
                        val request = OneTimeWorkRequestBuilder<RemoteInboxWorker>()
                            .setInputData(workDataOf("localId" to id))
                            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                            .forProfile().build()
                        manager.enqueueUniqueWork(profileWorkName("remote-inbox:$id"), ExistingWorkPolicy.KEEP, request)
                        pending = store.pending()
                    }.onSuccess { offers = offers.drop(1); chosenTree = null; status = "Approved transfer queued" }
                        .onFailure { status = "Could not queue transfer" }
                }) { Text("Approve and receive") }
                TextButton(onClick = { store.dismiss(item); offers = offers.drop(1); chosenTree = null }) { Text("Dismiss offer") }
            }
            if (pending.isNotEmpty()) Text("Saved transfer requests")
            pending.forEach { id ->
                val job = remember(id) { runCatching { store.job(id) }.getOrNull() }
                job?.let {
                    Text(it.offer.name)
                    TextButton(onClick = {
                        val request = OneTimeWorkRequestBuilder<RemoteInboxWorker>()
                            .setInputData(workDataOf("localId" to id))
                            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                            .forProfile().build()
                        manager.enqueueUniqueWork(profileWorkName("remote-inbox:$id"), ExistingWorkPolicy.KEEP, request)
                        status = "Transfer queued or already running"
                    }) { Text("Resume approved transfer") }
                    TextButton(onClick = {
                        manager.cancelUniqueWork(profileWorkName("remote-inbox:$id"))
                        store.remove(id); pending = store.pending()
                    }) { Text("Cancel and remove") }
                }
            }
        }
    }, confirmButton = { TextButton(onClick = onClose) { Text("Close") } })
    confirmAuto?.let { tree ->
        AlertDialog(onDismissRequest = { confirmAuto = null },
            title = { Text("Allow automatic file delivery?") },
            text = { Text("Files from this saved HTTPS server will be downloaded without individual approval, only into the folder you just selected. Transfers are visible and cancelable. You can disable access at any time. Existing files will not be overwritten.") },
            confirmButton = { TextButton(onClick = {
                confirmAuto = null
                runCatching {
                    store.enableAutoReceive(tree)
                    autoGrant = store.autoGrant()
                    background = store.backgroundEnabled()
                    RemoteInboxSchedule.update(context, true)
                    RemoteInboxSchedule.checkNow(context)
                }.onSuccess { status = "Auto Receive enabled" }
                    .onFailure { status = "Could not authorize folder" }
            }) { Text("Enable Auto Receive") } },
            dismissButton = { TextButton(onClick = { confirmAuto = null }) { Text("Cancel") } })
    }
}

private sealed interface InboxEvent {
    data object Online : InboxEvent
    data object Offline : InboxEvent
    data class Offer(val value: RemoteOffer) : InboxEvent
}

private fun events(config: RemoteInboxConfig) = callbackFlow<InboxEvent> {
    val request = Request.Builder().url(config.endpoint("ws"))
        .header("Authorization", "Bearer ${config.token}").build()
    val socket = RemoteInboxProtocol.http.newWebSocket(request, object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) { trySend(InboxEvent.Online) }
        override fun onMessage(webSocket: WebSocket, text: String) {
            if (text.length > 4096) return
            val offer = runCatching { RemoteInboxProtocol.json.decodeFromString<RemoteOffer>(text) }.getOrNull()
            if (offer?.valid() == true) trySend(InboxEvent.Offer(offer))
        }
        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) { trySend(InboxEvent.Offline); close() }
        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) { trySend(InboxEvent.Offline); close() }
    })
    awaitClose { socket.cancel() }
}
