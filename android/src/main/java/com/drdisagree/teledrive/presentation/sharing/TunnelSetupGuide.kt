package com.drdisagree.teledrive.presentation.sharing

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.drdisagree.teledrive.core.sharing.ShareStore
import com.drdisagree.teledrive.presentation.common.openLink

/** Standalone beginner guide; all artwork uses scalable Material vector paths. */
@Composable
internal fun TunnelSetupGuide(
    recoveryReady: Boolean,
    hostname: String?,
    onRecovery: () -> Unit,
    onConfigure: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val serviceUrl = "http://127.0.0.1:${ShareStore.PORT}"
    val example = hostname ?: "https://files.example.com"
    var copied by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Filled.Cloud, contentDescription = null, tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(36.dp))
                Column {
                    Text("Cloudflare tunnel setup")
                    Text("Beginner guide · No Termux", style = MaterialTheme.typography.labelMedium)
                }
            }
        },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = MaterialTheme.shapes.large) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                            Icon(Icons.Filled.PhoneAndroid, null, modifier = Modifier.size(30.dp))
                            Icon(Icons.Filled.Link, null, modifier = Modifier.size(28.dp))
                            Icon(Icons.Filled.Cloud, null, modifier = Modifier.size(32.dp))
                            Icon(Icons.Filled.Link, null, modifier = Modifier.size(28.dp))
                            Icon(Icons.Filled.Language, null, modifier = Modifier.size(30.dp))
                        }
                        Text("Your phone → Cloudflare → recipient", style = MaterialTheme.typography.titleSmall)
                        Text("Use one public hostname for all shared files. Your phone supplies the files; the tunnel does not host a separate copy.")
                    }
                }
                Text("Before you begin: sign in to Telegram, select your private drive, and have a domain active in your Cloudflare account. A Cloudflare account alone does not provide a custom domain.")
                GuideStep(1, Icons.Filled.Lock, "Protect sharing recovery",
                    "Create a recovery passphrase if this is your first setup. If you already have a backup, restore it using the original passphrase. Keep it somewhere safe. Upload encryption can stay off.") {
                    if (recoveryReady) Text("Recovery ready", color = MaterialTheme.colorScheme.primary)
                    else FilledTonalButton(onClick = onRecovery) { Text("Set or restore passphrase") }
                }
                GuideStep(2, Icons.Filled.Cloud, "Create a managed tunnel",
                    "Open the Cloudflare dashboard in your browser. Go to Networking → Tunnels → Create a tunnel. Choose cloudflared if asked, give it a name, and create it. If you already have a tunnel, select that one instead.") {
                    FilledTonalButton(onClick = { openLink(context, "https://one.dash.cloudflare.com/") }) {
                        Text("Open Cloudflare dashboard")
                    }
                }
                GuideStep(3, Icons.Filled.VpnKey, "Copy the connector token",
                    "Open the tunnel's connector installation instructions. Choose an available platform, then copy only the token after --token (not the installation command). This is a private tunnel credential, not your Cloudflare account API token or your recovery passphrase. You do not need to install anything in Termux.") {}
                GuideStep(4, Icons.Filled.Language, "Add your public hostname",
                    "Under the tunnel's Routes tab, choose Add route → Published application. Select your domain and a subdomain, leave the path empty, and point the HTTP service to this local address. Save the route.") {
                    Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerHighest) {
                        Column(Modifier.fillMaxWidth().padding(12.dp)) {
                            Text("Type: HTTP")
                            Text("Service URL", style = MaterialTheme.typography.labelMedium)
                            Text(serviceUrl, fontFamily = FontFamily.Monospace)
                            Text("Example hostname: $example", style = MaterialTheme.typography.bodySmall)
                            TextButton(onClick = {
                                context.getSystemService(ClipboardManager::class.java)
                                    .setPrimaryClip(ClipData.newPlainText("TeleDrive origin", serviceUrl))
                                copied = true
                            }) {
                                Icon(Icons.Filled.ContentCopy, null, modifier = Modifier.size(16.dp))
                                Text(if (copied) "  Copied" else "  Copy service URL")
                            }
                        }
                    }
                }
                GuideStep(5, Icons.Filled.CloudDone, "Connect inside TeleDrive",
                    "Return here, choose Cloudflare domain, enter your public hostname, paste the connector token, and tap Connect tunnel. If Cloudflare asks you to connect before adding a route, do this step first, then finish step 4. Wait for Connected to Cloudflare. The built-in terminal shows diagnostics and needs no external shell.") {
                    FilledTonalButton(onClick = onConfigure) { Text("Configure in TeleDrive") }
                }
                GuideStep(6, Icons.Filled.Link, "Create and test a download link",
                    "Select an uploaded file in Files → menu → Copy link → Copy Cloudflare link. Test it from another network. Keep the sharing service and internet connection running. For local sharing, choose Local network instead; recipients must be on the same LAN.") {}
                Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Moving to a new phone", style = MaterialTheme.typography.titleSmall)
                        Text("Sign in to the same Telegram account, select the same drive, restore the original recovery passphrase, and paste the same tunnel token again. Stop the old phone's connector first. The hostname and unrevoked, unexpired links can be recovered; the token is stored only on the device.")
                    }
                }
                Text("Troubleshooting: a disconnected tunnel needs a valid token and internet access. If connected but the public URL fails, check the hostname route, DNS and HTTP service address. A public link grants access to whoever has it until expiry or revocation.", style = MaterialTheme.typography.bodySmall)
                OutlinedButton(onClick = {
                    openLink(context, "https://developers.cloudflare.com/tunnel/get-started/")
                }, modifier = Modifier.fillMaxWidth()) { Text("Official Cloudflare instructions") }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } }
    )
}

@Composable
private fun GuideStep(
    number: Int, icon: ImageVector, title: String, description: String,
    action: @Composable () -> Unit
) {
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(40.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
                contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(22.dp))
            }
            Column(Modifier.weight(1f)) {
                Text("STEP $number", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                Text(title, style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(4.dp))
                Text(description, style = MaterialTheme.typography.bodyMedium)
                action()
            }
        }
    }
}
