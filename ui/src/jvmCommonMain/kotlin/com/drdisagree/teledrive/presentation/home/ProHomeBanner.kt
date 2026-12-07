package com.drdisagree.teledrive.presentation.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Storage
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
    onOpenTransfers: () -> Unit, onChooseFolders: () -> Unit, supportsBackup: Boolean
) {
    val colors=MaterialTheme.colorScheme
    OutlinedCard(
        Modifier.fillMaxWidth(),
        colors=CardDefaults.outlinedCardColors(containerColor=colors.surfaceContainerLow),
        border=BorderStroke(1.dp,colors.outlineVariant)
    ) {
        Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(colors.primary.copy(alpha=.16f),colors.surfaceContainerLow))).padding(16.dp),
            horizontalAlignment=Alignment.CenterHorizontally, verticalArrangement=Arrangement.spacedBy(10.dp)) {
            ProEmblem(Modifier.size(94.dp))
            Row(verticalAlignment=Alignment.CenterVertically) {
                Text("TELEDRIVE",style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.Black)
                Spacer(Modifier.width(6.dp))
                Text("PRO",style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.Black,color=colors.primary)
            }
            Text("CLOUD DRIVE  ·  BACKUP  ·  SHARE",style=MaterialTheme.typography.labelSmall,color=colors.onSurfaceVariant)
            HorizontalDivider(color=colors.outlineVariant)
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Filled.Storage,null,tint=colors.primary)
                Column(Modifier.weight(1f)) {
                    Text("Cloud storage",style=MaterialTheme.typography.titleSmall)
                    Text("$totalFiles files indexed",style=MaterialTheme.typography.bodySmall,color=colors.onSurfaceVariant)
                }
                Text(Formatters.bytes(remoteBytes),style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
            }
            val denominator=backedUp+pending
            if(denominator>0) {
                LinearProgressIndicator(progress={backedUp.toFloat()/denominator},modifier=Modifier.fillMaxWidth())
                Text("$backedUp backed up · $pending pending",style=MaterialTheme.typography.bodySmall,color=colors.onSurfaceVariant)
            }
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                if (supportsBackup) FilledTonalButton(onClick=onChooseFolders,modifier=Modifier.weight(1f)) {
                    Icon(Icons.Filled.CloudUpload,null,modifier=Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp)); Text("Backup")
                }
                OutlinedButton(onClick=onOpenTransfers,modifier=Modifier.weight(1f)) { Text("Transfers") }
            }
        }
    }
}
