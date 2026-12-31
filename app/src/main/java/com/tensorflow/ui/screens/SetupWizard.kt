package com.tensorflow.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.tensorflow.MainViewModel
import com.tensorflow.engine.Prefs
import com.tensorflow.ui.theme.AppTheme

private val STEPS = listOf("Welcome", "Models", "Appearance", "Saving", "Ready")

@Composable
fun SetupWizardDialog(vm: MainViewModel, shell: AppShellState, onDismiss: () -> Unit) {
    val s = vm.state
    var step by remember { mutableIntStateOf(0) }
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier.fillMaxWidth().padding(8.dp),
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp
        ) {
            Column(Modifier.padding(20.dp)) {
                Text("TensorFlow · Setup", style = MaterialTheme.typography.headlineSmall)
                Text("Step ${step + 1} of ${STEPS.size}: ${STEPS[step]}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(12.dp))
                when (step) {
                    0 -> {
                        Text(
                            "Local diffusion, entirely on your device. Models, prompts and images " +
                                "never leave your phone. No account, no cloud service, no telemetry. " +
                                "Generation runs through the bundled stable-diffusion.cpp engine " +
                                "on CPU, Vulkan or OpenCL.",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Spacer(Modifier.height(8.dp))
                        val engineText = s.engineVersion.ifBlank { "probing…" }
                        Text("Backend detected: ${s.backend.label} · engine $engineText", style = MaterialTheme.typography.labelSmall)
                    }
                    1 -> {
                        Text("Choose a folder containing .gguf or .safetensors models.", style = MaterialTheme.typography.bodyMedium)
                        Text("Current: ${shell.activeModelDir.absolutePath} (${shell.modelFiles.size} files found)", style = MaterialTheme.typography.labelSmall)
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = shell.pickModelFolder) { Text("Pick folder") }
                            if (!shell.storageGranted) {
                                OutlinedButton(onClick = shell.requestStorageAccess) { Text("Grant access") }
                            }
                        }
                    }
                    2 -> {
                        Text("Pick an appearance theme. You can change it anytime in Settings.", style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.height(8.dp))
                        AppTheme.entries.forEach { theme ->
                            FilterChip(
                                selected = s.themeConfig.theme == theme,
                                onClick = { vm.setTheme(s.themeConfig.copy(theme = theme)) },
                                label = { Text(theme.label) }
                            )
                        }
                    }
                    3 -> {
                        Text("Choose how generated images are saved. These two options are independent.", style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.height(8.dp))
                        WizardSwitch("Auto-save to app history", s.autoHistory) { vm.setFeature(Prefs.AUTO_HISTORY, it) }
                        WizardSwitch("Auto-save a copy to Gallery", s.galleryAutoSave) { vm.setFeature(Prefs.GALLERY_AUTO_SAVE, it) }
                        Text("Gallery folder: ${s.galleryDir}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    else -> {
                        Text("You're ready.", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Select a model in Models or Generate, tap Load model, write a prompt " +
                                "and tap Generate. The performance dashboard stays near the top " +
                                "so backend and resource state are always visible.",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
                Spacer(Modifier.height(16.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = {
                        vm.setFeature(Prefs.SETUP_COMPLETED, true)
                        onDismiss()
                    }) { Text(if (step == STEPS.lastIndex) "Finish" else "Skip setup") }
                    Spacer(Modifier.weight(1f))
                    if (step > 0) {
                        OutlinedButton(onClick = { step-- }) { Text("Back") }
                    }
                    if (step < STEPS.lastIndex) {
                        Spacer(Modifier.height(0.dp))
                        Button(onClick = { step++ }) { Text("Next") }
                    }
                }
            }
        }
    }
}

@Composable
private fun WizardSwitch(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
