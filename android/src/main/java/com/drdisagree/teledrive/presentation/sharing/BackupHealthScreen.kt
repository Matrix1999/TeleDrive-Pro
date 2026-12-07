package com.drdisagree.teledrive.presentation.sharing

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.drdisagree.teledrive.core.telegram.TelegramClient
import com.drdisagree.teledrive.data.local.dao.FileDao
import com.drdisagree.teledrive.data.local.dao.FilePartDao
import com.drdisagree.teledrive.domain.model.FileQuerySpec
import com.drdisagree.teledrive.domain.repository.FileRepository
import com.drdisagree.teledrive.domain.repository.SettingsRepository
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.koin.compose.koinInject

private data class HealthIssue(val name: String, val reason: String)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BackupHealthScreen(chat: Long?, telegram: TelegramClient, files: FileRepository, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    val parts = koinInject<FilePartDao>()
    val dao = koinInject<FileDao>()
    val settings = koinInject<SettingsRepository>()
    var job by remember { mutableStateOf<Job?>(null) }
    var total by remember { mutableIntStateOf(0) }
    var verified by remember { mutableIntStateOf(0) }
    var processed by remember { mutableIntStateOf(0) }
    var issues by remember { mutableStateOf(emptyList<HealthIssue>()) }
    var running by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("Check whether indexed cloud messages and multipart metadata are reachable. No files are changed.") }
    fun start() {
        if (chat == null || running) return
        running = true
        total = 0; verified = 0; processed = 0; issues = emptyList()
        job = scope.launch {
            try {
                status = "Reading the active drive index…"
                val ids = withContext(Dispatchers.IO) { files.fileIds(FileQuerySpec(remoteOnly = true, showHidden = true, showArchived = true)) }
                total = ids.size
                status = "Checking Telegram messages and file parts…"
                for (batch in ids.chunked(4)) {
                    check(settings.preferences.first().storageChatId == chat)
                    val results = withContext(Dispatchers.IO) {
                        coroutineScope {
                            batch.map { id -> async {
                                val entity = dao.byId(id) ?: return@async HealthIssue(id, "Index changed during scan")
                                if (entity.chatId != chat) return@async HealthIssue(entity.name, "Drive changed")
                                val records = parts.partsOf(id)
                                if (entity.partCount > 0 && (records.size != entity.partCount ||
                                        records.map { it.partIndex } != (0 until entity.partCount).toList() ||
                                        records.sumOf { it.plainSize } != entity.sizeBytes ||
                                        records.any { it.chatId != chat || it.messageId == null })) {
                                    return@async HealthIssue(entity.name, "Incomplete multipart index")
                                }
                                val messages = if (entity.partCount > 0) records.map { requireNotNull(it.messageId) }
                                    else listOfNotNull(entity.messageId)
                                if (messages.isEmpty()) return@async HealthIssue(entity.name, "No indexed Telegram message")
                                for (message in messages) {
                                    val remote = withTimeoutOrNull(8_000) { telegram.getDocument(chat, message) }
                                    if (remote == null) return@async HealthIssue(entity.name, "Message not verified (missing or connection error)")
                                    val expected = records.firstOrNull { it.messageId == message }?.remoteUniqueId ?: entity.remoteUniqueId
                                    if (!expected.isNullOrBlank() && expected != remote.uniqueFileId)
                                        return@async HealthIssue(entity.name, "Remote identity mismatch")
                                    val expectedSize = records.firstOrNull { it.messageId == message }?.storedSize
                                        ?: entity.sizeBytes.takeUnless { entity.isEncrypted }
                                    if (expectedSize != null && expectedSize != remote.sizeBytes)
                                        return@async HealthIssue(entity.name, "Remote size mismatch")
                                }
                                null
                            } }.awaitAll()
                        }
                    }
                    verified += results.count { it == null }
                    issues = issues + results.filterNotNull()
                    processed += results.size
                }
                status = if (issues.isEmpty()) "All indexed files passed the metadata check." else "Scan finished. Review unverified items before rebuilding the index."
            } catch (e: CancellationException) { status = "Scan stopped."; throw e }
            catch (_: Exception) { status = "Scan interrupted. Check your active drive and connection." }
            finally { running = false }
        }
    }
    Dialog(onDismissRequest = { job?.cancel(); onClose() }, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)) {
        Scaffold(topBar = { TopAppBar(title = { Text("Backup health") }, actions = {
            TextButton(onClick = { job?.cancel(); onClose() }) { Text("Close") }
        }) }) { padding ->
            LazyColumn(Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item {
                    Text(status)
                    if (running && total == 0) LinearProgressIndicator(Modifier.fillMaxWidth())
                    else if (total > 0) LinearProgressIndicator(progress = { processed.toFloat() / total }, modifier = Modifier.fillMaxWidth())
                    Text("$processed / $total checked · $verified verified · ${issues.size} need review")
                    Text("Metadata check only. It does not download and hash file contents or prove that unverified messages are deleted.", style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(enabled = !running && chat != null, onClick = ::start) { Text("Check backups") }
                        if (running) TextButton(onClick = { job?.cancel() }) { Text("Stop") }
                    }
                }
                items(issues) { issue ->
                    OutlinedCard(Modifier.fillMaxWidth()) { Column(Modifier.padding(12.dp)) {
                        Text(issue.name, style = MaterialTheme.typography.titleSmall)
                        Text(issue.reason)
                    } }
                }
                item { Text("To repair an index, use Settings → Account → Rebuild index from Telegram after checking your connection. Never delete your originals based on this check.") }
            }
        }
    }
}
