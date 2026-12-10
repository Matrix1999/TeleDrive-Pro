package com.drdisagree.teledrive.presentation.remote

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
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
    val browser = remember { WorkspaceBrowser() }
    DisposableEffect(browser) { onDispose { browser.close() } }
    val queue = remember(context, cipher) { WorkspaceQueue(context.applicationContext, cipher) }
    val receiveStore = remember(context, cipher) { SftpReceiveStore(context.applicationContext, cipher) }
    var receiveGrant by remember { mutableStateOf<SftpReceiveGrant?>(null) }
    var receiveStatus by remember { mutableStateOf("") }
    var requestRootConfirm by remember { mutableStateOf<Pair<WorkspaceProfile, String>?>(null) }
    var requestRootsOpen by remember { mutableStateOf(false) }
    var archiveRequest by remember { mutableStateOf<WorkspaceArchiveRequest?>(null) }
    var archiveChoosing by remember { mutableStateOf(false) }
    var receiveSource by remember { mutableStateOf<Pair<WorkspaceProfile, String>?>(null) }
    var receiveConfirm by remember { mutableStateOf<Triple<WorkspaceProfile, String, android.net.Uri>?>(null) }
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
    var searchOpen by remember { mutableStateOf(false) }
    var showHidden by remember { mutableStateOf(true) }
    var sort by remember { mutableStateOf("Name") }
    var filter by remember { mutableStateOf("All items") }
    var gridView by remember { mutableStateOf(false) }
    var selecting by remember { mutableStateOf(false) }
    var workspaceMenu by remember { mutableStateOf(false) }
    var sortMenu by remember { mutableStateOf(false) }
    var filterMenu by remember { mutableStateOf(false) }
    var uploadMenu by remember { mutableStateOf(false) }
    var selectionMenu by remember { mutableStateOf(false) }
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
    fun showDirectory(path: String, result: List<WorkspaceEntry>) {
        directory = path
        entries = result
        selected = emptySet()
        selecting = false
        search = ""
    }
    suspend fun refresh(profile: WorkspaceProfile, path: String) {
        val result = withContext(Dispatchers.IO) { browser.list(profile, path) }
        showDirectory(path, result)
    }
    suspend fun showHome(profile: WorkspaceProfile) {
        val (path, result) = withContext(Dispatchers.IO) { browser.home(profile) }
        showDirectory(path, result)
    }
    fun open(profile: WorkspaceProfile) = runOperation {
        showHome(profile)
        active = profile
    }

    LaunchedEffect(Unit) {
        receiveGrant = withContext(Dispatchers.IO) { receiveStore.grant() }
        runCatching { withContext(Dispatchers.IO) { store.list() } }
            .onSuccess { profiles = it }.onFailure { error = "Saved connections could not be decrypted." }
    }

    LaunchedEffect(receiveGrant?.id) {
        if (receiveGrant != null) while (true) {
            receiveStatus = withContext(Dispatchers.IO) { receiveStore.status() }
            delay(2000L)
        } else receiveStatus = ""
    }

    fun saveArchive(request: WorkspaceArchiveRequest, tree: android.net.Uri) = runOperation {
        val job = currentCoroutineContext()[Job]!!
        val resolver = context.contentResolver
        val result = withContext(Dispatchers.IO) {
            val name = "${request.name}.${request.format.extension}"
            require(WorkspacePath.localName(name))
            require(resolver.persistedUriPermissions.any { it.uri == tree && it.isReadPermission && it.isWritePermission })
            val target = requireNotNull(androidx.documentfile.provider.DocumentFile.fromTreeUri(context, tree))
            require(target.isDirectory && target.canWrite() && target.findFile(name) == null) { "Destination already exists or cannot be written" }
            val stage = java.io.File.createTempFile("workspace-archive-", ".part", context.cacheDir)
            var temp: androidx.documentfile.provider.DocumentFile? = null
            var published = false
            try {
                progress.value = "Preparing archive…"
                var lastUpdate = 0L
                WorkspaceFileOps(request.profile).archive(request.parent, request.name, request.format, stage,
                    { job.ensureActive() }) { done, total ->
                    val now = android.os.SystemClock.elapsedRealtime()
                    if (now - lastUpdate >= 500 || done == total) {
                        lastUpdate = now
                        progress.value = "Compressing · ${android.text.format.Formatter.formatFileSize(context, done)} / ${android.text.format.Formatter.formatFileSize(context, total)}"
                    }
                }
                job.ensureActive()
                require(resolver.persistedUriPermissions.any { it.uri == tree && it.isReadPermission && it.isWritePermission })
                progress.value = "Saving and verifying archive…"
                val partialName = "TeleDrive-${UUID.randomUUID()}.partial"
                val partial = requireNotNull(target.createFile("application/octet-stream", partialName))
                temp = partial
                require(partial.name == partialName)
                requireNotNull(resolver.openOutputStream(partial.uri, "w")).use { out ->
                    stage.inputStream().use { input -> workspaceCopy(input, out, { job.ensureActive() }) }
                }
                require(partial.length() == stage.length())
                requireNotNull(resolver.openInputStream(partial.uri)).use { input ->
                    stage.inputStream().use { local -> workspacePrefix(input, local, stage.length(), { job.ensureActive() }) }
                }
                job.ensureActive()
                require(resolver.persistedUriPermissions.any { it.uri == tree && it.isReadPermission && it.isWritePermission })
                require(target.findFile(name) == null)
                require(partial.renameTo(name))
                published = true
                require(partial.name == name)
                "$name · ${android.text.format.Formatter.formatFileSize(context, stage.length())}"
            } finally {
                stage.delete()
                if (!published) runCatching { temp?.delete() }
            }
        }
        progress.value = "Saved: $result"
    }
    val archivePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        val request = archiveRequest
        archiveRequest = null
        archiveChoosing = false
        if (tree != null && request != null) {
            if (runCatching { context.contentResolver.takePersistableUriPermission(tree,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }.isSuccess) {
                saveArchive(request, tree)
            } else error = "Could not authorize the destination folder."
        }
    }
    val receivePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        val source = receiveSource
        receiveSource = null
        if (tree != null && source != null) {
            if (runCatching { context.contentResolver.takePersistableUriPermission(tree,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }.isSuccess) {
                receiveConfirm = Triple(source.first, source.second, tree)
            } else error = "Could not authorize the destination folder."
        }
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
            selecting = false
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

    fun previewFile(profile: WorkspaceProfile, file: WorkspaceEntry) {
        if (!file.regular || !WorkspacePath.safeName(file.name)) return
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
    }
    fun requestDownload(batch: List<WorkspaceEntry>) {
        if (busy || batch.isEmpty()) return
        pendingDownload = batch.filter { (it.regular || it.folder) && WorkspacePath.localName(it.name) }
        if (pendingDownload.isNotEmpty()) downloadPicker.launch(null)
    }
    fun requestManagement(profile: WorkspaceProfile, action: String, names: List<String>) {
        if (busy || names.isEmpty()) return
        if (action == "ZIP to phone" || action == "7z to phone") {
            val name = names.singleOrNull() ?: return
            if (entries.none { it.name == name && it.folder } || !WorkspacePath.localName(name)) return
            archiveRequest = WorkspaceArchiveRequest(profile, directory, name,
                if (action == "ZIP to phone") WorkspaceArchiveFormat.ZIP else WorkspaceArchiveFormat.SEVEN_Z)
            return
        }
        if (action == "Delete") {
            runOperation {
                val job = currentCoroutineContext()[Job]!!
                deletionPlan = withContext(Dispatchers.IO) {
                    WorkspaceFileOps(profile).inspect(directory, names) { job.ensureActive() }
                }
                managementNames = names
                managementAction = action
            }
        } else {
            managementNames = names
            managementTarget = WorkspacePath.parent(directory)
            managementAction = action
        }
    }
    fun servers() {
        browser.disconnect()
        searchOpen = false
        active = null
        entries = emptyList()
        selected = emptySet()
        selecting = false
        search = ""
        error = ""
    }
    fun goBack() {
        if (busy) return
        val profile = active
        when {
            selecting -> { selecting = false; selected = emptySet() }
            profile == null -> onClose()
            directory != "/" -> runOperation { refresh(profile, WorkspacePath.parent(directory)) }
            else -> servers()
        }
    }

    Dialog(onDismissRequest = ::goBack,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false, dismissOnBackPress = !busy)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                val profile = active
                Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 1.dp) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        IconButton(enabled = !busy, onClick = ::goBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back")
                        }
                        Column(Modifier.weight(1f)) {
                            Text(if (selecting) "${selected.size} selected" else "Remote Workspace",
                                style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (profile != null) Row(verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Icon(Icons.Filled.Lock, null, Modifier.size(13.dp), tint = MaterialTheme.colorScheme.primary)
                                Text("SFTP · ${profile.label}", style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        if (profile != null) IconButton(enabled = !busy,
                            onClick = { searchOpen = !searchOpen; if (!searchOpen) { search = ""; selected = emptySet() } }) {
                            Icon(if (searchOpen) Icons.Filled.Close else Icons.Filled.Search, if (searchOpen) "Close search" else "Search")
                        }
                        if (profile != null) IconButton(enabled = !busy,
                            onClick = { runOperation { refresh(profile, directory) } }) { Icon(Icons.Filled.Refresh, "Refresh") }
                        if (profile == null) IconButton(enabled = !busy, onClick = { queueOpen = true }) {
                            Icon(Icons.Filled.SwapVert, "Transfers")
                        }
                        Box {
                            IconButton(enabled = !busy, onClick = { workspaceMenu = true }) {
                                Icon(Icons.Filled.MoreVert, "Workspace options")
                            }
                            DropdownMenu(expanded = workspaceMenu, onDismissRequest = { workspaceMenu = false }) {
                                if (receiveGrant != null) {
                                    if (profile != null && receiveGrant?.profileId == profile.id &&
                                        receiveGrant?.identity == profile.identity() && directory != "/" &&
                                        directory !in receiveGrant?.requestRoots.orEmpty()) {
                                        DropdownMenuItem(text = { Text("Allow direct requests from this folder") }, onClick = {
                                            workspaceMenu = false
                                            requestRootConfirm = profile to directory
                                        })
                                    }
                                    DropdownMenuItem(text = { Text("Direct request folders") }, onClick = {
                                        workspaceMenu = false; requestRootsOpen = true
                                    })
                                    DropdownMenuItem(text = { Text("Check Auto Receive now") }, onClick = {
                                        workspaceMenu = false; SftpReceiveSchedule.checkNow(context); progress.value = "Auto Receive check queued"
                                    })
                                    DropdownMenuItem(text = { Text("Disable SFTP Auto Receive") }, onClick = {
                                        workspaceMenu = false
                                        runOperation {
                                            withContext(Dispatchers.IO) { SftpReceiveSchedule.revoke(context, receiveStore, queue) }
                                            receiveGrant = null
                                            progress.value = "Auto Receive disabled"
                                        }
                                    })
                                } else if (profile != null && directory != "/") {
                                    DropdownMenuItem(text = { Text("Auto Receive from this folder") }, onClick = {
                                        workspaceMenu = false
                                        receiveSource = profile to directory
                                        receivePicker.launch(null)
                                    })
                                }
                                if (profile != null) {
                                    DropdownMenuItem(text = { Text("Transfers") }, onClick = { workspaceMenu = false; queueOpen = true })
                                    DropdownMenuItem(text = { Text("Servers") }, onClick = { workspaceMenu = false; servers() })
                                    DropdownMenuItem(text = { Text("Project favorites") }, onClick = { workspaceMenu = false; favoritesOpen = true })
                                    DropdownMenuItem(text = { Text(if (directory in profile.favorites) "Remove from favorites" else "Add to favorites") },
                                        onClick = {
                                            workspaceMenu = false
                                            runOperation {
                                                active = withContext(Dispatchers.IO) { store.toggleFavorite(profile.id, directory) }
                                                profiles = withContext(Dispatchers.IO) { store.list() }
                                            }
                                        })
                                    DropdownMenuItem(text = { Text("Server home") }, onClick = {
                                        workspaceMenu = false
                                        runOperation { showHome(profile) }
                                    })
                                }
                                DropdownMenuItem(text = { Text("Close workspace") }, onClick = { workspaceMenu = false; onClose() })
                            }
                        }
                    }
                }
                if (profile == null) {
                    Column(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Servers", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp))
                        Text("Connect to your own server over SFTP using a verified SSH fingerprint.",
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Button(enabled = !busy, onClick = { editing = null; editor = true }) {
                            Icon(Icons.Filled.Add, null); Spacer(Modifier.width(6.dp)); Text("Add server")
                        }
                        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(profiles, key = { it.id }) { saved ->
                                Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surfaceContainer,
                                    modifier = Modifier.fillMaxWidth()) {
                                    Column(Modifier.padding(12.dp)) {
                                        Text(saved.label, style = MaterialTheme.typography.titleMedium)
                                        Text("${saved.user}@${saved.host}:${saved.port}", style = MaterialTheme.typography.bodySmall)
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Button(enabled = !busy, onClick = { open(saved) }) { Text("Connect") }
                                            TextButton(enabled = !busy, onClick = { editing = saved; editor = true }) { Text("Edit") }
                                            TextButton(enabled = !busy, onClick = { forget = saved }) { Text("Forget") }
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilledTonalIconButton(enabled = !busy && directory != "/", onClick = {
                                runOperation { refresh(profile, WorkspacePath.parent(directory)) }
                            }) { Icon(Icons.Filled.ArrowUpward, "Parent folder") }
                            val breadcrumbScroll = rememberScrollState()
                            LaunchedEffect(directory) { breadcrumbScroll.animateScrollTo(breadcrumbScroll.maxValue) }
                            Surface(Modifier.weight(1f), shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceContainer) {
                                Row(Modifier.horizontalScroll(breadcrumbScroll).padding(horizontal = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    TextButton(enabled = !busy, onClick = { runOperation { refresh(profile, "/") } }) { Text("/") }
                                    var breadcrumb = ""
                                    for (segment in directory.split('/').filter { it.isNotEmpty() }) {
                                        breadcrumb += "/$segment"
                                        val destination = breadcrumb
                                        Text("›", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        TextButton(enabled = !busy, onClick = { runOperation { refresh(profile, destination) } }) {
                                            Text(segment, maxLines = 1)
                                        }
                                    }
                                }
                            }
                        }
                        if (searchOpen) OutlinedTextField(search, { search = it; selected = emptySet() },
                            placeholder = { Text("Search files and folders", maxLines = 1) },
                            leadingIcon = { Icon(Icons.Filled.Search, null) },
                            trailingIcon = { if (search.isNotEmpty()) IconButton(onClick = { search = ""; selected = emptySet() }) {
                                Icon(Icons.Filled.Close, "Clear search")
                            } },
                            singleLine = true, shape = RoundedCornerShape(16.dp),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            modifier = Modifier.fillMaxWidth())
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Box {
                                TextButton(onClick = { sortMenu = true }) {
                                    Icon(Icons.Filled.Sort, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(3.dp)); Text(sort, maxLines = 1)
                                }
                                DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                                    listOf("Name", "Size", "Modified").forEach { choice ->
                                        DropdownMenuItem(text = { Text(choice) }, onClick = { sort = choice; sortMenu = false })
                                    }
                                }
                            }
                            Box {
                                TextButton(onClick = { filterMenu = true }) {
                                    Icon(Icons.Filled.FilterList, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(3.dp)); Text(filter, maxLines = 1)
                                }
                                DropdownMenu(expanded = filterMenu, onDismissRequest = { filterMenu = false }) {
                                    listOf("All items", "Folders", "Files").forEach { choice ->
                                        DropdownMenuItem(text = { Text(choice) }, onClick = {
                                            filter = choice; selected = emptySet(); filterMenu = false
                                        })
                                    }
                                    HorizontalDivider()
                                    DropdownMenuItem(text = { Text(if (showHidden) "Hide hidden files" else "Show hidden files") },
                                        onClick = { showHidden = !showHidden; selected = emptySet(); filterMenu = false })
                                }
                            }
                            Spacer(Modifier.weight(1f))
                            IconButton(onClick = { gridView = !gridView }) {
                                Icon(if (gridView) Icons.Filled.ViewList else Icons.Filled.GridView,
                                    if (gridView) "List view" else "Grid view")
                            }
                        }
                    }
                    val visible = remember(entries, showHidden, search, sort, filter) {
                        entries.filter {
                            (showHidden || !it.name.startsWith(".")) && it.name.contains(search, ignoreCase = true) &&
                                when (filter) { "Folders" -> it.folder; "Files" -> it.regular; else -> true }
                        }.sortedWith(Comparator { a, b ->
                            val order = when (sort) {
                                "Size" -> b.size.compareTo(a.size)
                                "Modified" -> b.modified.compareTo(a.modified)
                                else -> a.name.compareTo(b.name, ignoreCase = true)
                            }
                            if (order == 0) a.name.compareTo(b.name) else order
                        })
                    }
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text("${visible.size} items", style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                        if (selecting) TextButton(enabled = !busy, onClick = {
                            selected = if (selected.isNotEmpty()) emptySet() else visible.filter {
                                (it.regular || it.folder) && WorkspacePath.localName(it.name)
                            }.map { it.name }.toSet()
                        }) { Text(if (selected.isEmpty()) "Select all" else "Clear") }
                        else Text(if (showHidden) "Hidden files shown" else "Hidden files hidden",
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    // One bounded scrolling surface takes all remaining height. No nested vertical scroll.
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        if (visible.isEmpty() && !busy) {
                            Column(Modifier.align(Alignment.Center).padding(20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(Icons.Filled.FolderOpen, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
                                Text(if (entries.isEmpty()) "Empty folder" else "No matching items",
                                    style = MaterialTheme.typography.titleMedium)
                            }
                        }
                        key(profile.id, directory, gridView) {
                            LazyVerticalGrid(columns = GridCells.Fixed(if (gridView) 2 else 1),
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(horizontal = if (gridView) 12.dp else 4.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(if (gridView) 6.dp else 0.dp)) {
                                gridItems(visible, key = { it.name }) { entry ->
                                    val safe = WorkspacePath.safeName(entry.name)
                                    val canSelect = (entry.regular || entry.folder) && WorkspacePath.localName(entry.name)
                                    fun toggle() {
                                        if (!canSelect || busy) return
                                        selecting = true
                                        selected = if (entry.name in selected) selected - entry.name else selected + entry.name
                                    }
                                    WorkspaceFileTile(entry = entry, grid = gridView, selecting = selecting,
                                        selected = entry.name in selected, enabled = !busy,
                                        canSelect = canSelect, canOpen = safe && entry.folder,
                                        onClick = {
                                            if (selecting) toggle()
                                            else if (safe && entry.folder) runOperation { refresh(profile, WorkspacePath.child(directory, entry.name)) }
                                            else if (canSelect) toggle()
                                        }, onSelect = ::toggle,
                                        onDownload = { requestDownload(listOf(entry)) },
                                        onPreview = { previewFile(profile, entry) },
                                        onRename = { renameItem = entry; newName = entry.name; nameAction = "Rename" },
                                        onManage = { action -> requestManagement(profile, action, listOf(entry.name)) })
                                }
                            }
                        }
                    }
                    if (busy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    Surface(color = MaterialTheme.colorScheme.surfaceContainer, tonalElevation = 3.dp,
                        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (busy) {
                                Text("Working…", modifier = Modifier.weight(1f).padding(start = 8.dp))
                                TextButton(onClick = { runningJob?.cancel() }) { Text("Cancel") }
                            } else if (selecting) {
                                TextButton(onClick = { selecting = false; selected = emptySet() }, modifier = Modifier.weight(1f)) { Text("Cancel") }
                                Button(enabled = selected.isNotEmpty(), onClick = {
                                    requestDownload(entries.filter { it.name in selected })
                                }, modifier = Modifier.weight(1.5f), contentPadding = PaddingValues(horizontal = 6.dp, vertical = 10.dp)) {
                                    Icon(Icons.Filled.Download, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp)); Text("Download", maxLines = 1)
                                }
                                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                                    TextButton(enabled = selected.isNotEmpty(), onClick = { selectionMenu = true }) { Text("More") }
                                    DropdownMenu(expanded = selectionMenu, onDismissRequest = { selectionMenu = false }) {
                                        val single = entries.singleOrNull { it.name in selected }
                                        if (single?.regular == true) DropdownMenuItem(text = { Text("Preview / edit") }, onClick = {
                                            selectionMenu = false; previewFile(profile, single)
                                        })
                                        listOf("Copy", "Move", "Delete").forEach { action ->
                                            DropdownMenuItem(text = { Text(action, color = if (action == "Delete")
                                                MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface) }, onClick = {
                                                selectionMenu = false; requestManagement(profile, action, selected.toList())
                                            })
                                        }
                                    }
                                }
                            } else {
                                TextButton(modifier = Modifier.weight(1f), onClick = { newName = ""; renameItem = null; nameAction = "New folder" }) {
                                    Icon(Icons.Filled.CreateNewFolder, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(3.dp)); Text("Create", maxLines = 1)
                                }
                                Box(Modifier.weight(1.35f), contentAlignment = Alignment.Center) {
                                    Button(onClick = { uploadMenu = true }, modifier = Modifier.fillMaxWidth(),
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp)) {
                                        Icon(Icons.Filled.CloudUpload, null, Modifier.size(20.dp))
                                        Spacer(Modifier.width(5.dp)); Text("Upload", maxLines = 1)
                                    }
                                    DropdownMenu(expanded = uploadMenu, onDismissRequest = { uploadMenu = false }) {
                                        DropdownMenuItem(text = { Text("Upload files") }, onClick = { uploadMenu = false; uploadPicker.launch(arrayOf("*/*")) })
                                        DropdownMenuItem(text = { Text("Upload folder") }, onClick = { uploadMenu = false; folderPicker.launch(null) })
                                    }
                                }
                                TextButton(modifier = Modifier.weight(1f), onClick = { selecting = true }) {
                                    Icon(Icons.Filled.CheckBox, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(3.dp)); Text("Select", maxLines = 1)
                                }
                            }
                        }
                    }
                }
                if (profile == null && busy) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    TextButton(onClick = { runningJob?.cancel() }) { Text("Cancel operation") }
                }
                if (receiveGrant != null) {
                    Surface(color = MaterialTheme.colorScheme.secondaryContainer) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Auto Receive · ${receiveGrant?.source.orEmpty()}", style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(receiveStatus, style = MaterialTheme.typography.bodySmall,
                                    maxLines = 3, overflow = TextOverflow.Ellipsis)
                            }
                            TextButton(onClick = { SftpReceiveSchedule.checkNow(context) }) { Text("Check") }
                        }
                    }
                }
                if (progressText.isNotEmpty()) Text(progressText, style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp), maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
            }
        }
    }
    if (requestRootsOpen) AlertDialog(onDismissRequest = { requestRootsOpen = false },
        title = { Text("Direct request folders") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Only these folders can supply files referenced by remote requests. No file copies are needed on the VPS. Disable Auto Receive to revoke all access.")
                val roots = receiveGrant?.requestRoots.orEmpty()
                if (roots.isEmpty()) Text("No direct request folders approved.")
                else roots.forEach { Text(it) }
            }
        }, confirmButton = { TextButton(onClick = { requestRootsOpen = false }) { Text("Close") } })
    requestRootConfirm?.let { (profile, root) ->
        AlertDialog(onDismissRequest = { requestRootConfirm = null },
            title = { Text("Allow direct file requests?") },
            text = { Text("Allow requests for regular files in $root and its subfolders on ${profile.label}, up to 2 GiB, to your already authorized phone folder. No new phone permission or per-file confirmation is needed. Files are read from their original paths, never executed or deleted. Only approve a folder containing files you intend to receive.") },
            confirmButton = { TextButton(onClick = {
                requestRootConfirm = null
                runOperation {
                    withContext(Dispatchers.IO) { receiveStore.addRequestRoot(profile, root) }
                    receiveGrant = withContext(Dispatchers.IO) { receiveStore.grant() }
                    SftpReceiveSchedule.checkNow(context)
                    progress.value = "Direct request folder approved"
                }
            }) { Text("Allow folder") } },
            dismissButton = { TextButton(onClick = { requestRootConfirm = null }) { Text("Cancel") } })
    }
    archiveRequest?.let { request ->
        if (!archiveChoosing) AlertDialog(onDismissRequest = { archiveRequest = null },
            title = { Text("Compress to .${request.format.extension}") },
            text = { Text("Create ${request.name}.${request.format.extension} on your phone. Files are streamed from the VPS and compressed locally. Original files stay unchanged. Keep this workspace open until it finishes.") },
            confirmButton = {
                val grant = receiveGrant
                if (grant != null && grant.profileId == request.profile.id && grant.identity == request.profile.identity()) {
                    TextButton(onClick = {
                        archiveRequest = null
                        saveArchive(request, android.net.Uri.parse(grant.tree))
                    }) { Text("Save to Auto Receive folder") }
                }
                TextButton(onClick = { archiveChoosing = true; archivePicker.launch(null) }) { Text("Choose folder") }
            },
            dismissButton = { TextButton(onClick = { archiveRequest = null }) { Text("Cancel") } })
    }
    receiveConfirm?.let { (profile, source, tree) ->
        AlertDialog(onDismissRequest = { receiveConfirm = null },
            title = { Text("Enable SFTP Auto Receive?") },
            text = { Text("Server: ${profile.label}\nOutgoing folder: $source\n\nExisting and new regular files in this dedicated remote folder will be received into the phone folder you selected. Hidden files, subfolders and files over 2 GiB are skipped. Large files require sufficient free phone storage. Nothing is deleted on the VPS or executed on the phone. Android controls background timing. Disable this authorization from the workspace menu at any time.") },
            confirmButton = { TextButton(onClick = {
                receiveConfirm = null
                runOperation {
                    withContext(Dispatchers.IO) {
                        receiveStore.enable(profile, source, tree)
                        SftpReceiveSchedule.update(context, true)
                        SftpReceiveSchedule.checkNow(context)
                    }
                    receiveGrant = withContext(Dispatchers.IO) { receiveStore.grant() }
                    progress.value = "Auto Receive enabled"
                }
            }) { Text("Enable") } },
            dismissButton = { TextButton(onClick = { receiveConfirm = null }) { Text("Cancel") } })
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun WorkspaceFileTile(entry: WorkspaceEntry, grid: Boolean, selecting: Boolean,
    selected: Boolean, enabled: Boolean, canSelect: Boolean, canOpen: Boolean,
    onClick: () -> Unit, onSelect: () -> Unit, onDownload: () -> Unit,
    onPreview: () -> Unit, onRename: () -> Unit, onManage: (String) -> Unit) {
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    val supported = (entry.folder || entry.regular) && WorkspacePath.safeName(entry.name)
    val sizeText = remember(entry, context) {
        if (entry.folder) "" else if (entry.size < 1000L) "${entry.size} bytes"
        else android.text.format.Formatter.formatFileSize(context, entry.size)
    }
    val dateText = remember(entry.modified) {
        if (entry.modified > 0) java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT)
            .format(java.util.Date(entry.modified)) else ""
    }
    val details = listOf(sizeText, entry.permissions, dateText).filter { it.isNotBlank() }.joinToString(" · ")
    Surface(shape = RoundedCornerShape(if (grid || selected) 12.dp else 0.dp),
        color = if (selected) MaterialTheme.colorScheme.secondaryContainer else if (grid)
            MaterialTheme.colorScheme.surfaceContainerLow else MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth().combinedClickable(enabled = enabled && (if (selecting) canSelect else canOpen || canSelect),
            onClick = onClick, onLongClick = if (canSelect) onSelect else null)) {
        Column(Modifier.padding(start = 12.dp, top = if (grid) 4.dp else 0.dp, bottom = if (grid) 4.dp else 0.dp, end = 2.dp)) {
            Row(Modifier.fillMaxWidth().heightIn(min = if (grid) 50.dp else 62.dp), verticalAlignment = Alignment.CenterVertically) {
                if (selecting && canSelect) Checkbox(checked = selected, onCheckedChange = { onSelect() }, enabled = enabled)
                else Icon(if (entry.folder) Icons.Filled.Folder else Icons.Filled.InsertDriveFile, null,
                    Modifier.size(32.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f))
                if (!grid) {
                    Column(Modifier.weight(1f).padding(start = 12.dp, end = 6.dp)) {
                        Text(entry.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(entry.permissions, style = MaterialTheme.typography.bodySmall,
                            fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Column(Modifier.widthIn(max = 130.dp), horizontalAlignment = Alignment.End) {
                        if (sizeText.isNotBlank()) Text(sizeText, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                        if (dateText.isNotBlank()) Text(dateText, style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                } else Spacer(Modifier.weight(1f))
                Box {
                    IconButton(enabled = enabled && supported, onClick = { menu = true },
                        modifier = Modifier.width(if (grid) 48.dp else 36.dp)) {
                        Icon(Icons.Filled.MoreVert, "Actions for ${entry.name}", Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        if (canSelect) DropdownMenuItem(text = { Text("Download") }, onClick = { menu = false; onDownload() })
                        if (entry.folder && canSelect) {
                            DropdownMenuItem(text = { Text("ZIP to phone") }, onClick = { menu = false; onManage("ZIP to phone") })
                            DropdownMenuItem(text = { Text("7z to phone") }, onClick = { menu = false; onManage("7z to phone") })
                        }
                        if (entry.regular) DropdownMenuItem(text = { Text("Preview / edit") }, onClick = { menu = false; onPreview() })
                        DropdownMenuItem(text = { Text("Rename") }, onClick = { menu = false; onRename() })
                        if (canSelect) {
                            listOf("Copy", "Move", "Delete").forEach { action ->
                                DropdownMenuItem(text = { Text(action, color = if (action == "Delete")
                                    MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface) },
                                    onClick = { menu = false; onManage(action) })
                            }
                            DropdownMenuItem(text = { Text("Select") }, onClick = { menu = false; onSelect() })
                        }
                    }
                }
            }
            if (grid) Column(Modifier.fillMaxWidth().padding(end = 8.dp, bottom = 6.dp)) {
                Text(entry.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(details, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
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

private data class WorkspaceArchiveRequest(val profile: WorkspaceProfile, val parent: String,
    val name: String, val format: WorkspaceArchiveFormat)
