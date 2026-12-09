package com.drdisagree.teledrive.presentation.settings

import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.AccountCircle
import com.drdisagree.teledrive.presentation.platform.LocalAccountActions
import androidx.compose.ui.graphics.vector.ImageVector
import com.drdisagree.teledrive.presentation.platform.LocalWebSharingActions
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.HealthAndSafety
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.drdisagree.teledrive.presentation.components.liftedTopAppBarColors
import com.drdisagree.teledrive.presentation.components.rememberToolbarLift
import com.drdisagree.teledrive.presentation.navigation.LocalBottomBarInset
import com.drdisagree.teledrive.presentation.platform.LocalPlatformCapabilities
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.common_back
import com.drdisagree.teledrive.resources.settings
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onBack: (() -> Unit)?,
    onOpenSection: (SettingsSectionType) -> Unit
) {
    var query by remember { mutableStateOf("") }
    val scrollState = rememberScrollState()
    val lifted by rememberToolbarLift(scrollState)

    Scaffold(
        topBar = {
            TopAppBar(
                colors = liftedTopAppBarColors(lifted),
                title = { Text(stringResource(Res.string.settings)) },
                navigationIcon = {
                    onBack?.let {
                        IconButton(onClick = it) {
                            Icon(
                                Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(Res.string.common_back)
                            )
                        }
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = padding.calculateTopPadding())
                .verticalScroll(scrollState)
        ) {
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(query, { query = it }, singleLine = true, label = { Text("Search settings") },
                leadingIcon = { Icon(Icons.Filled.Search, null) }, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp))
            Spacer(Modifier.height(8.dp))
            fun matches(vararg terms: String) = query.isBlank() || terms.any { it.contains(query.trim(), ignoreCase = true) }
            val capabilities = LocalPlatformCapabilities.current
            val hiddenSections = buildSet {
                if (!capabilities.supportsAutoBackup) add(SettingsSectionType.BACKUP)
                if (!capabilities.requiresPermissions) add(SettingsSectionType.PERMISSIONS)
            }
            val sharing = LocalWebSharingActions.current
            val accounts = LocalAccountActions.current
            val sectionLabels = SettingsSectionType.entries.map { Triple(it, stringResource(it.titleRes), stringResource(it.subtitleRes)) }
            SettingsGroup {
                if (accounts != null && matches("account", "Telegram profile", "add", "switch")) {
                    add { SectionRow("Add account", "Link another Telegram account", Icons.Filled.PersonAdd, accounts.add) }
                    if (accounts.count > 1) {
                        add { SectionRow("Switch account", "${accounts.activeName} · ${accounts.count} accounts",
                            Icons.Filled.AccountCircle, accounts.switch) }
                    }
                }
                sectionLabels.filterNot { it.first in hiddenSections }.forEach { (section, title, subtitle) ->
                    if (section == SettingsSectionType.ABOUT && sharing != null) {
                        if (matches("remote workspace", "VPS SFTP SSH server file manager")) {
                            sharing.openRemoteWorkspace?.let { open ->
                                add { SectionRow("Remote Workspace", "Browse and transfer VPS files over SFTP", Icons.Filled.CloudDownload, open) }
                            }
                        }
                        if (matches("remote inbox", "server receive file transfer WebSocket")) {
                            sharing.openRemoteInbox?.let { open ->
                                add { SectionRow("Remote inbox", "Receive files from an authorized server", Icons.Filled.CloudDownload, open) }
                            }
                        }
                        if (matches("shared links", "password expiry downloads QR revoke")) add {
                            SectionRow("Shared links", "Manage active, expired and revoked links", Icons.Filled.Link, sharing.openManager)
                        }
                        if (matches("private vault", "encrypted secret files")) add {
                            SectionRow("Private vault", "Separate passphrase-encrypted Telegram copies", Icons.Filled.HealthAndSafety, sharing.openVault)
                        }
                        if (matches("cloud tools", "batch rename duplicates tags playlists settings sync")) add {
                            SectionRow("Cloud tools", "Batch rename, duplicates, tags, playlists and settings recovery", Icons.Filled.CloudDownload, sharing.openTools)
                        }
                        if (matches("restore center", "download recovery category date folder")) add {
                            SectionRow("Restore center", "Plan and restore backed-up files to your phone", Icons.Filled.CloudDownload, sharing.openRestore)
                        }
                        if (matches("backup health", "integrity verify diagnostics missing")) add {
                            SectionRow("Backup health", "Check indexed Telegram files and parts", Icons.Filled.HealthAndSafety, sharing.openHealth)
                        }
                        if (matches("sharing server", "Cloudflare tunnel local network"))
                        add {
                            SectionRow(
                                title = "Sharing server",
                                subtitle = "Cloudflare tunnel, local network, download links",
                                icon = Icons.Filled.Language,
                                onClick = sharing.openSettings
                            )
                        }
                    }
                    if (matches(title, subtitle)) add { SectionRow(section = section, onClick = { onOpenSection(section) }) }
                }
            }
            Spacer(
                Modifier.height(
                    24.dp + padding.calculateBottomPadding() + LocalBottomBarInset.current
                )
            )
        }
    }
}

@Composable
private fun SectionRow(section: SettingsSectionType, onClick: () -> Unit) {
    SectionRow(stringResource(section.titleRes), stringResource(section.subtitleRes), section.icon, onClick)
}

@Composable
private fun SectionRow(title: String, subtitle: String, icon: ImageVector, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .background(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(22.dp),
                tint = MaterialTheme.colorScheme.onPrimaryContainer
            )
        }
        Spacer(Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
