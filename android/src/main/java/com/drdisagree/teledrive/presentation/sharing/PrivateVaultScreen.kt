package com.drdisagree.teledrive.presentation.sharing

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.drdisagree.teledrive.core.crypto.StreamCrypto
import com.drdisagree.teledrive.core.files.DownloadWriter
import com.drdisagree.teledrive.core.media.MediaSourceFactory
import com.drdisagree.teledrive.core.sharing.*
import com.drdisagree.teledrive.core.telegram.TelegramClient
import com.drdisagree.teledrive.domain.model.*
import com.drdisagree.teledrive.domain.repository.*
import kotlinx.coroutines.*
import org.koin.compose.koinInject

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PrivateVaultScreen(chat: Long?, telegram: TelegramClient, files: FileRepository,
    settings: SettingsRepository, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sources = koinInject<MediaSourceFactory>()
    val writer = koinInject<DownloadWriter>()
    val crypto = koinInject<StreamCrypto>()
    val vault = remember(chat, telegram, sources, writer, settings, crypto) {
        PrivateVault(context.applicationContext, telegram, sources, writer, settings, crypto)
    }
    var password by remember { mutableStateOf("") }
    var session by remember(chat) { mutableStateOf<VaultSession?>(null) }
    var entries by remember(chat) { mutableStateOf(emptyList<VaultEntry>()) }
    var cloud by remember(chat) { mutableStateOf(emptyList<DriveFile>()) }
    var query by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf(emptySet<String>()) }
    var busy by remember { mutableStateOf(false) }
    var job by remember { mutableStateOf<Job?>(null) }
    var status by remember { mutableStateOf("Use a separate passphrase of at least 12 characters. No password reset is possible.") }
    var confirmCopy by remember { mutableStateOf(false) }
    val lifecycle = LocalLifecycleOwner.current
    fun lock() {
        job?.cancel()
        session?.close(); session = null; entries = emptyList(); cloud = emptyList()
        selected = emptySet(); password = ""; busy = false
    }
    DisposableEffect(chat, lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) lock() }
        lifecycle.lifecycle.addObserver(observer)
        onDispose { lifecycle.lifecycle.removeObserver(observer); lock() }
    }
    fun perform(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        job = scope.launch {
            try { block() }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { status = "Operation failed. Check the passphrase, connection, available space and Telegram file size limit." }
            finally { busy = false }
        }
    }
    Dialog(onDismissRequest = { lock(); onClose() }, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)) {
        Scaffold(topBar = { TopAppBar(title = { Text("Private vault") }, actions = {
            TextButton(onClick = { lock(); onClose() }) { Text("Close") }
        }) }) { padding ->
            LazyColumn(Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    Text(status)
                    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    if (session == null) {
                        Text("Vault copies have separately encrypted names and contents. Ordinary source files remain unchanged and are not made private by copying.")
                        OutlinedTextField(password, { password = it }, label = { Text("Vault passphrase") }, singleLine = true,
                            visualTransformation = PasswordVisualTransformation(), enabled = !busy)
                        Button(enabled = chat != null && password.length in 12..256 && !busy, onClick = {
                            val drive = requireNotNull(chat)
                            val secret = password.toCharArray(); password = ""
                            perform {
                                val unlocked = try { withContext(Dispatchers.IO) { vault.unlock(drive, secret) } }
                                    finally { secret.fill('\u0000') }
                                session = unlocked
                                entries = unlocked.entries
                                status = if (entries.isEmpty()) "Empty vault. The passphrase is established when the first encrypted copy is uploaded." else "${entries.size} encrypted vault files."
                            }
                        }) { Text("Unlock vault") }
                    } else {
                        Text("Unlocked for this screen only. Leaving the app or closing the screen locks it.")
                        TextButton(onClick = { lock(); status = "Vault locked." }) { Text("Lock") }
                        Text("Vault files · ${entries.size}")
                    }
                }
                if (session != null) {
                    items(entries, key = { it.metadata.id }) { entry ->
                        OutlinedCard(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(12.dp)) {
                                Text(entry.metadata.name)
                                Text("${entry.metadata.size} bytes")
                                TextButton(enabled = !busy, onClick = {
                                    val active = session ?: return@TextButton
                                    perform {
                                        status = "Decrypting and exporting…"
                                        withContext(Dispatchers.IO) { vault.restore(active, entry) }
                                        status = "Exported to Downloads/TeleDrive/Private vault exports. This exported copy is not encrypted."
                                    }
                                }) { Text("Export decrypted copy") }
                            }
                        }
                    }
                    item {
                        Text("Add encrypted copies")
                        Button(enabled = !busy, onClick = {
                            perform {
                                cloud = withContext(Dispatchers.IO) {
                                    files.fileIds(FileQuerySpec(remoteOnly = true, showHidden = true, showArchived = true))
                                        .chunked(400).flatMap { files.getFiles(it) }.filter { it.chatId == chat && it.hasRemoteCopy && !it.isTrashed }
                                }
                            }
                        }) { Text("Load backed-up files") }
                        OutlinedTextField(query, { query = it }, label = { Text("Search cloud files") }, singleLine = true)
                        Button(enabled = !busy && selected.isNotEmpty(), onClick = { confirmCopy = true }) { Text("Encrypt ${selected.size} selected copies") }
                    }
                    items(cloud.filter { it.name.contains(query.trim(), true) }, key = { it.id }) { file ->
                        Row {
                            Checkbox(file.id in selected, { checked -> selected = if (checked) selected + file.id else selected - file.id }, enabled = !busy)
                            Text(file.name, Modifier.padding(top = 12.dp))
                        }
                    }
                }
            }
        }
        if (confirmCopy) AlertDialog(onDismissRequest = { confirmCopy = false }, title = { Text("Create encrypted vault copies?") },
            text = { Text("The original cloud files and phone originals remain accessible. Vault copies require your separate passphrase. Files exceeding Telegram's single-document limit are skipped.") },
            confirmButton = { TextButton(onClick = {
                confirmCopy = false
                val active = session ?: return@TextButton
                val chosen = cloud.filter { it.id in selected }
                perform {
                    var added = 0; var failed = 0
                    for (f in chosen) {
                        status = "Encrypting ${f.name}…"
                        try {
                            val entry = withContext(Dispatchers.IO) { vault.add(active, f) }
                            entries = entries + entry; added++
                        } catch (e: CancellationException) { throw e }
                        catch (_: Exception) { failed++ }
                    }
                    status = "$added encrypted copies uploaded; $failed not uploaded."
                    selected = emptySet()
                }
            }) { Text("Encrypt copies") } }, dismissButton = { TextButton(onClick = { confirmCopy = false }) { Text("Cancel") } })
    }
}
