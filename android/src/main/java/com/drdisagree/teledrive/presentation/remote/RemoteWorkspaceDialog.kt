package com.drdisagree.teledrive.presentation.remote

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.drdisagree.teledrive.core.crypto.CredentialCipher
import com.drdisagree.teledrive.core.remote.*
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import org.koin.compose.koinInject

@Composable
internal fun RemoteWorkspaceDialog(onClose: () -> Unit) {
    val context = LocalContext.current
    val cipher = koinInject<CredentialCipher>()
    val store = remember(context, cipher) { WorkspaceProfiles(context.applicationContext, cipher) }
    val scope = rememberCoroutineScope()
    val queue = remember(context, cipher) { WorkspaceQueue(context.applicationContext, cipher) }
    var queueOpen by remember { mutableStateOf(false) }
    var favoritesOpen by remember { mutableStateOf(false) }
    var profiles by remember { mutableStateOf<List<WorkspaceProfile>>(emptyList()) }
    var active by remember { mutableStateOf<WorkspaceProfile?>(null) }
    var editor by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<WorkspaceProfile?>(null) }
    var forget by remember { mutableStateOf<WorkspaceProfile?>(null) }
    var directory by remember { mutableStateOf("/") }
    var entries by remember { mutableStateOf<List<WorkspaceEntry>>(emptyList()) }
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var search by remember { mutableStateOf("") }
    var showHidden by remember { mutableStateOf(true) }
    var sort by remember { mutableStateOf("Name") }
    var error by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var runningJob by remember { mutableStateOf<Job?>(null) }
    var nameAction by remember { mutableStateOf<String?>(null) }
    var newName by remember { mutableStateOf("") }
    var renameItem by remember { mutableStateOf<WorkspaceEntry?>(null) }
    var managementAction by remember { mutableStateOf<String?>(null) }
    var managementNames by remember { mutableStateOf<List<String>>(emptyList()) }
    var managementTarget by remember { mutableStateOf("/") }
    var deletionPlan by remember { mutableStateOf<List<WorkspaceNode>>(emptyList()) }
    var previewPath by remember { mutableStateOf<String?>(null) }
    var previewBytes by remember { mutableStateOf<ByteArray?>(null) }
    var editedText by remember { mutableStateOf("") }
    var previewImage by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    var previewMedia by remember { mutableStateOf<java.io.File?>(null) }
    DisposableEffect(previewMedia) {
        val staged = previewMedia
        onDispose { staged?.delete() }
    }
    var confirmEdit by remember { mutableStateOf(false) }
    var pendingDownload by remember { mutableStateOf<List<WorkspaceEntry>>(emptyList()) }
    val progress = remember { MutableStateFlow("") }
    val progressText by progress.collectAsState()

    fun runOperation(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = ""
        progress.value = ""
        runningJob = scope.launch {
            try { action() }
            catch (e: CancellationException) { error = "Operation cancelled."; throw e }
            catch (e: WorkspaceConnectionException) {
                error = e.message.orEmpty()
            }
            catch (_: Exception) {
                error = "Operation stopped. Some items may already have changed. Refresh and check the connection, permissions, destination and storage."
            } finally { busy = false; runningJob = null }
        }
    }
    suspend fun refresh(profile: WorkspaceProfile, path: String) {
        val result = withContext(Dispatchers.IO) { SftpWorkspace(profile).list(path) }
        directory = path
        entries = result
        selected = emptySet()
        search = ""
    }
    fun open(profile: WorkspaceProfile) = runOperation {
        val path = withContext(Dispatchers.IO) { SftpWorkspace(profile).home() }
        refresh(profile, path)
        active = profile
    }

    LaunchedEffect(Unit) {
        runCatching { withContext(Dispatchers.IO) { store.list() } }
            .onSuccess { profiles = it }.onFailure { error = "Saved connections could not be decrypted." }
    }

    val downloadPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        val profile = active
        val batch = pendingDownload
        val path = directory
        pendingDownload = emptyList()
        if (tree != null && profile != null && batch.isNotEmpty()) runOperation {
            withContext(Dispatchers.IO) {
                context.contentResolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                val plan = WorkspacePlans.download(profile, path, batch.map { it.name }, tree)
                queue.write(plan)
                WorkspaceQueue.enqueue(context, plan.id)
            }
            selected = emptySet()
            queueOpen = true
        }
    }
    val uploadPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        val profile = active
        val path = directory
        if (profile != null && uris.isNotEmpty()) runOperation {
            withContext(Dispatchers.IO) {
                uris.distinct().forEach { context.contentResolver.takePersistableUriPermission(it, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                val plan = WorkspacePlans.upload(context, profile, path, uris, false)
                queue.write(plan)
                WorkspaceQueue.enqueue(context, plan.id)
            }
            queueOpen = true
        }
    }
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        val profile = active
        val path = directory
        if (tree != null && profile != null) runOperation {
            withContext(Dispatchers.IO) {
                context.contentResolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                val plan = WorkspacePlans.upload(context, profile, path, listOf(tree), true)
                queue.write(plan)
                WorkspaceQueue.enqueue(context, plan.id)
            }
            queueOpen = true
        }
    }

    Dialog(onDismissRequest = { if (!busy) onClose() },
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false, dismissOnBackPress = !busy)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Remote Workspace", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                    TextButton(enabled = !busy, onClick = { queueOpen = true }) { Text("Transfers") }
                    TextButton(enabled = !busy, onClick = onClose) { Text("Close") }
                }
                if (active == null) {
                    Text("Connect to your own server using SFTP. Verify its SSH host fingerprint with your provider before connecting.")
                    FilledTonalButton(enabled = !busy, onClick = { editing = null; editor = true }) { Text("Add server") }
                    LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(profiles, key = { it.id }) { profile ->
                            ElevatedCard(Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(12.dp)) {
                                    Text(profile.label, style = MaterialTheme.typography.titleMedium)
                                    Text("${profile.user}@${profile.host}:${profile.port}", style = MaterialTheme.typography.bodySmall)
                                    Row {
                                        TextButton(enabled = !busy, onClick = { open(profile) }) { Text("Connect") }
                                        TextButton(enabled = !busy, onClick = { editing = profile; editor = true }) { Text("Edit") }
                                        TextButton(enabled = !busy, onClick = { forget = profile }) { Text("Forget") }
                                    }
                                }
                            }
                        }
                    }
                } else {
                    val profile = requireNotNull(active)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(profile.label, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        TextButton(enabled = !busy, onClick = {
                            active = null; entries = emptyList(); selected = emptySet(); search = ""
                        }) { Text("Servers") }
                    }
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                        TextButton(enabled = !busy, onClick = { runOperation { refresh(profile, "/") } }) { Text("/") }
                        var breadcrumb = ""
                        for (segment in directory.split('/').filter { it.isNotEmpty() }) {
                            breadcrumb += "/$segment"
                            val destination = breadcrumb
                            Text("›")
                            TextButton(enabled = !busy, onClick = { runOperation { refresh(profile, destination) } }) { Text(segment) }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(enabled = !busy && directory != "/", onClick = { runOperation { refresh(profile, WorkspacePath.parent(directory)) } }) { Text("Up") }
                        TextButton(enabled = !busy, onClick = { runOperation { refresh(profile, directory) } }) { Text("Refresh") }
                        TextButton(enabled = !busy, onClick = { favoritesOpen = true }) { Text("Favorites") }
                        TextButton(enabled = !busy, onClick = {
                            runOperation {
                                active = withContext(Dispatchers.IO) { store.toggleFavorite(profile.id, directory) }
                                profiles = withContext(Dispatchers.IO) { store.list() }
                            }
                        }) { Text(if (directory in profile.favorites) "Unstar" else "Star") }
                        TextButton(enabled = !busy, onClick = { runOperation { refresh(profile, withContext(Dispatchers.IO) { SftpWorkspace(profile).home() }) } }) { Text("Home") }
                    }
                    OutlinedTextField(search, { search = it }, label = { Text("Search this folder") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { sort = when (sort) { "Name" -> "Size"; "Size" -> "Modified"; else -> "Name" } }) { Text("Sort: $sort") }
                        Checkbox(checked = showHidden, onCheckedChange = { showHidden = it })
                        Text("Hidden files")
                    }
                    val visible = entries.filter { (showHidden || !it.name.startsWith(".")) && it.name.contains(search, ignoreCase = true) }
                        .sortedWith(compareByDescending<WorkspaceEntry> { it.folder }.thenComparator { a, b ->
                            when (sort) {
                                "Size" -> b.size.compareTo(a.size)
                                "Modified" -> b.modified.compareTo(a.modified)
                                else -> a.name.compareTo(b.name, ignoreCase = true)
                            }
                        })
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${selected.size} selected · ${visible.size} shown", modifier = Modifier.weight(1f))
                        TextButton(enabled = !busy, onClick = {
                            selected = if (selected.isNotEmpty()) emptySet() else visible.filter { (it.regular || it.folder) && WorkspacePath.localName(it.name) }.map { it.name }.toSet()
                        }) { Text(if (selected.isEmpty()) "Select files" else "Clear") }
                    }
                    LazyColumn(Modifier.weight(1f)) {
                        items(visible, key = { it.name }) { entry ->
                            val safe = WorkspacePath.safeName(entry.name)
                            val canSelect = (entry.regular || entry.folder) && WorkspacePath.localName(entry.name)
                            Row(Modifier.fillMaxWidth().clickable(enabled = !busy && safe && (entry.folder || canSelect)) {
                                if (entry.folder) runOperation { refresh(profile, WorkspacePath.child(directory, entry.name)) }
                                else selected = if (entry.name in selected) selected - entry.name else selected + entry.name
                            }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                if (canSelect) Checkbox(checked = entry.name in selected, enabled = !busy, onCheckedChange = {
                                    selected = if (it) selected + entry.name else selected - entry.name
                                }) else Text(if (entry.folder) "DIR" else "—", modifier = Modifier.width(48.dp), style = MaterialTheme.typography.labelSmall)
                                Column(Modifier.weight(1f)) {
                                    Text(entry.name, style = MaterialTheme.typography.bodyLarge)
                                    Text(if (entry.folder) "Folder · ${entry.permissions}" else if (entry.regular) "${android.text.format.Formatter.formatFileSize(context, entry.size)} · ${entry.permissions}" else "Special file or symbolic link", style = MaterialTheme.typography.bodySmall)
                                    if (entry.modified > 0) Text(java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT).format(java.util.Date(entry.modified)), style = MaterialTheme.typography.labelSmall)
                                }
                                TextButton(enabled = !busy && safe && (entry.folder || entry.regular), onClick = {
                                    renameItem = entry; newName = entry.name; nameAction = "Rename"
                                }) { Text("Rename") }
                            }
                            HorizontalDivider()
                        }
                    }
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(enabled = !busy && selected.size == 1 && entries.any { it.name in selected && it.regular }, onClick = {
                            val file = entries.first { it.name in selected }
                            val path = WorkspacePath.child(directory, file.name)
                            runOperation {
                                val job = currentCoroutineContext()[Job]!!
                                val ext = file.name.substringAfterLast('.').lowercase()
                                if (ext in setOf("mp3", "m4a", "aac", "wav", "ogg", "flac", "mp4", "mkv", "webm", "mov", "3gp", "pdf")) {
                                    previewMedia = withContext(Dispatchers.IO) {
                                        WorkspaceFileOps(profile).stagePreview(path, context.cacheDir, ext,
                                            if (ext == "pdf") 32L * 1024 * 1024 else 128L * 1024 * 1024) { job.ensureActive() }
                                    }
                                    previewImage = null
                                    previewBytes = null
                                    previewPath = path
                                    return@runOperation
                                }
                                val image = ext in setOf("jpg", "jpeg", "png", "webp", "gif", "bmp")
                                val bytes = withContext(Dispatchers.IO) {
                                    WorkspaceFileOps(profile).readPreview(path,
                                        if (image) WorkspaceFileOps.IMAGE_LIMIT else WorkspaceFileOps.TEXT_LIMIT) { job.ensureActive() }
                                }
                                previewImage = if (image) withContext(Dispatchers.Default) {
                                    val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                                    android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                                    require(bounds.outWidth > 0 && bounds.outHeight > 0)
                                    var sample = 1
                                    while (bounds.outWidth / sample > 2048 || bounds.outHeight / sample > 2048) sample *= 2
                                    requireNotNull(android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size,
                                        android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }))
                                } else null
                                editedText = if (image) "" else requireNotNull(WorkspaceFileOps.decodeText(bytes)) { "Not UTF-8 text" }
                                previewBytes = bytes
                                previewPath = path
                            }
                        }) { Text("Preview / edit") }
                        for (action in listOf("Copy", "Move")) TextButton(enabled = !busy && selected.isNotEmpty(), onClick = {
                            managementNames = selected.toList()
                            managementTarget = WorkspacePath.parent(directory)
                            managementAction = action
                        }) { Text(action) }
                        TextButton(enabled = !busy && selected.isNotEmpty(), onClick = {
                            val names = selected.toList()
                            runOperation {
                                val job = currentCoroutineContext()[Job]!!
                                deletionPlan = withContext(Dispatchers.IO) { WorkspaceFileOps(profile).inspect(directory, names) { job.ensureActive() } }
                                managementNames = names
                                managementAction = "Delete"
                            }
                        }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
                    }
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        FilledTonalButton(enabled = !busy, onClick = { uploadPicker.launch(arrayOf("*/*")) }) { Text("Upload files") }
                        FilledTonalButton(enabled = !busy, onClick = { folderPicker.launch(null) }) { Text("Upload folder") }
                        FilledTonalButton(enabled = !busy, onClick = { newName = ""; renameItem = null; nameAction = "New folder" }) { Text("Folder") }
                        Button(enabled = !busy && selected.isNotEmpty(), onClick = {
                            pendingDownload = entries.filter { (it.regular || it.folder) && it.name in selected }
                            downloadPicker.launch(null)
                        }) { Text("Download") }
                    }
                }
                if (busy) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    TextButton(onClick = { runningJob?.cancel() }) { Text("Cancel operation") }
                }
                if (progressText.isNotEmpty()) Text(progressText)
                if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
            }
        }
    }
    managementAction?.let { action ->
        val deleting = action == "Delete"
        AlertDialog(onDismissRequest = { managementAction = null }, title = { Text("$action selected items") },
            text = { Column {
                Text("${managementNames.size} selected in $directory")
                if (deleting) {
                    Text("Permanently delete ${deletionPlan.size} files and folders, including their contents. This cannot be undone.")
                    Text(managementNames.take(8).joinToString(", "))
                } else OutlinedTextField(managementTarget, { managementTarget = it }, label = { Text("Existing destination folder") })
            } },
            confirmButton = { TextButton(enabled = deleting || runCatching { WorkspacePath.checked(managementTarget) }.isSuccess, onClick = {
                val profile = active ?: return@TextButton
                val parent = directory
                val names = managementNames
                val dest = managementTarget
                val plan = deletionPlan
                managementAction = null
                runOperation {
                    val job = currentCoroutineContext()[Job]!!
                    withContext(Dispatchers.IO) {
                        val ops = WorkspaceFileOps(profile)
                        when (action) {
                            "Delete" -> ops.deleteConfirmed(parent, names, plan) { job.ensureActive() }
                            "Move" -> ops.move(parent, names, dest) { job.ensureActive() }
                            "Copy" -> ops.copy(parent, names, dest, context.cacheDir) { job.ensureActive() }
                        }
                    }
                    refresh(profile, parent)
                }
            }) { Text(if (deleting) "Delete permanently" else action, color = if (deleting) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary) } },
            dismissButton = { TextButton(onClick = { managementAction = null }) { Text("Cancel") } })
    }
    previewPath?.let { path ->
        AlertDialog(onDismissRequest = { previewPath = null; previewBytes = null; previewImage = null; previewMedia = null; editedText = "" },
            title = { Text(path.substringAfterLast('/')) },
            text = {
                val image = previewImage
                val media = previewMedia
                if (media != null) WorkspaceMediaPreview(media)
                else if (image != null) Image(image.asImageBitmap(), contentDescription = "Remote image preview", modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp))
                else OutlinedTextField(editedText, { editedText = it }, modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp),
                    label = { Text("UTF-8 text") }, maxLines = 24)
            },
            confirmButton = {
                if (previewImage == null && previewMedia == null) TextButton(enabled = editedText.toByteArray().size <= WorkspaceFileOps.TEXT_LIMIT &&
                    previewBytes?.let { WorkspaceFileOps.decodeText(it) != editedText } == true,
                    onClick = { confirmEdit = true }) { Text("Save changes") }
            },
            dismissButton = { TextButton(onClick = { previewPath = null; previewBytes = null; previewImage = null; previewMedia = null; editedText = "" }) { Text("Close") } })
    }
    if (confirmEdit) AlertDialog(onDismissRequest = { confirmEdit = false }, title = { Text("Save remote text?") },
        text = { Text("TeleDrive checks whether the source has changed and keeps the original file as a sibling backup.") },
        confirmButton = { TextButton(onClick = {
            val profile = active ?: return@TextButton
            val path = previewPath ?: return@TextButton
            val bytes = previewBytes ?: return@TextButton
            val text = editedText
            confirmEdit = false
            previewPath = null; previewBytes = null; previewImage = null; previewMedia = null; editedText = ""
            runOperation {
                val job = currentCoroutineContext()[Job]!!
                val backup = withContext(Dispatchers.IO) { WorkspaceFileOps(profile).saveText(path, bytes, text) { job.ensureActive() } }
                refresh(profile, directory)
                progress.value = "Saved. Original retained: $backup"
            }
        }) { Text("Save") } },
        dismissButton = { TextButton(onClick = { confirmEdit = false }) { Text("Cancel") } })
    if (queueOpen) WorkspaceQueueDialog(queue) { queueOpen = false }
    if (favoritesOpen) {
        AlertDialog(onDismissRequest = { favoritesOpen = false }, title = { Text("Project favorites") },
            text = { LazyColumn { items(active?.favorites.orEmpty()) { path ->
                TextButton(onClick = {
                    favoritesOpen = false
                    active?.let { profile -> runOperation { refresh(profile, path) } }
                }) { Text(path) }
            } } },
            confirmButton = { TextButton(onClick = { favoritesOpen = false }) { Text("Close") } })
    }
    if (editor) WorkspaceProfileEditor(editing, onCancel = { editor = false }) { proposed ->
        editor = false
        runOperation {
            // Verify credentials and the independently supplied host key before saving.
            withContext(Dispatchers.IO) { SftpWorkspace(proposed).home(); store.save(proposed) }
            profiles = withContext(Dispatchers.IO) { store.list() }
            progress.value = "Connection verified and saved."
        }
    }
    forget?.let { profile ->
        AlertDialog(onDismissRequest = { forget = null }, title = { Text("Forget server?") },
            text = { Text("Remove the locally stored connection and credentials for ${profile.label}. No remote files will be changed.") },
            confirmButton = { TextButton(onClick = {
                forget = null
                runOperation { withContext(Dispatchers.IO) { store.remove(profile.id) }; profiles = withContext(Dispatchers.IO) { store.list() } }
            }) { Text("Forget") } },
            dismissButton = { TextButton(onClick = { forget = null }) { Text("Cancel") } })
    }
    nameAction?.let { action ->
        AlertDialog(onDismissRequest = { nameAction = null }, title = { Text(action) },
            text = { OutlinedTextField(newName, { newName = it }, label = { Text("Name") }, singleLine = true) },
            confirmButton = { TextButton(enabled = WorkspacePath.safeName(newName), onClick = {
                val profile = active ?: return@TextButton
                val path = directory
                val name = newName
                val item = renameItem
                nameAction = null
                runOperation {
                    withContext(Dispatchers.IO) {
                        val client = SftpWorkspace(profile)
                        if (item == null) client.mkdir(WorkspacePath.child(path, name))
                        else client.rename(WorkspacePath.child(path, item.name), WorkspacePath.child(path, name))
                    }
                    refresh(profile, path)
                }
            }) { Text("Confirm") } },
            dismissButton = { TextButton(onClick = { nameAction = null }) { Text("Cancel") } })
    }
}

@Composable
private fun WorkspaceProfileEditor(initial: WorkspaceProfile?, onCancel: () -> Unit, onSave: (WorkspaceProfile) -> Unit) {
    var label by remember { mutableStateOf(initial?.label.orEmpty()) }
    var host by remember { mutableStateOf(initial?.host.orEmpty()) }
    var port by remember { mutableStateOf(initial?.port?.toString() ?: "22") }
    var user by remember { mutableStateOf(initial?.user.orEmpty()) }
    var fingerprint by remember { mutableStateOf(initial?.fingerprint.orEmpty()) }
    var keyAuth by remember { mutableStateOf(!initial?.privateKey.isNullOrEmpty()) }
    var password by remember { mutableStateOf("") }
    var key by remember { mutableStateOf("") }
    var passphrase by remember { mutableStateOf("") }
    val sameIdentity = initial != null && initial.host == host.trim() && initial.port == port.toIntOrNull() &&
        initial.user == user.trim() && initial.fingerprint == fingerprint.trim()
    val proposed = WorkspaceProfile(
        id = initial?.id ?: remember { UUID.randomUUID().toString() },
        label = label.trim(), host = host.trim(), port = port.toIntOrNull() ?: 0, user = user.trim(),
        fingerprint = fingerprint.trim(),
        password = if (keyAuth) "" else password.ifEmpty { if (sameIdentity) initial?.password.orEmpty() else "" },
        privateKey = if (keyAuth) key.ifBlank { if (sameIdentity) initial?.privateKey.orEmpty() else "" } else "",
        keyPassphrase = if (keyAuth) if (key.isBlank() && sameIdentity) passphrase.ifEmpty { initial?.keyPassphrase.orEmpty() } else passphrase else "",
        favorites = if (sameIdentity) initial?.favorites.orEmpty() else emptyList()
    )
    AlertDialog(onDismissRequest = onCancel, title = { Text(if (initial == null) "Add server" else "Edit server") },
        text = {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                item { OutlinedTextField(label, { label = it }, label = { Text("Name") }, singleLine = true) }
                item { OutlinedTextField(host, { host = it }, label = { Text("Hostname or IP") }, singleLine = true) }
                item { OutlinedTextField(port, { port = it }, label = { Text("SSH port") }, singleLine = true) }
                item { OutlinedTextField(user, { user = it }, label = { Text("Username") }, singleLine = true) }
                item { OutlinedTextField(fingerprint, { fingerprint = it }, label = { Text("Trusted SHA256 host fingerprint") }, singleLine = true) }
                item { Text("Obtain the fingerprint through your VPS provider or another trusted existing SSH connection. A changed key blocks the connection.") }
                item { Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(!keyAuth, onClick = { keyAuth = false }); Text("Password")
                    RadioButton(keyAuth, onClick = { keyAuth = true }); Text("SSH key")
                } }
                if (keyAuth) {
                    item { OutlinedTextField(key, { key = it }, label = { Text("Private key (PEM/OpenSSH)") }, visualTransformation = PasswordVisualTransformation()) }
                    item { OutlinedTextField(passphrase, { passphrase = it }, label = { Text("Key passphrase") }, visualTransformation = PasswordVisualTransformation()) }
                } else item { OutlinedTextField(password, { password = it }, label = { Text("Password") }, visualTransformation = PasswordVisualTransformation()) }
                if (initial != null) item { Text("Leave credentials blank to retain them only for the same verified server and username. For a new endpoint or host key, enter the credentials again.") }
            }
        }, confirmButton = { TextButton(enabled = proposed.valid(), onClick = { onSave(proposed) }) { Text("Test and save") } },
        dismissButton = { TextButton(onClick = onCancel) { Text("Cancel") } })
}
