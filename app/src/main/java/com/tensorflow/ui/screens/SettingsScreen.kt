package com.tensorflow.ui.screens

import android.content.Context
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.tensorflow.MainViewModel
import com.tensorflow.engine.Prefs
import com.tensorflow.ui.SectionCard
import com.tensorflow.ui.theme.AppTheme

private val ACCENT_PRESETS = listOf(
    "Default" to null,
    "Cyan" to 0xFF8BE9FD.toInt(),
    "Violet" to 0xFFC4B5FD.toInt(),
    "Teal" to 0xFF4FD1C5.toInt(),
    "Amber" to 0xFFFFC107.toInt(),
    "Rose" to 0xFFFF8A80.toInt()
)

@Composable
fun SettingsScreen(vm: MainViewModel, shell: AppShellState) {
    val s = vm.state
    val context = LocalContext.current
    var search by remember { mutableStateOf("") }
    var showAdvanced by remember { mutableStateOf(false) }
    var importText by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    var confirmResetCategory by remember { mutableStateOf<String?>(null) }
    var confirmResetAll by remember { mutableStateOf(false) }
    var showImportDialog by remember { mutableStateOf(false) }

    val q = search.trim().lowercase()
    fun visible(terms: String) = q.isBlank() || terms.lowercase().contains(q)
    val themeConfig = vm.themeConfig

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        OutlinedTextField(
            value = search,
            onValueChange = { search = it },
            label = { Text("Search settings") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = {
                val f = com.tensorflow.engine.SettingsStore.exportToFile(context)
                status = "Exported settings to ${f.absolutePath}"
            }) { Text("Export settings") }
            OutlinedButton(onClick = { showImportDialog = true }) { Text("Import") }
        }
        if (status.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(status, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
        }

        // -------------------------------------------------- Appearance
        if (visible("Appearance theme accent font contrast animation density")) {
            SectionCard("Appearance", "Applied immediately and persisted.") {
                Text("Theme", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppTheme.entries.filter { it != AppTheme.MATERIAL_YOU || Build.VERSION.SDK_INT >= 31 }
                        .forEach { theme ->
                            FilterChip(
                                selected = themeConfig.theme == theme,
                                onClick = { vm.setTheme(themeConfig.copy(theme = theme)) },
                                label = { Text(theme.label) }
                            )
                        }
                }
                Spacer(Modifier.height(8.dp))
                Text("Accent color", style = MaterialTheme.typography.labelLarge)
                if (themeConfig.theme == AppTheme.MATERIAL_YOU) {
                    Text(
                        "Accent follows your system wallpaper in Material You mode.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ACCENT_PRESETS.forEach { (name, color) ->
                            FilterChip(
                                selected = themeConfig.accentArgb == color,
                                onClick = { vm.setTheme(themeConfig.copy(accentArgb = color)) },
                                label = { Text(name) }
                            )
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text("Text size offset: ${String.format("%+.2f", themeConfig.fontScale - 1f)}×", style = MaterialTheme.typography.labelLarge)
                Text(
                    "Added to your system text size (no multiplicative double scaling).",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Slider(
                    value = themeConfig.fontScale,
                    onValueChange = { vm.setTheme(themeConfig.copy(fontScale = it)) },
                    valueRange = 0.85f..1.35f
                )
                SettingSwitch("High contrast", themeConfig.highContrast) {
                    vm.setTheme(themeConfig.copy(highContrast = it))
                }
                SettingSwitch("Reduced animations", themeConfig.reducedMotion) {
                    vm.setTheme(themeConfig.copy(reducedMotion = it))
                }
                SettingSwitch("Compact layout", s.compactLayout) {
                    vm.setFeature(Prefs.COMPACT_LAYOUT, it)
                }
                SettingSwitch("Show info icons", s.showInfoIcons) {
                    vm.setFeature(Prefs.SHOW_INFO_ICONS, it)
                }
                TextButton(onClick = { confirmResetCategory = "Appearance" }) { Text("Reset Appearance") }
            }
        }

        // -------------------------------------------------- Models
        if (visible("Models directories scanning profiles")) {
            SectionCard("Models", "Model folder: ${shell.activeModelDir.absolutePath}") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = shell.pickModelFolder) { Text("Pick folder") }
                    OutlinedButton(onClick = shell.refreshModels) { Text("Rescan") }
                }
                val accessText = if (shell.storageGranted) "storage granted" else "storage access needed"
                Text(
                    "${shell.modelFiles.size} model files discovered · $accessText",

                    style = MaterialTheme.typography.labelSmall
                )
                SettingSwitch("Auto-apply saved model profiles", s.autoModelProfiles) {
                    vm.setFeature(Prefs.AUTO_MODEL_PROFILES, it)
                }
                TextButton(onClick = { confirmResetCategory = "Models" }) { Text("Reset Models") }
            }
        }

        // -------------------------------------------------- Generation
        if (visible("Generation resolution parameters seed defaults")) {
            SectionCard("Generation defaults") {
                SettingSwitch("Use random seed by default", Prefs.getBoolean(context, Prefs.RANDOM_SEED, false)) {
                    Prefs.setBoolean(context, Prefs.RANDOM_SEED, it)
                }
                SettingSwitch("Remember last seed", Prefs.getBoolean(context, Prefs.REMEMBER_SEED, false)) {
                    Prefs.setBoolean(context, Prefs.REMEMBER_SEED, it)
                }
                Text("Default width: ${Prefs.getInt(context, Prefs.DEFAULT_WIDTH, 512)} px")
                Slider(
                    value = Prefs.getInt(context, Prefs.DEFAULT_WIDTH, 512).toFloat(),
                    onValueChange = { vm.setIntSetting(Prefs.DEFAULT_WIDTH, it.toInt()) },
                    valueRange = 256f..1024f
                )
                TextButton(onClick = { confirmResetCategory = "Generation" }) { Text("Reset Generation") }
            }
        }

        // -------------------------------------------------- Storage
        if (visible("Storage gallery history saving limits cache")) {
            SectionCard("Storage", "Gallery and app-history saving are independent.") {
                SettingSwitch("Auto-save to app history", s.autoHistory) {
                    vm.setFeature(Prefs.AUTO_HISTORY, it)
                }
                SettingSwitch("Auto-save a copy to Gallery", s.galleryAutoSave) {
                    vm.setFeature(Prefs.GALLERY_AUTO_SAVE, it)
                }
                OutlinedTextField(
                    value = s.galleryDir,
                    onValueChange = { vm.setStringSetting(Prefs.GALLERY_DIR, it) },
                    label = { Text("Gallery folder (Pictures/...)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text("History limit: ${Prefs.getInt(context, Prefs.HISTORY_LIMIT, 200)} entries")
                Slider(
                    value = Prefs.getInt(context, Prefs.HISTORY_LIMIT, 200).toFloat(),
                    onValueChange = { vm.setIntSetting(Prefs.HISTORY_LIMIT, it.toInt()) },
                    valueRange = 20f..1000f
                )
                SettingSwitch("Show generated-image preview", s.showPreview) {
                    vm.setFeature(Prefs.SHOW_PREVIEW, it)
                }
                TextButton(onClick = { confirmResetCategory = "Storage" }) { Text("Reset Storage") }
            }
        }

        // -------------------------------------------------- Performance
        if (visible("Performance monitor dashboard warnings background")) {
            SectionCard("Performance") {
                SettingSwitch("Resource monitor", s.systemMonitor) {
                    vm.setFeature(Prefs.SYSTEM_MONITOR, it)
                }
                SettingSwitch("Compact dashboard", s.compactDashboard) {
                    vm.setFeature(Prefs.COMPACT_DASHBOARD, it)
                }
                SettingSwitch("High-memory warnings", s.highMemoryWarnings) {
                    vm.setFeature(Prefs.HIGH_MEMORY_WARNINGS, it)
                }
                Text("Monitor refresh: ${s.monitorIntervalMs} ms")
                Slider(
                    value = s.monitorIntervalMs.toFloat(),
                    onValueChange = { vm.setIntSetting(Prefs.MONITOR_INTERVAL_MS, it.toInt()) },
                    valueRange = 1000f..10000f
                )
                SettingSwitch("Background generation (foreground service)", s.backgroundGeneration) {
                    vm.setFeature(Prefs.BACKGROUND_GEN, it)
                }
                TextButton(onClick = { confirmResetCategory = "Performance" }) { Text("Reset Performance") }
            }
        }

        // -------------------------------------------------- Notifications
        if (visible("Notifications completion progress error")) {
            SectionCard("Notifications") {
                SettingSwitch("Completion notifications", s.notifyCompletion) {
                    vm.setFeature(Prefs.NOTIFY_COMPLETION, it)
                }
                SettingSwitch("Progress notifications", s.notifyProgress) {
                    vm.setFeature(Prefs.NOTIFY_PROGRESS, it)
                }
                SettingSwitch("Error notifications", s.notifyError) {
                    vm.setFeature(Prefs.NOTIFY_ERROR, it)
                }
                TextButton(onClick = { confirmResetCategory = "Notifications" }) { Text("Reset Notifications") }
            }
        }

        // -------------------------------------------------- Advanced
        if (showAdvanced || s.developerMode) {
            if (visible("Advanced developer diagnostics verbose logging overlay")) {
                SectionCard("Advanced") {
                    SettingSwitch("Developer mode", s.developerMode) {
                        vm.setFeature(Prefs.DEVELOPER_MODE, it)
                        if (!it) {
                            vm.setFeature(Prefs.DIAGNOSTIC_OVERLAY, false)
                            vm.setFeature(Prefs.VERBOSE_LOGGING, false)
                        }
                    }
                    if (s.developerMode) {
                        SettingSwitch("Verbose diagnostic logging", s.verboseLogging) {
                            vm.setFeature(Prefs.VERBOSE_LOGGING, it)
                        }
                        SettingSwitch("Diagnostic overlay", s.diagnosticOverlay) {
                            vm.setFeature(Prefs.DIAGNOSTIC_OVERLAY, it)
                        }
                        OutlinedButton(onClick = { vm.setFeature(Prefs.SETUP_COMPLETED, false) }) {
                            Text("Reopen first-launch setup")
                        }
                    }
                    TextButton(onClick = { confirmResetCategory = "Advanced" }) { Text("Reset Advanced") }
                }
            }
        }
        TextButton(onClick = { showAdvanced = !showAdvanced }) {
            Text(if (showAdvanced) "Hide advanced controls" else "Show advanced controls")
        }

        // -------------------------------------------------- Backup & migration
        if (visible("Backup restore migration export import")) {
            SectionCard("Backup and restore", "Offline JSON backup; images are included only on request.") {
                var includeImages by remember { mutableStateOf(false) }
                var showBackupImport by remember { mutableStateOf(false) }
                var backupText by remember { mutableStateOf("") }
                var validation by remember { mutableStateOf("") }
                var validatedCategories by remember { mutableStateOf<List<String>>(emptyList()) }
                var selectedCategories by remember { mutableStateOf(setOf("settings", "presets", "model_profiles", "history")) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        val f = com.tensorflow.engine.BackupManager.exportBackup(context, includeImages)
                        status = "Backup written to ${f.absolutePath}"
                    }) { Text("Export backup") }
                    OutlinedButton(onClick = { showBackupImport = true }) { Text("Import backup") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Include generated images (larger file)", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    Switch(checked = includeImages, onCheckedChange = { includeImages = it })
                }
                if (showBackupImport) {
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = backupText,
                        onValueChange = { backupText = it },
                        label = { Text("Paste backup JSON") },
                        minLines = 3,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = {
                            val v = com.tensorflow.engine.BackupManager.validate(backupText)
                            validation = v.message
                            validatedCategories = if (v.ok) v.categories else emptyList()
                            if (v.ok) selectedCategories = v.categories.filter { it != "images" }.toSet()
                        }) { Text("Validate") }
                    }
                    if (validation.isNotBlank()) {
                        Text(validation, style = MaterialTheme.typography.labelSmall)
                        validatedCategories.forEach { cat ->
                            if (cat == "images") return@forEach
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(cat, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                                Switch(
                                    checked = cat in selectedCategories,
                                    onCheckedChange = { on ->
                                        selectedCategories = if (on) selectedCategories + cat else selectedCategories - cat
                                    }
                                )
                            }
                        }
                        Text("Warning: restoring overwrites the selected categories on this device.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
                        Button(onClick = {
                            val res = com.tensorflow.engine.BackupManager.restore(context, backupText, selectedCategories)
                            status = res.message
                            vm.reloadSettings()
                            vm.refreshHistory()
                            vm.refreshPresets()
                            if (res.ok) showBackupImport = false
                        }) { Text("Restore selected categories") }
                    }
                }
            }
        }

        // -------------------------------------------------- About + global reset
        if (visible("About version build device package licenses")) {
            SectionCard("About") {
                Text("TensorFlow · Local Diffusion", style = MaterialTheme.typography.titleSmall)
                Text("Version ${shell.appVersion} · engine ${s.engineVersion}")
                Text("Package: ${context.packageName}")
                Text("Device: ${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
                Text("100% local inference via stable-diffusion.cpp. No account, no telemetry, no automatic uploads.")
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                TextButton(onClick = { confirmResetAll = true }) { Text("Reset all settings") }
            }
        }
        Spacer(Modifier.height(24.dp))
    }

    if (showImportDialog) {
        AlertDialog(
            onDismissRequest = { showImportDialog = false },
            title = { Text("Import settings JSON") },
            text = {
                Column {
                    OutlinedTextField(
                        value = importText,
                        onValueChange = { importText = it },
                        label = { Text("Paste exported settings JSON") },
                        minLines = 4,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(status, style = MaterialTheme.typography.labelSmall)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val res = vm.importSettings(importText)
                    status = res.message
                    if (res.ok) showImportDialog = false
                }) { Text("Validate & import") }
            },
            dismissButton = { TextButton(onClick = { showImportDialog = false }) { Text("Cancel") } }
        )
    }

    confirmResetCategory?.let { cat ->
        AlertDialog(
            onDismissRequest = { confirmResetCategory = null },
            title = { Text("Reset $cat settings?") },
            text = { Text("This restores the defaults for the $cat category only. Your models, presets and history are untouched.") },
            confirmButton = {
                TextButton(onClick = {
                    vm.resetSettingsCategory(cat)
                    status = "Reset $cat settings"
                    confirmResetCategory = null
                }) { Text("Reset") }
            },
            dismissButton = { TextButton(onClick = { confirmResetCategory = null }) { Text("Cancel") } }
        )
    }

    if (confirmResetAll) {
        AlertDialog(
            onDismissRequest = { confirmResetAll = false },
            title = { Text("Reset all settings?") },
            text = { Text("All preferences and themes return to defaults. Models, presets, profiles and generated history remain on device.") },
            confirmButton = {
                TextButton(onClick = {
                    vm.resetAllSettings()
                    status = "All settings reset"
                    confirmResetAll = false
                }) { Text("Reset all") }
            },
            dismissButton = { TextButton(onClick = { confirmResetAll = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun SettingSwitch(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
