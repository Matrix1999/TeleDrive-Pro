package com.drdisagree.teledrive.presentation.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.drdisagree.teledrive.data.repository.CloudDeletionPhase
import com.drdisagree.teledrive.data.repository.CloudDeletionProgress

@Composable
fun CloudDeletionProgressDialog(progress: CloudDeletionProgress, onClose: () -> Unit) {
    val complete = !progress.running && progress.message == null && progress.failed == 0 && progress.remaining == 0
    AlertDialog(
        onDismissRequest = { if (!progress.running) onClose() },
        properties = DialogProperties(dismissOnBackPress = !progress.running, dismissOnClickOutside = !progress.running),
        icon = { Icon(DatabaseIcon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(36.dp)) },
        title = { Text(if (progress.running) "Deleting Telegram backups" else if (complete) "Deletion complete" else "Deletion result") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(when (progress.phase) {
                    CloudDeletionPhase.PREPARING -> "Preparing files and protecting local originals…"
                    CloudDeletionPhase.DELETING -> "Waiting for Telegram to confirm each deletion."
                    CloudDeletionPhase.FINALIZING -> "Updating the cloud folder index…"
                    CloudDeletionPhase.FINISHED -> progress.message ?: if (complete) "All selected backups removed." else "Some backups were not deleted."
                })
                if (progress.total > 0) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("${progress.processed} of ${progress.total} processed")
                        Text("${(progress.fraction * 100).toInt()}%")
                    }
                    LinearProgressIndicator(progress = { progress.fraction }, modifier = Modifier.fillMaxWidth())
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Deleted: ${progress.removed}")
                        Text("Failed: ${progress.failed}", color = if (progress.failed > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
                    }
                    Text("Remaining: ${progress.remaining}")
                } else if (progress.running) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                progress.currentName?.let {
                    Text("Current file", style = MaterialTheme.typography.labelMedium)
                    Text(it, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Text("Phone originals are not deleted.", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            if (!progress.running) TextButton(onClick = onClose) { Text("Done") }
        }
    )
}
