package com.drdisagree.teledrive.presentation.platform

import com.drdisagree.teledrive.core.accounts.ProfileRuntime
import android.Manifest
import android.content.ContentResolver
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract.Contacts
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import com.drdisagree.teledrive.domain.repository.FileRepository
import com.drdisagree.teledrive.domain.repository.SettingsRepository
import com.drdisagree.teledrive.domain.repository.TransferRepository
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject

@Composable
internal fun AndroidContactsBackup() {
    val context = LocalContext.current
    val files = koinInject<FileRepository>()
    val settings = koinInject<SettingsRepository>()
    val transfers = koinInject<TransferRepository>()
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }

    fun backup() {
        if (busy) return
        busy = true
        message = null
        scope.launch {
            try {
                message = withContext(Dispatchers.IO) {
                    if (settings.preferences.first().storageChatId == null) {
                        return@withContext "Select a drive before backing up contacts."
                    }
                    val directory = File(ProfileRuntime.files(context), "contacts-backups").apply { mkdirs() }
                    val export = File.createTempFile("contacts-", ".vcf", directory)
                    var registered = false
                    try {
                        if (!writeContacts(context.contentResolver, export)) {
                            return@withContext "No contacts found."
                        }
                        val file = files.importLocalFile(export.absolutePath, null, "Contacts.vcf").getOrNull()
                            ?: return@withContext "Could not add the contacts file to your drive."
                        registered = true
                        if (transfers.enqueueUpload(file.id).isSuccess) {
                            "Contacts backup queued. Check Transfers for upload progress."
                        } else {
                            "Contacts file saved. Open Files to retry its upload."
                        }
                    } finally {
                        if (!registered) export.delete()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                message = "Could not export contacts. Check Contacts permission and try again."
            } finally {
                busy = false
            }
        }
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) backup() else message = "Contacts permission was not granted."
    }

    Column {
        OutlinedButton(
            onClick = { confirm = true },
            modifier = Modifier.fillMaxWidth(),
            enabled = !busy
        ) {
            Text(if (busy) "Exporting contacts…" else "Back up contacts")
        }
        message?.let { Text(it) }
    }

    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Back up contacts?") },
            text = { Text("Your Android contacts will be exported to a vCard file and uploaded to the selected Telegram drive.") },
            confirmButton = {
                TextButton(onClick = {
                    confirm = false
                    if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) ==
                        PackageManager.PERMISSION_GRANTED
                    ) backup() else permission.launch(Manifest.permission.READ_CONTACTS)
                }) { Text("Back up") }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } }
        )
    }
}

private fun writeContacts(resolver: ContentResolver, destination: File): Boolean {
    val cursor = checkNotNull(resolver.query(Contacts.CONTENT_URI, arrayOf(Contacts.LOOKUP_KEY), null, null, null))
    return cursor.use { contacts ->
        if (!contacts.moveToFirst()) return@use false
        destination.outputStream().buffered().use { output ->
            do {
                val uri = Uri.withAppendedPath(Contacts.CONTENT_VCARD_URI, contacts.getString(0))
                val card = checkNotNull(resolver.openAssetFileDescriptor(uri, "r"))
                card.createInputStream().use { input ->
                    check(input.copyTo(output) > 0)
                }
                output.write(byteArrayOf(13, 10))
            } while (contacts.moveToNext())
        }
        true
    }
}
