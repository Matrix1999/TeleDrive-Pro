package com.drdisagree.teledrive.presentation.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Share
import androidx.compose.foundation.clickable
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import com.drdisagree.teledrive.presentation.components.DatabaseIcon
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.drdisagree.teledrive.presentation.common.Formatters
import com.drdisagree.teledrive.presentation.theme.ProEmblem

@Composable
internal fun ProHomeBanner(
    totalFiles: Int, remoteBytes: Long, backedUp: Int, pending: Int,
    onOpenTransfers: () -> Unit, onBackup: () -> Unit, supportsBackup: Boolean,
    onFileAction: (String) -> Unit, onArchive: () -> Unit
) {
    val colors=MaterialTheme.colorScheme
    Column(verticalArrangement=Arrangement.spacedBy(10.dp)) {
        Column(Modifier.fillMaxWidth().padding(vertical=4.dp), horizontalAlignment=Alignment.CenterHorizontally) {
            ProEmblem(Modifier.size(100.dp))
            Row(verticalAlignment=Alignment.CenterVertically) {
                Text("TELEDRIVE",style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.Black)
                Spacer(Modifier.width(6.dp))
                Text("PRO",style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.Black,color=colors.primary)
            }
            Text("CLOUD DRIVE  ·  BACKUP  ·  SHARE",style=MaterialTheme.typography.labelSmall,color=colors.onSurfaceVariant)
        }
        OutlinedCard(Modifier.fillMaxWidth(), colors=CardDefaults.outlinedCardColors(containerColor=colors.surface),
            border=BorderStroke(1.dp,colors.outlineVariant), shape=MaterialTheme.shapes.medium) {
            Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                    Icon(DatabaseIcon,null,tint=colors.primary, modifier=Modifier.size(30.dp))
                    Column(Modifier.weight(1f)) {
                        Text("STORAGE",style=MaterialTheme.typography.titleSmall,fontWeight=FontWeight.Bold)
                        Text("$totalFiles indexed files",style=MaterialTheme.typography.bodySmall)
                    }
                    Text(Formatters.bytes(remoteBytes),style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
                }
                val denominator=backedUp+pending
                if(denominator>0) {
                    LinearProgressIndicator(progress={backedUp.toFloat()/denominator},modifier=Modifier.fillMaxWidth(), trackColor=colors.outlineVariant.copy(alpha=.18f))
                    Text("$backedUp backed up · $pending pending",style=MaterialTheme.typography.labelSmall)
                }
            }
        }
        Text("QUICK ACTIONS",style=MaterialTheme.typography.titleSmall,fontWeight=FontWeight.Bold)
        val actions = listOf(
            Triple("Upload",Icons.Filled.CloudUpload,{onFileAction("upload")}),
            Triple("Download",Icons.Filled.CloudDownload,{onFileAction("download")}),
            Triple(if(supportsBackup) "Backup" else "Transfers",Icons.Filled.Sync,if(supportsBackup) onBackup else onOpenTransfers),
            Triple("Copy link",Icons.Filled.Link,{onFileAction("link")}),
            Triple("Share",Icons.Filled.Share,{onFileAction("share")}),
            Triple("New folder",Icons.Filled.CreateNewFolder,{onFileAction("folder")}),
            Triple("Archive",Icons.Filled.Archive,onArchive),
            Triple("Transfers",Icons.Filled.SwapVert,onOpenTransfers)
        )
        actions.chunked(4).forEach { row ->
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                row.forEach { (name,icon,action) ->
                    Surface(Modifier.weight(1f).clickable(onClick=action), shape=MaterialTheme.shapes.small,
                        color=colors.surface,border=BorderStroke(1.dp,colors.outlineVariant)) {
                        Column(Modifier.padding(vertical=10.dp,horizontal=2.dp),horizontalAlignment=Alignment.CenterHorizontally,
                            verticalArrangement=Arrangement.spacedBy(5.dp)) {
                            Icon(icon,null,tint=colors.primary,modifier=Modifier.size(24.dp))
                            Text(name,style=MaterialTheme.typography.labelSmall,textAlign=TextAlign.Center,maxLines=2)
                        }
                    }
                }
            }
        }
    }
}
