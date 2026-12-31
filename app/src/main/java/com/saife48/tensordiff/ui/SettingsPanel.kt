package com.saife48.tensordiff.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.saife48.tensordiff.engine.MemorySnapshot
import com.saife48.tensordiff.engine.SystemMonitor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

/**
 * Collapsible settings card with the optional-feature toggles and the
 * lightweight system resource monitor.
 */
@Composable
fun SettingsPanel(
    showPreview: Boolean,
    autoHistory: Boolean,
    backgroundGeneration: Boolean,
    systemMonitor: Boolean,
    autoModelProfiles: Boolean,
    showInfoIcons: Boolean,
    onToggle: (String, Boolean) -> Unit
) {
    var monitorExpanded by remember { mutableStateOf(false) }
    var snapshot by remember { mutableStateOf<MemorySnapshot?>(null) }

    // Extremely lightweight polling: only while the monitor section is
    // expanded AND the monitor feature is on. A few small procfs reads
    // every 3 seconds.
    LaunchedEffect(monitorExpanded, systemMonitor) {
        if (monitorExpanded && systemMonitor) {
            while (isActive) {
                snapshot = withContext(Dispatchers.IO) { SystemMonitor.snapshot() }
                delay(3000)
            }
        } else {
            snapshot = null
        }
    }

    Column {
        ToggleRow(
            "Show image preview",
            "Hide the on-screen preview while generating. Generation continues normally and " +
                "results are still saved to history.",
            showInfoIcons,
            showPreview
        ) { v -> onToggle("show_preview", v) }

        ToggleRow(
            "Auto-save history",
            "Automatically keep every generated image plus its full metadata in the history " +
                "section (app-private storage, kept across app updates).",
            showInfoIcons,
            autoHistory
        ) { v -> onToggle("auto_history", v) }

        ToggleRow(
            "Keep generating in background",
            "Run generation through a foreground service with a wake lock so it continues " +
                "while the app is in the background or the screen is locked. Shows a " +
                "notification with progress.",
            showInfoIcons,
            backgroundGeneration
        ) { v -> onToggle("background_generation", v) }

        ToggleRow(
            "System resource monitor",
            "Show total/used/available RAM plus zRAM and swap figures. Reading procfs files " +
                "a few times per minute — negligible cost. Expand below.",
            showInfoIcons,
            systemMonitor
        ) { v -> onToggle("system_monitor", v) }

        ToggleRow(
            "Auto-apply model profiles",
            "When you pick a model, apply the settings you previously saved for that model.",
            showInfoIcons,
            autoModelProfiles
        ) { v -> onToggle("auto_model_profiles", v) }

        ToggleRow(
            "Show help icons",
            "Show the small '?' icons next to settings that explain what each one does.",
            showInfoIcons,
            showInfoIcons
        ) { v -> onToggle("show_info_icons", v) }

        if (systemMonitor) {
            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { monitorExpanded = !monitorExpanded }
                    .padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    if (monitorExpanded) "▾ System resources" else "▸ System resources",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            AnimatedVisibility(visible = monitorExpanded) {
                Column {
                    val s = snapshot
                    if (s != null) {
                        Text(s.ramText(), style = MaterialTheme.typography.bodySmall)
                        Text(s.swapText(), style = MaterialTheme.typography.bodySmall)
                        Text(s.zramText(), style = MaterialTheme.typography.bodySmall)
                        Text(s.rootText(), style = MaterialTheme.typography.bodySmall)
                    } else {
                        Text(
                            "Reading /proc…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ToggleRow(
    title: String,
    info: String,
    showInfo: Boolean,
    checked: Boolean,
    onChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.bodyMedium)
                if (showInfo) InfoIcon(info)
            }
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
