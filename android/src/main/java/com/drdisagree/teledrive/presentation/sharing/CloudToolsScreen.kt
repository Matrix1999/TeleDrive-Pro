package com.drdisagree.teledrive.presentation.sharing

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import com.drdisagree.teledrive.core.common.AppResult
import com.drdisagree.teledrive.core.crypto.*
import com.drdisagree.teledrive.core.media.MediaPart
import com.drdisagree.teledrive.core.media.TelegramDataSourceFactory
import com.drdisagree.teledrive.core.sharing.CloudToolsManifest
import com.drdisagree.teledrive.core.sharing.CloudToolsStore
import com.drdisagree.teledrive.core.telegram.TelegramClient
import com.drdisagree.teledrive.data.local.dao.FilePartDao
import com.drdisagree.teledrive.data.repository.CloudBackupDeletion
import com.drdisagree.teledrive.domain.model.*
import com.drdisagree.teledrive.domain.repository.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.koin.compose.koinInject

@OptIn(ExperimentalMaterial3Api::class, UnstableApi::class)
@Composable
internal fun CloudToolsScreen(chat: Long?, files: FileRepository, telegram: TelegramClient,
    settings: SettingsRepository, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val cipher = koinInject<CredentialCipher>()
    val crypto = koinInject<StreamCrypto>()
    val keys = koinInject<WrappedKeyRepository>()
    val partDao = koinInject<FilePartDao>()
    val mediaSources = koinInject<com.drdisagree.teledrive.core.media.MediaSourceFactory>()
    val sourceFactory = koinInject<TelegramDataSourceFactory>()
    val deletion = koinInject<CloudBackupDeletion>()
    val transfers = koinInject<TransferRepository>()
    val store = remember(chat, cipher, crypto, keys, telegram, settings) {
        CloudToolsStore(context.applicationContext, cipher, crypto, keys, telegram, settings)
    }
    var state by remember(chat) { mutableStateOf<CloudToolsManifest?>(null) }
    var versionIds by remember(chat) { mutableStateOf(emptySet<String>()) }
    var checkpoint by remember(chat) { mutableStateOf<com.drdisagree.teledrive.data.repository.CloudDeletionCheckpoint?>(null) }
    var indexed by remember(chat) { mutableStateOf(emptyList<DriveFile>()) }
    var selected by remember(chat) { mutableStateOf(emptySet<String>()) }
    var query by remember { mutableStateOf("") }
    var mode by remember { mutableStateOf("Batch rename") }
    var name by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("Select backed-up files in the active drive.") }
    var confirm by remember { mutableStateOf<String?>(null) }
    var tagFilter by remember { mutableStateOf<String?>(null) }
    var player by remember { mutableStateOf<ExoPlayer?>(null) }
    var track by remember { mutableStateOf("") }
    var playing by remember { mutableStateOf(false) }
    DisposableEffect(chat) { onDispose { player?.release(); player = null } }
    DisposableEffect(player) {
        val current = player ?: return@DisposableEffect onDispose {}
        val listener = object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                track = mediaItem?.mediaMetadata?.title?.toString().orEmpty()
            }
            override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
        }
        current.addListener(listener)
        onDispose { current.removeListener(listener) }
    }
    suspend fun refresh() {
        val drive = chat ?: return
        val data = withContext(Dispatchers.IO) {
            check(settings.preferences.first().storageChatId == drive)
            val ids = files.fileIds(FileQuerySpec(remoteOnly = true, showHidden = true, showArchived = true))
            val rows = ids.chunked(400).flatMap { files.getFiles(it) }
                .filter { it.chatId == drive && it.hasRemoteCopy && !it.isTrashed }
            store.local(drive) to rows
        }
        versionIds = withContext(Dispatchers.IO) { files.cloudVersionIds() }
        checkpoint = withContext(Dispatchers.IO) { deletion.checkpoint(drive) }
        state = data.first
        indexed = data.second.sortedWith(compareBy<DriveFile> { it.name.lowercase() }.thenBy { it.id })
        selected = selected.intersect(indexed.map { it.id }.toSet())
    }
    fun action(block: suspend (Long) -> Unit) {
        val drive = chat ?: return
        if (busy) return
        busy = true
        scope.launch {
            try { block(drive) }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { status = "Operation not completed. Check your drive, network and recovery passphrase." }
            finally { busy = false }
        }
    }
    LaunchedEffect(chat) {
        busy = true
        try { refresh() }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { status = "Could not load cloud tools." }
        finally { busy = false }
    }
    val groups = remember(indexed, versionIds) {
        indexed.filter { it.id !in versionIds && !it.contentHash.isNullOrBlank() && it.sizeBytes >= 0 }
            .groupBy { it.contentHash to it.sizeBytes }.values
            .filter { group -> group.map { it.messageId }.distinct().size == group.size && group.size > 1 }
    }
    val duplicateIds = remember(groups) { groups.flatten().map { it.id }.toSet() }
    var historyOnly by remember { mutableStateOf(true) }
    val shown = indexed.filter { file ->
        file.name.contains(query.trim(), ignoreCase = true) &&
            (mode != "Duplicates" || file.id in duplicateIds) &&
            (mode != "Versions" || (file.id in versionIds) == historyOnly) &&
            (mode != "Playlists" || file.category == FileCategory.AUDIO) &&
            (mode != "Tags" || tagFilter == null || file.id in state?.tags?.get(tagFilter).orEmpty())
    }
    fun proposed(file: DriveFile, position: Int): String {
        val ext = file.name.substringAfterLast('.', "").takeIf { '.' in file.name && it.isNotEmpty() }
        val stem = if (ext == null) file.name else file.name.substringBeforeLast('.')
        val value = name.replace("{name}", stem).replace("{n}", (position + 1).toString().padStart(3,'0'))
        return if (ext == null) value else "$value.$ext"
    }
    fun playList(list: List<String>) = action { drive ->
        player?.release(); player = null
        val tracks = withContext(Dispatchers.IO) {
            list.distinct().chunked(400).flatMap { files.getFiles(it) }.associateBy { it.id }.let { byId ->
                list.distinct().mapNotNull { id ->
                    val f = byId[id]?.takeIf { it.chatId == drive && it.category == FileCategory.AUDIO && !it.isTrashed } ?: return@mapNotNull null
                    val remote = f.remoteFileId ?: return@mapNotNull null
                    val stored = partDao.partsOf(id)
                    val parts = stored.mapNotNull { p -> p.remoteFileId?.let { MediaPart(it, p.plainOffset, p.plainSize) } }
                    if (parts.size != stored.size) return@mapNotNull null
                    if (f.isEncrypted && !keys.exists(CryptoKeys.CONTENT)) return@mapNotNull null
                    val factory = if (parts.isNotEmpty() || f.isEncrypted) sourceFactory.createParted(
                        parts.ifEmpty { listOf(MediaPart(remote, 0L, f.sizeBytes)) }, f.isEncrypted)
                    else sourceFactory.create(remote)
                    ProgressiveMediaSource.Factory(factory).createMediaSource(MediaItem.Builder()
                        .setUri("telegram://playlist/${f.id}").setMediaId(f.id)
                        .setMediaMetadata(androidx.media3.common.MediaMetadata.Builder().setTitle(f.name).build()).build())
                }
            }
        }
        check(settings.preferences.first().storageChatId == drive)
        if (tracks.isEmpty()) { status = "No playable cloud tracks."; return@action }
        player = ExoPlayer.Builder(context).build().also {
            it.setMediaSources(tracks); it.prepare(); it.play()
        }
        status = "Playing ${tracks.size} cloud tracks in order."
    }
    Dialog(onDismissRequest = { if (!busy) onClose() }, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)) {
        Scaffold(topBar = { TopAppBar(title = { Text("Cloud tools") }, actions = {
            TextButton(enabled = !busy, onClick = onClose) { Text("Close") }
        }) }) { padding ->
            LazyColumn(Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("Batch rename","Duplicates","Tags","Playlists","Versions","Deletion recovery","Settings sync").forEach { choice ->
                            FilterChip(mode == choice, { mode = choice; selected = emptySet(); name = ""; tagFilter = null },
                                label = { Text(choice) }, enabled = !busy)
                        }
                    }
                    Text(status)
                    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    if (mode == "Settings sync") {
                        Text("Encrypted snapshots store appearance, playback, transfer preferences, tags and playlists. No Telegram credentials, tunnel tokens, encryption secrets or phone paths are included.")
                        Button(enabled = !busy && state != null, onClick = { confirm = "Upload settings" }) { Text("Upload encrypted settings") }
                        Button(enabled = !busy && chat != null, onClick = { confirm = "Restore settings" }) { Text("Restore encrypted settings") }
                    } else if (mode == "Deletion recovery") {
                        val saved = checkpoint
                        Text(if (saved == null) "No interrupted cloud deletion." else
                            "${saved.removed} confirmed removed; ${saved.pending.size} remaining from ${saved.total} files.")
                        Text("Resume requires unchanged Telegram message identities. No deletion starts automatically.")
                        Button(enabled = !busy && saved != null, onClick = { confirm = "Resume deletion" }) { Text("Resume deletion") }
                        TextButton(enabled = !busy && saved != null, onClick = { confirm = "Discard checkpoint" }) { Text("Discard checkpoint only") }
                    } else {
                        OutlinedTextField(query, { query = it }, label = { Text("Search backed-up files") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        if (mode == "Batch rename") {
                            OutlinedTextField(name, { name = it }, label = { Text("Pattern: {name} or {n}") }, singleLine = true)
                            Text("Extensions are preserved. Only the cloud name changes; original phone paths stay untouched.")
                            if (name.isNotBlank()) shown.filter { it.id in selected }.take(3).forEachIndexed { i, f -> Text("${f.name} → ${proposed(f, i)}") }
                            Button(enabled = !busy && selected.isNotEmpty() && name.isNotBlank(), onClick = { confirm = "Batch rename" }) { Text("Rename ${selected.size} selected") }
                        }
                        if (mode == "Versions") {
                            FilterChip(historyOnly, { historyOnly = !historyOnly; selected = emptySet() },
                                label = { Text(if (historyOnly) "Saved versions" else "Current files") })
                            Text("Version copies are archived, independently recoverable files. Enable automatic retention in Advanced settings. Manual snapshots currently support single-document files.")
                            Button(enabled = !busy && selected.isNotEmpty(), onClick = {
                                confirm = if (historyOnly) "Download versions" else "Save versions"
                            }) { Text(if (historyOnly) "Download selected versions" else "Save selected versions") }
                        }
                        if (mode == "Duplicates") {
                            Text("${groups.size} groups with matching stored SHA-256 and size. Review the copies; keep at least one per group. Actual cloud bytes are checked before deletion.")
                            Button(enabled = !busy && groups.isNotEmpty(), onClick = {
                                selected = groups.flatMap { it.sortedWith(compareByDescending<DriveFile> { f -> f.isFavorite }.thenBy { f -> f.addedAt }).drop(1) }.map { it.id }.toSet()
                            }) { Text("Select extra copies") }
                            Button(enabled = !busy && selected.isNotEmpty(), onClick = { confirm = "Delete duplicates" }) { Text("Review cloud deletion (${selected.size})") }
                        }
                        if (mode == "Tags" || mode == "Playlists") {
                            val entries = if (mode == "Tags") state?.tags.orEmpty() else state?.playlists.orEmpty()
                            OutlinedTextField(name, { name = it }, label = { Text(if (mode == "Tags") "Tag name" else "Playlist name") }, singleLine = true)
                            Button(enabled = !busy && state != null && name.isNotBlank() && selected.isNotEmpty(), onClick = {
                                val key = name.trim().take(100); val ids = selected.toList(); val isTag = mode == "Tags"
                                action { drive ->
                                    state = withContext(Dispatchers.IO) { store.edit(drive) { old ->
                                        val map = if (isTag) old.tags else old.playlists
                                        val updated = map + (key to (map[key].orEmpty() + ids).distinct())
                                        if (isTag) old.copy(tags = updated) else old.copy(playlists = updated)
                                    } }
                                    status = "Saved $key. Upload encrypted settings to recover it on another device."
                                }
                            }) { Text("Add selected") }
                            entries.toSortedMap().forEach { (label, ids) ->
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    TextButton(enabled = !busy, onClick = { if (mode == "Tags") tagFilter = if (tagFilter == label) null else label else playList(ids) }) {
                                        Text("$label (${ids.size})" + if (mode == "Tags" && tagFilter == label) " · selected" else "")
                                    }
                                    TextButton(enabled = !busy, onClick = {
                                        val isTag = mode == "Tags"
                                        action { drive ->
                                            state = withContext(Dispatchers.IO) { store.edit(drive) {
                                                if (isTag) it.copy(tags = it.tags - label) else it.copy(playlists = it.playlists - label)
                                            } }
                                            if (tagFilter == label) tagFilter = null
                                        }
                                    }) { Text("Remove") }
                                }
                            }
                            if (mode == "Tags" && tagFilter != null) TextButton(onClick = { tagFilter = null }) { Text("Clear tag filter") }
                            if (player != null) {
                                Text(track.ifBlank { "Cloud music" })
                                Row {
                                    TextButton(onClick = { player?.seekToPreviousMediaItem() }) { Text("Previous") }
                                    TextButton(onClick = { if (playing) player?.pause() else player?.play() }) { Text(if (playing) "Pause" else "Play") }
                                    TextButton(onClick = { player?.seekToNextMediaItem() }) { Text("Next") }
                                    TextButton(onClick = { player?.release(); player = null }) { Text("Stop") }
                                }
                            }
                        }
                        Text("${selected.size} selected · ${shown.size} matching")
                        Row {
                            TextButton(enabled = !busy, onClick = { selected = selected + shown.map { it.id } }) { Text("Select shown") }
                            TextButton(enabled = !busy, onClick = { selected = emptySet() }) { Text("Clear") }
                        }
                    }
                }
                if (mode != "Settings sync" && mode != "Deletion recovery") items(shown, key = { it.id }) { f ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Checkbox(f.id in selected, { checked -> selected = if (checked) selected + f.id else selected - f.id }, enabled = !busy)
                        Column(Modifier.weight(1f)) {
                            Text(f.name)
                            Text("${f.sizeBytes} bytes" + if (mode == "Duplicates") " · SHA-256 ${f.contentHash?.take(12)}" else "", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
        confirm?.let { operation ->
            AlertDialog(onDismissRequest = { confirm = null }, title = { Text(operation) },
                text = { Text(when (operation) {
                    "Resume deletion" -> "Continue deleting the originally selected Telegram copies. Phone originals are kept."
                    "Discard checkpoint" -> "Forget the interrupted deletion plan, without deleting any file?"
                    "Save versions" -> "Save independent Telegram copies of selected single-document files?"
                    "Download versions" -> "Download selected historical copies to phone storage without overwriting the current cloud files?"
                    "Delete duplicates" -> "Permanently delete selected Telegram copies only. At least one matching indexed copy must remain. This cannot be undone."
                    "Restore settings" -> "Replace portable preferences, tags and playlists with the latest encrypted snapshot from this drive?"
                    "Upload settings" -> "Save this device's portable preferences and collections as the latest encrypted snapshot?"
                    else -> "Rename selected cloud file metadata. No phone file is renamed."
                }) },
                confirmButton = { TextButton(onClick = {
                    confirm = null
                    val chosen = selected
                    when (operation) {
                        "Resume deletion" -> action { drive ->
                            val result = deletion.resumeCheckpoint(drive)
                            refresh(); status = result.message ?: "${result.removed} removed; ${result.failed} failed."
                        }
                        "Discard checkpoint" -> action { drive ->
                            deletion.discardCheckpoint(drive); refresh(); status = "Checkpoint discarded. No files changed."
                        }
                        "Save versions" -> action { drive ->
                            var done = 0
                            for (id in chosen) {
                                check(settings.preferences.first().storageChatId == drive)
                                if (files.saveCloudVersion(id) is AppResult.Success) done++
                            }
                            refresh(); status = "$done of ${chosen.size} version snapshots saved or already available."
                        }
                        "Download versions" -> action { drive ->
                            var done = 0
                            for (id in chosen.intersect(versionIds)) {
                                check(settings.preferences.first().storageChatId == drive)
                                if (transfers.enqueueDownload(id) is AppResult.Success) done++
                            }
                            status = "$done historical downloads queued."
                        }
                        "Upload settings" -> action { drive -> withContext(Dispatchers.IO) { store.upload(drive) }; status = "Encrypted snapshot uploaded." }
                        "Restore settings" -> action { drive -> state = withContext(Dispatchers.IO) { store.restore(drive) }; status = "Portable settings restored." }
                        "Batch rename" -> action { drive ->
                            var done = 0
                            for ((i, f) in indexed.filter { it.id in chosen }.withIndex()) {
                                check(settings.preferences.first().storageChatId == drive)
                                if (files.renameCloudFile(f.id, proposed(f, i)) is AppResult.Success) done++
                            }
                            refresh(); status = "$done cloud names updated locally; remote metadata sync follows."
                        }
                        "Delete duplicates" -> action { drive ->
                            player?.release(); player = null
                            val safe = chosen.intersect(duplicateIds)
                            check(safe.isNotEmpty() && groups.all { group -> group.any { it.id !in safe } })
                            // Revalidate current mappings and hashes before deleting any cloud copy.
                            for (group in groups.filter { g -> g.any { it.id in safe } }) {
                                for (f in group) {
                                    val current = files.getFile(f.id)
                                    check(current?.chatId == drive && current.messageId == f.messageId &&
                                        current.contentHash == f.contentHash && current.sizeBytes == f.sizeBytes && !current.isTrashed)
                                    check(!f.remoteUniqueId.isNullOrBlank() &&
                                        telegram.getDocument(drive, requireNotNull(f.messageId))?.uniqueFileId == f.remoteUniqueId)
                                    status = "Verifying actual cloud bytes for ${f.name}…"
                                    val verifiedHash = withContext(Dispatchers.IO) {
                                        val source = mediaSources.sourceFor(f) ?: error("Remote file unavailable")
                                        source.use {
                                            check(it.size() == f.sizeBytes)
                                            val digest = java.security.MessageDigest.getInstance("SHA-256")
                                            var offset = 0L
                                            while (offset < f.sizeBytes) {
                                                ensureActive()
                                                val data = it.read(offset, minOf(256L * 1024, f.sizeBytes - offset).toInt())
                                                check(data.isNotEmpty() && data.size <= f.sizeBytes - offset)
                                                digest.update(data); offset += data.size
                                            }
                                            digest.digest().joinToString("") { byte -> "%02x".format(byte) }
                                        }
                                    }
                                    check(verifiedHash.equals(f.contentHash, ignoreCase = true))
                                }
                            }
                            val result = deletion.remove(safe, emptySet(), false)
                            refresh(); status = result.message ?: "${result.removed} cloud copies deleted; ${result.failed} failed."
                        }
                    }
                }) { Text("Confirm") } }, dismissButton = { TextButton(onClick = { confirm = null }) { Text("Cancel") } })
        }
    }
}
