package com.tensorflow.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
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
import com.tensorflow.engine.EngineStatus
import com.tensorflow.engine.Prefs
import com.tensorflow.ui.FileList
import com.tensorflow.ui.SectionCard

private fun readList(raw: String): List<String> =
    raw.split('|').map { it.trim() }.filter { it.isNotEmpty() }

private fun writeList(items: List<String>): String = items.distinct().joinToString("|")

@Composable
fun ModelsScreen(vm: MainViewModel, shell: AppShellState) {
    val s = vm.state
    val busy = vm.runtime.busy
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    var onlyFavorites by remember { mutableStateOf(false) }
    var sortName by remember { mutableStateOf(true) }
    var showSplit by remember { mutableStateOf(false) }

    var favorites by remember(shell.refreshKey) {
        mutableStateOf(readList(Prefs.getString(context, Prefs.MODEL_FAVORITES)).toSet())
    }
    var recents by remember(shell.refreshKey) {
        mutableStateOf(readList(Prefs.getString(context, Prefs.MODEL_RECENTS)))
    }

    fun noteRecent(path: String) {
        recents = (listOf(path) + recents).distinct().take(10)
        Prefs.setString(context, Prefs.MODEL_RECENTS, writeList(recents))
    }

    fun toggleFavorite(path: String) {
        favorites = if (path in favorites) favorites - path else favorites + path
        Prefs.setString(context, Prefs.MODEL_FAVORITES, writeList(favorites.toList()))
    }

    val q = query.trim().lowercase()
    val files = remember(shell.modelFiles, q, onlyFavorites, favorites, sortName) {
        val filtered = shell.modelFiles.filter { f ->
            (!onlyFavorites || f.absolutePath in favorites) &&
                (q.isBlank() || f.name.lowercase().contains(q) || f.absolutePath.lowercase().contains(q))
        }
        if (sortName) filtered.sortedBy { it.name.lowercase() }
        else filtered.sortedByDescending { it.lastModified }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        SectionCard(
            "Model manager",
            "Local models (.gguf / .safetensors). Tap a file to select it, star favorites, and " +
                "tap Load model before generating. Weights stay on your device."
        ) {
            if (!shell.storageGranted) {
                Button(onClick = shell.requestStorageAccess) {
                    Text("Grant storage access (read model folders)")
                }
                Spacer(Modifier.height(6.dp))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = shell.pickModelFolder) { Text("Pick folder") }
                OutlinedButton(onClick = shell.refreshModels) { Text("Refresh") }
            }
            Text(
                "${shell.activeModelDir.absolutePath} · ${shell.modelFiles.size} files",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text("Search models") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = onlyFavorites, onClick = { onlyFavorites = !onlyFavorites }, label = { Text("Favorites") })
                FilterChip(selected = sortName, onClick = { sortName = !sortName }, label = { Text(if (sortName) "Name A-Z" else "Newest") })
                FilterChip(selected = showSplit, onClick = { showSplit = !showSplit }, label = { Text("Split paths") })
            }
            if (recents.isNotEmpty()) {
                Text("Recent:", style = MaterialTheme.typography.labelSmall)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState())
                ) {
                    recents.take(6).forEach { p ->
                        OutlinedButton(onClick = {
                            vm.selectModel(p)
                            noteRecent(p)
                        }) { Text(p.substringAfterLast('/').take(28), maxLines = 1) }
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            FileList(files = files, selected = s.modelPath, onSelect = { p ->
                vm.selectModel(p)
                noteRecent(p)
            })
            if (files.isNotEmpty()) {
                Text("Favorites: ${favorites.size} · Use the star button next to a selected model:")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val current = s.modelPath
                    OutlinedButton(
                        onClick = { if (current.isNotBlank()) toggleFavorite(current) },
                        enabled = current.isNotBlank()
                    ) { Text(if (current in favorites) "Unstar selected" else "Star selected") }
                }
            }
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(
                value = s.modelPath,
                onValueChange = { v -> vm.update { it.copy(modelPath = v) } },
                label = { Text("Diffusion model path (.gguf / .safetensors)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            if (showSplit) {
                Text(
                    "For split-component models (UNet + separate text encoders), leave Model path empty " +
                        "and set the component paths below. Normal single-file checkpoints need none of these.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(value = s.diffusionModelPath, onValueChange = { v -> vm.update { it.copy(diffusionModelPath = v) } }, label = { Text("Diffusion model path") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = s.clipLPath, onValueChange = { v -> vm.update { it.copy(clipLPath = v) } }, label = { Text("CLIP-L path") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = s.clipGPath, onValueChange = { v -> vm.update { it.copy(clipGPath = v) } }, label = { Text("CLIP-G path") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = s.t5xxlPath, onValueChange = { v -> vm.update { it.copy(t5xxlPath = v) } }, label = { Text("T5-XXL path") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
            OutlinedTextField(
                value = s.vaePath,
                onValueChange = { v -> vm.update { it.copy(vaePath = v) } },
                label = { Text("VAE path (optional)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { vm.requestLoad() },
                    enabled = !busy && (s.modelPath.isNotBlank() || s.diffusionModelPath.isNotBlank()),
                    modifier = Modifier.weight(1f)
                ) { Text(if (busy && vm.engineStatus == EngineStatus.LOADING) "Loading…" else "Load model") }
                if (!busy && (vm.engineStatus == EngineStatus.READY || vm.engineStatus == EngineStatus.ERROR)) {
                    OutlinedButton(onClick = { vm.unloadModel() }) { Text("Unload") }
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                when (vm.engineStatus) {
                    EngineStatus.UNLOADED -> "Engine: unloaded — weights load only when you tap Load model"
                    EngineStatus.LOADING -> "Engine: loading weights…"
                    EngineStatus.READY -> if (vm.engineStale) "Engine: loaded — settings changed, reload to apply"
                    else "Engine: ready — weights in memory"
                    EngineStatus.GENERATING -> "Engine: generating"
                    EngineStatus.ERROR -> "Engine: last load failed"
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    if (s.hasModelProfile) "Profile saved for this model" else "No profile for this model",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                OutlinedButton(onClick = { vm.saveModelProfile() }, enabled = !busy) { Text("Save profile") }
                if (s.hasModelProfile) OutlinedButton(onClick = { vm.removeModelProfile() }) { Text("Remove") }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}
