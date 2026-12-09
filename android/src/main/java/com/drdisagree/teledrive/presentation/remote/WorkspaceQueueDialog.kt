package com.drdisagree.teledrive.presentation.remote

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.work.WorkManager
import com.drdisagree.teledrive.core.remote.WorkspaceBatch
import com.drdisagree.teledrive.core.remote.WorkspaceQueue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

@Composable
internal fun WorkspaceQueueDialog(queue: WorkspaceQueue, onClose: () -> Unit) {
    val context = LocalContext.current
    var jobs by remember { mutableStateOf<List<WorkspaceBatch>>(emptyList()) }
    var states by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var status by remember { mutableStateOf("") }
    val manager = remember(context) { WorkManager.getInstance(context) }
    LaunchedEffect(queue) {
        while (true) {
            val data = withContext(Dispatchers.IO) {
                val records = queue.list()
                records to records.associate { job ->
                    val info = manager.getWorkInfosForUniqueWork(WorkspaceQueue.workName(job.id)).get()
                        .firstOrNull { !it.state.isFinished }
                    val bytes = info?.progress?.getLong("bytes", -1) ?: -1
                    val total = info?.progress?.getLong("total", -1) ?: -1
                    val state = info?.state?.name ?: if (job.index == job.items.size) "COMPLETE" else "PAUSED / RETRY"
                    job.id to (state + if (bytes >= 0 && total >= 0) " · $bytes / $total bytes" else "")
                }
            }
            jobs = data.first
            states = data.second
            delay(1500)
        }
    }
    AlertDialog(onDismissRequest = onClose, title = { Text("Persistent SFTP transfers") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Approved jobs remain on this device. Resume a paused job or retry a blocked transfer after correcting the problem.")
            if (jobs.isEmpty()) Text("No saved transfers.")
            LazyColumn(Modifier.heightIn(max = 420.dp)) {
                items(jobs, key = { it.id }) { job ->
                    Column(Modifier.padding(vertical = 8.dp)) {
                        Text(if (job.upload) "Upload" else "Download", style = MaterialTheme.typography.titleMedium)
                        Text("${job.index}/${job.items.size} · ${states[job.id].orEmpty()}")
                        Text(job.message, style = MaterialTheme.typography.bodySmall)
                        LinearProgressIndicator(progress = { job.index.toFloat() / job.items.size }, modifier = Modifier.fillMaxWidth())
                        Row {
                            if (job.index < job.items.size) {
                                TextButton(enabled = states[job.id]?.startsWith("PAUSED") == true, onClick = { WorkspaceQueue.enqueue(context, job.id); status = "Transfer queued" }) { Text("Resume / retry") }
                                TextButton(enabled = states[job.id]?.startsWith("PAUSED") == false, onClick = { WorkspaceQueue.pause(context, job.id); status = "Pause requested" }) { Text("Pause") }
                            } else TextButton(onClick = { runCatching { queue.forgetCompleted(job.id) }; status = "Record removed" }) { Text("Clear record") }
                        }
                    }
                    HorizontalDivider()
                }
            }
            if (status.isNotEmpty()) Text(status)
        } }, confirmButton = { TextButton(onClick = onClose) { Text("Close") } })
}
