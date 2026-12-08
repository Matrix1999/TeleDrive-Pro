package com.drdisagree.teledrive.presentation.preview

import androidx.annotation.OptIn
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import android.graphics.BitmapFactory
import com.drdisagree.teledrive.core.media.MusicPlaybackService as Music
import com.drdisagree.teledrive.core.media.MusicState
import com.drdisagree.teledrive.domain.model.DriveFile
import com.drdisagree.teledrive.presentation.components.FileThumbnail
import com.drdisagree.teledrive.presentation.platform.LocalWebSharingActions
import com.drdisagree.teledrive.core.sharing.CloudToolsStore
import com.drdisagree.teledrive.domain.repository.FileRepository
import com.drdisagree.teledrive.presentation.common.Formatters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject

@OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MusicPlayerScreen(files: List<DriveFile>, selected: DriveFile, onBack: () -> Unit,
    viewModel: PreviewViewModel) {
    val context = LocalContext.current
    val state by Music.state.collectAsStateWithLifecycle()
    val share = LocalWebSharingActions.current
    val scope = rememberCoroutineScope()
    val store = koinInject<CloudToolsStore>()
    val repository = koinInject<FileRepository>()
    val historyStore = koinInject<com.drdisagree.teledrive.core.media.MusicHistoryStore>()
    var history by remember { mutableStateOf(com.drdisagree.teledrive.core.media.MusicHistory()) }
    var historyRows by remember { mutableStateOf(emptyMap<String, DriveFile>()) }
    var queueQuery by remember { mutableStateOf("") }
    val snack = remember { SnackbarHostState() }
    var sheet by remember { mutableStateOf<String?>(null) }
    var playlistName by remember { mutableStateOf("") }
    var playlists by remember { mutableStateOf(emptyMap<String, List<String>>()) }
    var overflow by remember { mutableStateOf(false) }
    var scrub by remember { mutableStateOf<Float?>(null) }
    val audioManager = remember { requireNotNull(context.getSystemService(android.media.AudioManager::class.java)) }
    var systemVolume by remember { mutableIntStateOf(audioManager.getStreamVolume(android.media.AudioManager.STREAM_MUSIC)) }
    val maxVolume = audioManager.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC).coerceAtLeast(1)
    LaunchedEffect(Unit) { while (true) { systemVolume = audioManager.getStreamVolume(android.media.AudioManager.STREAM_MUSIC); kotlinx.coroutines.delay(500) } }
    LaunchedEffect(selected.id) { runCatching { Music.start(context, files, selected.id) }.onFailure { snack.showSnackbar("Could not start music playback.") } }
    val current = state.current ?: selected
    val live by remember(current.id) { viewModel.observeFile(current.id) }.collectAsStateWithLifecycle(initialValue = current)
    val track = live ?: current
    val art = remember(state.artwork) {
        state.artwork?.let { bytes -> runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            val sample = (maxOf(bounds.outWidth, bounds.outHeight) / 1024).coerceAtLeast(1)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
        }.getOrNull() }
    }
    LaunchedEffect(state.current?.id) { scrub = null }
    LaunchedEffect(sheet, track.chatId) {
        if (sheet == "History") {
            val chat = track.chatId ?: return@LaunchedEffect
            history = withContext(Dispatchers.IO) { historyStore.read(chat) }
            val ids = (history.recent + history.counts.keys + history.queue).distinct()
            historyRows = withContext(Dispatchers.IO) { ids.chunked(400).flatMap { repository.getFiles(it) } }
                .filter { it.chatId == chat && it.hasRemoteCopy && !it.isTrashed && it.category == com.drdisagree.teledrive.domain.model.FileCategory.AUDIO }.associateBy { it.id }
        }
        if (sheet == "Playlists") {
            val chat = track.chatId ?: return@LaunchedEffect
            playlists = runCatching { withContext(Dispatchers.IO) { store.local(chat).playlists } }.getOrDefault(emptyMap())
        }
    }
    Scaffold(
        snackbarHost = { SnackbarHost(snack) },
        topBar = { TopAppBar(title = { Text("Now playing") },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            actions = {
                Box {
                    IconButton(onClick = { overflow = true }) { Icon(Icons.Filled.MoreVert, "Music actions") }
                    DropdownMenu(expanded = overflow, onDismissRequest = { overflow = false }) {
                        DropdownMenuItem(text = { Text("Download to phone") }, onClick = { overflow = false; viewModel.download(track) })
                        DropdownMenuItem(text = { Text("Copy download link") }, onClick = { overflow = false; share?.copyFileLink(track.id) })
                        DropdownMenuItem(text = { Text("Listening history") }, onClick = { overflow = false; sheet = "History" })
                        DropdownMenuItem(text = { Text("File information") }, onClick = { overflow = false; sheet = "Info" })
                        DropdownMenuItem(text = { Text("Stop playback") }, onClick = { overflow = false; Music.stop(); onBack() })
                    }
                }
            })
        }
    ) { padding ->
        LazyColumn(modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Text("TeleDrive PRO", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
            }
            item {
                Box(Modifier.fillMaxWidth(.83f).aspectRatio(1f).clip(RoundedCornerShape(32.dp))
                    .background(Brush.linearGradient(listOf(MaterialTheme.colorScheme.primaryContainer,
                        MaterialTheme.colorScheme.surface, MaterialTheme.colorScheme.primary))),
                    contentAlignment = Alignment.Center) {
                    if (art != null) Image(art, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    else {
                        Icon(Icons.Filled.MusicNote, null, Modifier.fillMaxSize(.45f), tint = MaterialTheme.colorScheme.primary)
                        // Real cached cover takes precedence; missing cover keeps a styled icon.
                        coil3.compose.AsyncImage(model = com.drdisagree.teledrive.core.media.ThumbnailModel(track.id),
                            contentDescription = "Album artwork", modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    }
                }
            }
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(state.title.ifBlank { track.name.substringBeforeLast('.') }, style = MaterialTheme.typography.headlineSmall,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(state.artist.ifBlank { "Unknown artist" }, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (state.album.isNotBlank()) Text(state.album, style = MaterialTheme.typography.bodySmall)
                    }
                    IconButton(onClick = { viewModel.setFavorite(track, !track.isFavorite) }) {
                        Icon(if (track.isFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder, "Favorite",
                            tint = MaterialTheme.colorScheme.primary)
                    }
                }
            }
            item {
                Column {
                    Slider(value = scrub ?: if (state.duration > 0) (state.position.toDouble()/state.duration).toFloat().coerceIn(0f,1f) else 0f,
                        onValueChange = { scrub = it }, onValueChangeFinished = {
                            scrub?.let { Music.seek((it * state.duration).toLong()) }; scrub = null
                        }, enabled = state.duration > 0)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(Formatters.duration(scrub?.let { (it * state.duration).toLong() } ?: state.position))
                        Text(Formatters.duration(state.duration))
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { Music.shuffle() }) { Icon(Icons.Filled.Shuffle, "Shuffle", tint = if (state.shuffle) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant) }
                        IconButton(onClick = { Music.previous() }) { Icon(Icons.Filled.SkipPrevious, "Previous", Modifier.size(32.dp)) }
                        FilledIconButton(onClick = { Music.toggle() }, modifier = Modifier.size(72.dp), enabled = state.current != null) {
                            if (state.buffering) CircularProgressIndicator(Modifier.size(30.dp), color = MaterialTheme.colorScheme.onPrimary)
                            else Icon(if (state.playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, "Play or pause", Modifier.size(36.dp))
                        }
                        IconButton(onClick = { Music.next() }) { Icon(Icons.Filled.SkipNext, "Next", Modifier.size(32.dp)) }
                        IconButton(onClick = { Music.repeat() }) { Icon(if (state.repeat == Player.REPEAT_MODE_ONE) Icons.Filled.RepeatOne else Icons.Filled.Repeat,
                            "Repeat", tint = if (state.repeat != Player.REPEAT_MODE_OFF) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        TextButton(onClick = { Music.seek((state.position - 10_000).coerceAtLeast(0)) }) { Text("−10s") }
                        TextButton(onClick = { Music.seek(state.position + 10_000) }) { Text("+10s") }
                        TextButton(onClick = { sheet = "Playlists" }) { Text("Playlist +") }
                    }
                    state.error?.let { Text(it, color = MaterialTheme.colorScheme.error); TextButton(onClick = { if (state.current == null) Music.start(context, files, selected.id) else Music.retry() }) { Text("Retry") } }
                }
            }
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    MusicAction("Queue", Icons.Filled.QueueMusic, Modifier.weight(1f)) { sheet = "Queue" }
                    MusicAction("Equalizer", Icons.Filled.Equalizer, Modifier.weight(1f)) { sheet = "Equalizer" }
                    MusicAction("Sleep", Icons.Filled.Timer, Modifier.weight(1f)) { sheet = "Sleep timer" }
                    MusicAction("Share", Icons.Filled.Share, Modifier.weight(1f)) { share?.openFile(track.id) }
                }
            }
            item {
                OutlinedCard(Modifier.fillMaxWidth().clickable { sheet = "Speed" }) {
                    Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Playback speed")
                        Text("${state.speed}×", color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
            item {
                OutlinedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Device music volume")
                            Text("${systemVolume * 100 / maxVolume}%")
                        }
                        Slider(value = systemVolume.toFloat(), onValueChange = {
                            systemVolume = it.toInt().coerceIn(0, maxVolume)
                            runCatching { audioManager.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, systemVolume, 0) }
                        }, valueRange = 0f..maxVolume.toFloat())
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Volume boost")
                            Text("${state.boost}%", color = MaterialTheme.colorScheme.primary)
                        }
                        Slider(value = state.boost.toFloat(), onValueChange = { Music.boost(it.toInt()) },
                            valueRange = 100f..200f, enabled = state.boostAvailable)
                        Text(if (!state.boostAvailable) "Boost unavailable on this audio output." else "Software gain above 100% may distort or damage hearing. Start low.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (state.sleepRemaining > 0) Text("Sleep timer: ${Formatters.duration(state.sleepRemaining)}", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
            item { Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Up next", style = MaterialTheme.typography.titleLarge)
                TextButton(onClick = { sheet = "Queue" }) { Text("Full queue") }
            } }
            itemsIndexed(state.queue.drop((state.index + 1).coerceAtLeast(0)).take(5), key = { _, row -> row.id }) { i, row ->
                MusicQueueRow(row, false) { Music.select(state.index + 1 + i) }
            }
        }
    }
    sheet?.let { mode ->
        ModalBottomSheet(onDismissRequest = { sheet = null }) {
            Column(Modifier.fillMaxWidth().padding(16.dp)) {
                Text(mode, style = MaterialTheme.typography.titleLarge)
                when (mode) {
                    "Queue" -> {
                        OutlinedTextField(queueQuery, { queueQuery = it }, label = { Text("Search music queue") }, singleLine = true)
                        val shown = state.queue.withIndex().filter { it.value.name.contains(queueQuery, ignoreCase = true) }
                        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 440.dp)) {
                            itemsIndexed(shown, key = { _, row -> row.value.id }) { _, row ->
                                MusicQueueRow(row.value, row.index == state.index) { Music.select(row.index); sheet = null }
                            }
                        }
                    }
                    "History" -> {
                        val saved = history.queue.mapNotNull(historyRows::get)
                        val selectedId = history.selected
                        if (selectedId != null && saved.any { it.id == selectedId }) TextButton(onClick = {
                            Music.start(context, saved, selectedId, replace = true, position = history.position)
                            sheet = null
                        }) { Text("Resume saved queue") }
                        val recent = history.recent.mapNotNull(historyRows::get)
                        val most = history.counts.entries.sortedByDescending { it.value }.mapNotNull { historyRows[it.key] }
                        LazyColumn(Modifier.heightIn(max = 400.dp)) {
                            item { Text("Recently played", style = MaterialTheme.typography.titleMedium) }
                            itemsIndexed(recent) { _, row -> MusicQueueRow(row, false) { Music.start(context, recent, row.id, replace = true); sheet = null } }
                            item { Text("Most played", style = MaterialTheme.typography.titleMedium) }
                            itemsIndexed(most) { _, row -> MusicQueueRow(row, false) { Music.start(context, most, row.id, replace = true); sheet = null } }
                        }
                    }
                    "Equalizer" -> {
                        if (state.eqBands.isEmpty()) Text("Equalizer unavailable on this device or output.")
                        else state.eqBands.forEachIndexed { i, band ->
                            Text("${band.hz} Hz  ·  ${band.level / 100f} dB")
                            Slider(value = band.level.toFloat(), onValueChange = { Music.band(i, it.toInt()) },
                                valueRange = state.eqRange.first.toFloat()..state.eqRange.last.toFloat())
                        }
                        TextButton(onClick = { state.eqBands.indices.forEach { Music.band(it, 0) } }) { Text("Reset bands") }
                    }
                    "Sleep timer" -> listOf(0, 5, 15, 30, 60, 90).forEach { minutes ->
                        TextButton(onClick = { Music.sleep(minutes); sheet = null }) { Text(if (minutes == 0) "Off" else "$minutes minutes") }
                    }
                    "Speed" -> listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f).forEach { speed ->
                        TextButton(onClick = { Music.speed(speed); sheet = null }) { Text("${speed}×") }
                    }
                    "Info" -> { Text(track.name); Text(track.mimeType); Text(Formatters.bytes(track.sizeBytes)); Text(state.artist); Text(state.album) }
                    "Playlists" -> {
                        OutlinedTextField(playlistName, { playlistName = it.take(128) }, label = { Text("Playlist name") }, singleLine = true)
                        Button(enabled = playlistName.isNotBlank(), onClick = {
                            val chat = track.chatId ?: return@Button
                            val name = playlistName.trim()
                            scope.launch {
                                runCatching { withContext(Dispatchers.IO) { store.edit(chat) { old ->
                                    old.copy(playlists = old.playlists + (name to (old.playlists[name].orEmpty() + track.id).distinct()))
                                } } }.onSuccess { playlists = it.playlists; playlistName = "" }
                                    .onFailure { snack.showSnackbar("Could not save playlist.") }
                            }
                        }) { Text("Add current track") }
                        LazyColumn(Modifier.heightIn(max = 300.dp)) {
                            itemsIndexed(playlists.entries.toList()) { _, entry ->
                                TextButton(onClick = {
                                    scope.launch {
                                        val rows = withContext(Dispatchers.IO) { entry.value.chunked(400).flatMap { repository.getFiles(it) } }
                                        val byId = rows.associateBy { it.id }
                                        val ordered = entry.value.mapNotNull(byId::get).filter { it.chatId == track.chatId && it.hasRemoteCopy && !it.isTrashed }
                                        if (ordered.isNotEmpty()) { Music.start(context, ordered, ordered.first().id, replace = true); sheet = null }
                                    }
                                }) { Text("${entry.key} · ${entry.value.size} tracks") }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun MusicAction(label: String, icon: ImageVector, modifier: Modifier, action: () -> Unit) {
    OutlinedCard(modifier.clickable(onClick = action)) {
        Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
            Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1)
        }
    }
}

@Composable
private fun MusicQueueRow(file: DriveFile, current: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        FileThumbnail(file, Modifier.size(48.dp).clip(RoundedCornerShape(12.dp)))
        Column(Modifier.weight(1f)) {
            Text(file.name, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
            Text(Formatters.bytes(file.sizeBytes), style = MaterialTheme.typography.labelMedium)
        }
        Icon(Icons.Filled.PlayArrow, "Play")
    }
}

@OptIn(UnstableApi::class)
@Composable
fun MusicMiniPlayer(onOpen: (String) -> Unit) {
    val state by Music.state.collectAsStateWithLifecycle()
    val track = state.current ?: return
    Surface(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), shape = RoundedCornerShape(20.dp), tonalElevation = 5.dp) {
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            FileThumbnail(track, Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)))
            Column(Modifier.weight(1f).clickable { onOpen(track.id) }.padding(horizontal = 10.dp)) {
                Text(state.title.ifBlank { track.name }, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(state.artist.ifBlank { "Now playing" }, style = MaterialTheme.typography.labelSmall)
            }
            IconButton(onClick = { Music.previous() }) { Icon(Icons.Filled.SkipPrevious, "Previous") }
            IconButton(onClick = { Music.toggle() }) { Icon(if (state.playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, "Play or pause") }
            IconButton(onClick = { Music.next() }) { Icon(Icons.Filled.SkipNext, "Next") }
            IconButton(onClick = { Music.stop() }) { Icon(Icons.Filled.Close, "Close player") }
        }
    }
}
