package com.drdisagree.teledrive.presentation.accounts

import android.app.Activity
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.drdisagree.teledrive.TeleDriveApplication
import com.drdisagree.teledrive.core.accounts.AccountProfile
import com.drdisagree.teledrive.core.accounts.AccountProfiles
import com.drdisagree.teledrive.core.accounts.ProfileRuntime
import com.drdisagree.teledrive.core.telegram.TelegramAuthState
import com.drdisagree.teledrive.domain.repository.TelegramAuthRepository
import com.drdisagree.teledrive.presentation.platform.AccountActions
import com.drdisagree.teledrive.presentation.platform.LocalAccountActions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject

@Composable
internal fun ProvideAccounts(content: @Composable () -> Unit) {
    val activity = LocalActivity.current
    val context = LocalContext.current
    val app = context.applicationContext as TeleDriveApplication
    val registry = remember(app) { AccountProfiles(app) }
    val auth = koinInject<TelegramAuthRepository>()
    val authState by auth.authState.collectAsStateWithLifecycle()
    var profiles by remember { mutableStateOf(registry.read()) }
    var chooser by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(authState) {
        if (authState == TelegramAuthState.Ready && !ProfileRuntime.switching) {
            val user = auth.getCurrentUser().getOrNull()
            if (user != null && !ProfileRuntime.switching) {
                profiles = withContext(Dispatchers.IO) {
                    registry.identify(ProfileRuntime.id, user)
                    registry.read()
                }
            }
        }
    }
    fun activate(target: String?) {
        val host = activity ?: return
        if (busy || ProfileRuntime.switching) return
        busy = true
        error = null
        scope.launch {
            try {
                val id = target ?: withContext(Dispatchers.IO) { registry.add() }
                if (id != ProfileRuntime.id) app.switchAccount(host, id)
                else busy = false
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                busy = false
                error = "Could not switch accounts. Reopen TeleDrive and try again."
            }
        }
    }
    val active = profiles.accounts.first { it.id == ProfileRuntime.id }
    CompositionLocalProvider(LocalAccountActions provides AccountActions(
        count = profiles.accounts.size,
        activeName = active.name,
        add = { adding = true },
        switch = { chooser = true }
    ), content = content)

    if (chooser && !adding && !busy) AlertDialog(
        onDismissRequest = { chooser = false },
        title = { Text("Switch account") },
        text = {
            LazyColumn(Modifier.heightIn(max = 380.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(profiles.accounts, key = { it.id }) { account ->
                    ProfileRow(account, account.id == ProfileRuntime.id) {
                        if (account.id == ProfileRuntime.id) chooser = false else activate(account.id)
                    }
                }
                item {
                    TextButton(onClick = { adding = true }, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Filled.PersonAdd, null)
                        Text("  Add account")
                    }
                }
                item { Text("Each account has its own drive, settings and transfer queue. Only the selected account runs background backup and sharing.", style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = { TextButton(onClick = { chooser = false }) { Text("Close") } }
    )
    if (adding && !busy) AlertDialog(
        onDismissRequest = { adding = false },
        title = { Text("Add Telegram account") },
        text = { Text("Start a fresh setup with your API ID, API hash and another Telegram login. Existing accounts and their files stay saved. Switching pauses the current account's background transfers and stops its sharing server.") },
        confirmButton = { FilledTonalButton(onClick = { activate(null) }) { Text("Add account") } },
        dismissButton = { TextButton(onClick = { adding = false }) { Text("Cancel") } }
    )
    if (busy) AlertDialog(
        onDismissRequest = {},
        title = { Text("Switching account") },
        text = { Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            CircularProgressIndicator(Modifier.size(28.dp))
            Text("Saving your current session…")
        } },
        confirmButton = {},
        properties = androidx.compose.ui.window.DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false)
    )
    error?.let { message -> AlertDialog(
        onDismissRequest = { error = null },
        title = { Text("Account switch unavailable") },
        text = { Text(message) },
        confirmButton = { TextButton(onClick = { error = null }) { Text("Close") } }
    ) }
}

@Composable
private fun ProfileRow(profile: AccountProfile, active: Boolean, onClick: () -> Unit) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer
    ) {
        Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Icons.Filled.AccountCircle, null, modifier = Modifier.size(42.dp))
            Column(Modifier.weight(1f)) {
                Text(profile.name, style = MaterialTheme.typography.titleSmall)
                Text(if (active) "${profile.subtitle} · Active" else profile.subtitle,
                    style = MaterialTheme.typography.bodySmall)
            }
            if (active) Icon(Icons.Filled.CheckCircle, "Active account", tint = MaterialTheme.colorScheme.primary)
        }
    }
}
