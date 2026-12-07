package com.drdisagree.teledrive.presentation.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.drdisagree.teledrive.domain.model.AppTheme
import com.drdisagree.teledrive.domain.model.HomeEmblem
import com.drdisagree.teledrive.presentation.theme.ProEmblem
import com.drdisagree.teledrive.presentation.theme.themePalette

val LocalLauncherEmblemAction = staticCompositionLocalOf<((HomeEmblem) -> Boolean)?> { null }

@Composable
internal fun ProAppearance(theme: AppTheme, emblem: HomeEmblem, onTheme: (AppTheme)->Unit, onEmblem: (HomeEmblem)->Unit) {
    val applyLauncher = LocalLauncherEmblemAction.current
    var launcherMessage by remember { mutableStateOf("") }
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text("APPEARANCE", style = MaterialTheme.typography.titleMedium)
        Text("Customize the look and feel of TeleDrive Pro.", style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(8.dp))
        Text("THEME", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        AppTheme.entries.forEach { choice ->
            val colors = themePalette(choice)
            Surface(
                modifier = Modifier.fillMaxWidth().clickable { onTheme(choice) },
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = if (theme == choice) BorderStroke(1.dp, MaterialTheme.colorScheme.primary) else null
            ) {
                Row(Modifier.padding(horizontal = 9.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.size(48.dp,34.dp).clip(RoundedCornerShape(8.dp)).background(colors.background).padding(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Box(Modifier.fillMaxWidth(.7f).height(6.dp).background(colors.primary,RoundedCornerShape(3.dp)))
                        Box(Modifier.fillMaxWidth().height(8.dp).background(colors.surfaceContainerHighest,RoundedCornerShape(3.dp)))
                        Box(Modifier.fillMaxWidth(.85f).height(6.dp).background(colors.onSurfaceVariant,RoundedCornerShape(3.dp)))
                    }
                    Column(Modifier.weight(1f)) {
                        Text(choice.label, style=MaterialTheme.typography.titleSmall)
                        Text(choice.description, style=MaterialTheme.typography.bodySmall, color=MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    RadioButton(selected=theme==choice,onClick=null, modifier=Modifier.size(24.dp))
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Text("HOME EMBLEM", style=MaterialTheme.typography.labelLarge, color=MaterialTheme.colorScheme.primary)
        Text("Choose your in-app logo independently of the theme.",style=MaterialTheme.typography.bodySmall)
        HomeEmblem.entries.chunked(3).forEach { choices ->
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                choices.forEach { choice ->
                    Surface(Modifier.weight(1f).clickable { onEmblem(choice) },
                        shape=MaterialTheme.shapes.medium, color=MaterialTheme.colorScheme.surfaceContainerLow,
                        border=BorderStroke(1.dp,if(emblem==choice) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant)) {
                        Column(Modifier.padding(8.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                            ProEmblem(Modifier.size(48.dp),choice)
                            Text(choice.label,style=MaterialTheme.typography.labelSmall, textAlign=androidx.compose.ui.text.style.TextAlign.Center)
                            RadioButton(selected=emblem==choice,onClick=null,modifier=Modifier.size(24.dp))
                        }
                    }
                }
            }
        }
        if (applyLauncher != null) {
            OutlinedButton(onClick = {
                launcherMessage = if (applyLauncher(emblem)) "Launcher icon updated. Your launcher may take a moment to refresh." else "Could not change the launcher icon."
            }, modifier = Modifier.fillMaxWidth()) { Text("Apply selected emblem to launcher") }
            if (launcherMessage.isNotBlank()) Text(launcherMessage, style=MaterialTheme.typography.bodySmall)
            Text("Launcher icon is device-wide; in-app emblems are saved separately for each account.",style=MaterialTheme.typography.bodySmall)
        }
    }
}
