package com.drdisagree.teledrive.presentation.sharing

import android.os.Environment
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.drdisagree.teledrive.core.common.AppResult
import com.drdisagree.teledrive.core.files.Hashing
import com.drdisagree.teledrive.domain.model.*
import com.drdisagree.teledrive.domain.repository.*
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.koin.compose.koinInject

private data class RestorePlan(val files: List<DriveFile>, val skipped: Int, val bytes: Long, val free: Long)
private fun restoreDate(text: String): Long? = runCatching {
    LocalDate.parse(text.trim()).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
}.getOrNull()
private fun sizeLabel(bytes: Long): String = when {
    bytes >= 1_073_741_824 -> "%.2f GB".format(bytes / 1_073_741_824.0)
    bytes >= 1_048_576 -> "%.1f MB".format(bytes / 1_048_576.0)
    else -> "$bytes bytes"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RestoreCenterScreen(chat: Long?, files: FileRepository, onClose: () -> Unit) {
    val transfers = koinInject<TransferRepository>()
    val settings = koinInject<SettingsRepository>()
    val scope = rememberCoroutineScope()
    var categories by remember { mutableStateOf(emptySet<FileCategory>()) }
    var from by remember { mutableStateOf("") }
    var until by remember { mutableStateOf("") }
    var folderSearch by remember { mutableStateOf("") }
    var selectedFolder by remember { mutableStateOf<DriveFolder?>(null) }
    var folders by remember { mutableStateOf(emptyList<DriveFolder>()) }
    var skipLocal by remember { mutableStateOf(false) }
    var plan by remember { mutableStateOf<RestorePlan?>(null) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("Choose which cloud files to restore. Your phone originals are never overwritten or removed.") }
    var confirm by remember { mutableStateOf(false) }
    var job by remember { mutableStateOf<Job?>(null) }
    LaunchedEffect(folderSearch, chat) {
        folders = if (chat == null || folderSearch.isBlank()) emptyList() else
            files.searchFolders(folderSearch, showHidden = true, showArchived = true).first().take(30)
    }
    fun invalidate() { plan = null }
    val after = restoreDate(from)
    val before = restoreDate(until)
    val valid = (from.isBlank() || after != null) && (until.isBlank() || before != null) &&
        (after == null || before == null || after < before)
    fun prepare() {
        if (chat == null || !valid || busy) return
        busy = true; plan = null
        val spec = FileQuerySpec(categories = categories.toList(), modifiedAfter = after,
            modifiedBefore = before, remoteOnly = true, showHidden = true, showArchived = true)
        val root = selectedFolder
        val skip = skipLocal
        job = scope.launch {
            try {
                status = "Reading cloud index and checking local space…"
                val result = withContext(Dispatchers.IO) {
                    check(settings.preferences.first().storageChatId == chat)
                    val allowed = root?.let { files.fileIdsInTree(it.id).toHashSet() }
                    val ids = files.fileIds(spec).filter { allowed == null || it in allowed }
                    val indexed = ids.chunked(400).flatMap { files.getFiles(it) }.filter { it.chatId == chat && it.hasRemoteCopy && !it.isTrashed }
                    val chosen = indexed.filter { file ->
                        ensureActive()
                        if (!skip || file.contentHash.isNullOrBlank()) true else {
                            val local = file.localPath?.let(::File)
                            local == null || !local.isFile || local.length() != file.sizeBytes ||
                                runCatching { Hashing.sha256(local) }.getOrNull() != file.contentHash
                        }
                    }
                    RestorePlan(chosen, indexed.size - chosen.size, chosen.sumOf { it.sizeBytes },
                        Environment.getExternalStorageDirectory().usableSpace)
                }
                plan = result
                status = "Restore plan ready. Space estimate excludes some temporary and concurrent storage use."
            } catch (e: CancellationException) { status = "Planning stopped."; throw e }
            catch (_: Exception) { status = "Could not prepare restore. Check your drive." }
            finally { busy = false }
        }
    }
    fun queue() {
        val selected = plan ?: return
        if (chat == null || busy) return
        busy = true
        job = scope.launch {
            var done = 0
            var failed = 0
            try {
                if (Environment.getExternalStorageDirectory().usableSpace < selected.bytes)
                    error("Not enough space")
                for (file in selected.files) {
                    check(settings.preferences.first().storageChatId == chat)
                    val current = files.getFile(file.id)
                    if (current?.chatId != chat || current.messageId != file.messageId || current.isTrashed) failed++
                    else if (transfers.enqueueDownload(file.id) is AppResult.Success) done++ else failed++
                    status = "$done queued or already pending · $failed unavailable · ${selected.files.size - done - failed} remaining"
                }
                status = "$done queued or already pending · $failed unavailable. Open Transfers for actual download progress."
            } catch (e: CancellationException) { status = "$done queued before stopping. Manage them in Transfers."; throw e }
            catch (_: Exception) { status = "Restore queue interrupted. $done queued; check space and active drive." }
            finally { busy = false; plan = null }
        }
    }
    Dialog(onDismissRequest = { job?.cancel(); onClose() }, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)) {
        Scaffold(topBar = { TopAppBar(title = { Text("Restore center") }, actions = {
            TextButton(onClick = { job?.cancel(); onClose() }) { Text("Close") }
        }) }) { padding ->
            LazyColumn(Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item {
                    Text(status)
                    Text("Destination: Download/TeleDrive/ · original cloud folder structure")
                    Text("Categories (none selected = all)")
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FileCategory.entries.forEach { category ->
                            FilterChip(category in categories, { categories = if (category in categories) categories - category else categories + category; invalidate() },
                                label = { Text(category.name.lowercase().replaceFirstChar { it.uppercase() }) }, enabled = !busy)
                        }
                    }
                    OutlinedTextField(from, { from = it; invalidate() }, label = { Text("Modified from (YYYY-MM-DD)") }, enabled = !busy, singleLine = true, isError = from.isNotBlank() && after == null)
                    OutlinedTextField(until, { until = it; invalidate() }, label = { Text("Modified before (YYYY-MM-DD, exclusive)") }, enabled = !busy, singleLine = true, isError = until.isNotBlank() && before == null)
                    OutlinedTextField(folderSearch, { folderSearch = it }, label = { Text("Search cloud folders") }, enabled = !busy, singleLine = true)
                    selectedFolder?.let { folder ->
                        TextButton(enabled = !busy, onClick = { selectedFolder = null; invalidate() }) { Text("Folder: ${folder.name} · Clear") }
                    }
                }
                items(folders, key = { it.id }) { folder ->
                    TextButton(enabled = !busy, onClick = { selectedFolder = folder; folderSearch = ""; invalidate() }) { Text(folder.name) }
                }
                item {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Skip local copies with matching SHA-256", Modifier.weight(1f))
                        Switch(skipLocal, { skipLocal = it; invalidate() }, enabled = !busy)
                    }
                    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    Button(enabled = !busy && valid && chat != null, onClick = ::prepare) { Text("Preview restore") }
                    if (busy) TextButton(onClick = { job?.cancel() }) { Text("Stop planning / queueing") }
                    plan?.let { selected ->
                        OutlinedCard(Modifier.fillMaxWidth()) { Column(Modifier.padding(12.dp)) {
                            Text("${selected.files.size} files · ${sizeLabel(selected.bytes)}")
                            Text("${selected.skipped} matching local copies skipped")
                            Text("Available space: ${sizeLabel(selected.free)}")
                            if (selected.bytes > selected.free) Text("Not enough available storage.", color = MaterialTheme.colorScheme.error)
                            Button(enabled = !busy && selected.files.isNotEmpty() && selected.bytes <= selected.free,
                                onClick = { confirm = true }) { Text("Queue restore") }
                        } }
                    }
                }
            }
        }
        if (confirm) AlertDialog(onDismissRequest = { confirm = false }, title = { Text("Restore selected files?") },
            text = { Text("Queue ${plan?.files?.size ?: 0} files to Downloads/TeleDrive. Existing phone files are preserved.") },
            confirmButton = { TextButton(onClick = { confirm = false; queue() }) { Text("Restore") } },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } })
    }
}
