package com.drdisagree.teledrive.presentation.sharing

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.drdisagree.teledrive.core.sharing.ShareLink
import com.drdisagree.teledrive.core.sharing.TunnelCredentials
import com.drdisagree.teledrive.core.crypto.CredentialCipher
import org.koin.compose.koinInject
import com.drdisagree.teledrive.core.sharing.ShareRecovery
import com.drdisagree.teledrive.core.sharing.ShareStore
import com.drdisagree.teledrive.core.sharing.ShareServerService
import com.drdisagree.teledrive.domain.repository.FileRepository
import com.drdisagree.teledrive.presentation.components.QrCode
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import kotlinx.coroutines.*

private val expiryFormatter = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm").withResolverStyle(ResolverStyle.STRICT)
internal fun parseShareExpiry(value: String): Long? = runCatching {
    LocalDateTime.parse(value.trim(), expiryFormatter).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
}.getOrNull()?.takeIf { it > System.currentTimeMillis() }
internal fun formatShareExpiry(value: Long): String =
    expiryFormatter.format(Instant.ofEpochMilli(value).atZone(ZoneId.systemDefault()))

private data class LinkItem(val link: ShareLink, val name: String, val available: Boolean, val remaining: Int?)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SharedLinksScreen(
    store: ShareStore, recovery: ShareRecovery, files: FileRepository, chatId: Long?,
    recoveryMessage: String, onRetry: () -> Unit, onServer: () -> Unit, onEdit: (String) -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val cipher = koinInject<CredentialCipher>()
    val credentials = remember(context, cipher) { TunnelCredentials(context.applicationContext, cipher) }
    var rows by remember { mutableStateOf(emptyList<LinkItem>()) }
    var address by remember { mutableStateOf<String?>(null) }
    var filter by remember { mutableStateOf("All") }
    var query by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var feedback by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var revision by remember { mutableIntStateOf(0) }
    var confirm by remember { mutableStateOf<LinkItem?>(null) }
    var qr by remember { mutableStateOf<String?>(null) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(1000); now = System.currentTimeMillis() } }
    LaunchedEffect(chatId, revision) {
        if (chatId == null) { rows = emptyList(); address = null; return@LaunchedEffect }
        try {
            val result = withContext(Dispatchers.IO) {
                val links = store.list(chatId)
                val indexed = links.map { it.fileId }.distinct().chunked(400)
                    .flatMap { files.getFiles(it) }.associateBy { it.id }
                store.baseUrl() to links.map { link ->
                    val file = indexed[link.fileId]
                    LinkItem(link, file?.name ?: link.displayName ?: "Unavailable file",
                        file?.let(link::matches) == true, store.remaining(link))
                }.sortedBy { it.name.lowercase() }
            }
            address = result.first
            rows = result.second
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { error = "Could not load links." }
    }
    fun state(item: LinkItem): String = when {
        item.link.revoked -> "Revoked"
        item.link.expires != 0L && item.link.expires <= now -> "Expired"
        !item.available -> "Unavailable"
        store.remaining(item.link) == 0 -> "Limit reached"
        else -> "Active"
    }
    fun share(item: LinkItem, showQr: Boolean) {
        val drive = chatId ?: return
        val base = address ?: return
        if (busy || state(item) != "Active") return
        busy = true
        error = null
        feedback = null
        scope.launch {
            try {
                check(store.active(item.link.token) == item.link && store.baseUrl() == base)
                val public = store.cloudflare
                val connected = if (public) {
                    feedback = "Connecting to Cloudflare automatically…"
                    ShareServerService.ensureCloudflare(context, drive, base, credentials)
                    ShareServerService.awaitCloudflare(base)
                } else false
                if (public) check(connected || ShareServerService.isCloudflareConnecting(base))
                check(store.activeChat == drive && store.active(item.link.token) == item.link)
                val url = "$base/s/${item.link.token}" + if (!item.link.policy.allowDownload) "/preview" else ""
                if (showQr) qr = url else context.getSystemService(ClipboardManager::class.java)
                    .setPrimaryClip(ClipData.newPlainText("TeleDrive share link", url))
                feedback = if (public && !connected) "Link ready; Cloudflare is still reconnecting."
                    else if (showQr) "QR code ready." else "Link copied."
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                error = if (store.pendingRevocations(drive).isNotEmpty()) "Retry failed revocations before sharing."
                    else "Could not prepare link. Check connection and saved Cloudflare setup."
                feedback = null
            } finally { busy = false }
        }
    }
    val visible = rows.filter { (filter == "All" || state(it) == filter) &&
        it.name.contains(query.trim(), ignoreCase = true) }
    Dialog(onDismissRequest = { if (!busy) onClose() }, properties = DialogProperties(usePlatformDefaultWidth = false,
        dismissOnBackPress = !busy, dismissOnClickOutside = false)) {
        Scaffold(topBar = { TopAppBar(title = { Text("Shared links") },
            actions = { TextButton(enabled = !busy, onClick = onClose) { Text("Close") } }) }) { padding ->
            LazyColumn(Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item {
                    Text(recoveryMessage)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(enabled = !busy, onClick = {
                            if (chatId == null) onRetry() else {
                                busy = true
                                scope.launch {
                                    try { withContext(Dispatchers.IO) { recovery.restore(chatId) }; revision++; error = null }
                                    catch (e: CancellationException) { throw e }
                                    catch (_: Exception) { error = "Refresh failed. Existing links retained." }
                                    finally { busy = false }
                                }
                            }
                        }) { Text("Refresh") }
                        TextButton(enabled = !busy, onClick = onServer) { Text("Sharing server") }
                    }
                    OutlinedTextField(query, { query = it }, label = { Text("Search links") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth())
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("All","Active","Expired","Revoked","Limit reached","Unavailable").forEach { choice ->
                            FilterChip(filter == choice, { filter = choice }, label = { Text("$choice (${rows.count { choice == "All" || state(it) == choice }})") })
                        }
                    }
                    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    feedback?.let { Text(it) }
                }
                if (visible.isEmpty()) item { Text("No matching sharing links.") }
                items(visible, key = { it.link.token }) { item ->
                    val link = item.link
                    val status = state(item)
                    val url = address?.let { "$it/s/${link.token}" }
                    OutlinedCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(item.name, style = MaterialTheme.typography.titleMedium)
                            Text("$status · ${if (link.policy.passwordProtected) "Password protected" else "Bearer link"}")
                            Text(if (link.expires == 0L) "Never expires" else "Expires: ${formatShareExpiry(link.expires)}")
                            Text(when {
                                link.policy.requiresSession -> "View once · one browser session"
                                !link.policy.allowDownload -> "Preview only"
                                link.policy.maxDownloads == 1 -> "Single download"
                                else -> "Unlimited access"
                            })
                            store.remaining(link)?.let { Text(if (link.policy.requiresSession) (if (it == 0) "Session claimed" else "Session available") else "$it of ${link.policy.maxDownloads} download starts remaining") }
                            if (link.policy.passwordProtected && !store.cloudflare) Text("HTTPS sharing required.")
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                if (status == "Active" && url != null && (!link.policy.passwordProtected || store.cloudflare)) {
                                    TextButton(enabled = !busy, onClick = { share(item, false) }) { Text("Copy") }
                                    TextButton(enabled = !busy, onClick = { share(item, true) }) { Text("QR") }
                                }
                                if (item.available && !link.revoked) TextButton(enabled = !busy, onClick = { onEdit(link.fileId) }) { Text("Edit") }
                                if (!link.revoked) TextButton(enabled = !busy, onClick = { confirm = item }) { Text("Revoke") }
                            }
                        }
                    }
                }
            }
        }
        confirm?.let { item ->
            AlertDialog(onDismissRequest = { confirm = null }, title = { Text("Revoke link?") },
                text = { Text("The link for ${item.name} will stop working. The Telegram file and phone original are kept.") },
                confirmButton = { TextButton(onClick = {
                    confirm = null
                    if (chatId != null) {
                        busy = true
                        scope.launch {
                            try { withContext(Dispatchers.IO) { recovery.revokeToken(chatId, item.link.token) }; revision++; error = null }
                            catch (e: CancellationException) { throw e }
                            catch (_: Exception) { ShareServerService.stopForRevocation(context, chatId, setOf(item.link.token)); error = "Revocation failed. Server stopped for safety. Retry online." }
                            finally { busy = false }
                        }
                    }
                }) { Text("Revoke") } },
                dismissButton = { TextButton(onClick = { confirm = null }) { Text("Cancel") } })
        }
        qr?.let { url ->
            AlertDialog(onDismissRequest = { qr = null }, title = { Text("Share QR code") },
                text = { Column { QrCode(url, "Share link QR", Modifier.fillMaxWidth()); Text("Anyone with this code has the link. Password rules still apply.") } },
                confirmButton = { TextButton(onClick = { qr = null }) { Text("Done") } })
        }
    }
}
