package com.saife48.tensordiff.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.viewmodel.compose.viewModel
import com.saife48.tensordiff.LoraSelection
import com.saife48.tensordiff.MainViewModel
import com.saife48.tensordiff.engine.Backend
import com.saife48.tensordiff.engine.ImageUtils
import java.io.File
import kotlin.math.roundToInt

private val SAMPLERS = listOf("euler_a", "euler", "dpm++2m", "dpm++2m_sde", "heun", "lcm", "dpm2")
private val SCHEDULERS = listOf("discrete", "karras", "exponential", "sgm_uniform", "simple", "kl_optimal")

private fun hasStorageAccess(context: Context): Boolean =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        Environment.isExternalStorageManager()
    } else {
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_EXTERNAL_STORAGE) ==
            PackageManager.PERMISSION_GRANTED
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TensorDiffApp(vm: MainViewModel = viewModel()) {
    val state = vm.state
    val context = LocalContext.current

    val downloadsDir = remember { Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS) }
    var modelFiles by remember { mutableStateOf<List<File>>(emptyList()) }
    var storageGranted by remember { mutableStateOf(false) }
    val refreshKey = remember { mutableIntStateOf(0) }

    fun refresh() {
        modelFiles = ImageUtils.listModelFiles(downloadsDir)
        storageGranted = hasStorageAccess(context)
    }

    LaunchedEffect(refreshKey.intValue) { refresh() }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refreshKey.intValue++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val requestReadPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { refreshKey.intValue++ }

    val pickImage = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) vm.setInitImage(uri)
        refreshKey.intValue++
    }

    fun requestStorageAccess() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                val intent = Intent(
                    Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    Uri.parse("package:${context.packageName}")
                )
                context.startActivity(intent)
            } catch (t: Throwable) {
                context.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
            }
        } else {
            requestReadPermission.launch(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(title = {
                Column {
                    Text("TensorFlow", fontWeight = FontWeight.Bold)
                    Text(
                        "local diffusion · arm64-v8a",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            })
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            // ---------------- Backend ----------------
            SectionCard("Compute backend") {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Backend.entries.forEach { b ->
                        val available = b.isAvailable(state.devicesText)
                        FilterChip(
                            selected = state.backend == b,
                            onClick = { vm.selectBackend(b) },
                            label = { Text(if (available) b.label else "${b.label} (n/a)") },
                            enabled = !state.busy
                        )
                    }
                }
                Text(
                    "Active device: ${if (state.backend == Backend.CPU) "cpu" else state.backend.resolve(state.devicesText)}",
                    style = MaterialTheme.typography.bodySmall
                )
                if (state.devicesText.isNotBlank()) {
                    Text(
                        state.devicesText.replace('\t', ' ').trim(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (state.engineVersion.isNotBlank()) {
                    Text(
                        "sd.cpp ${state.engineVersion}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                TextButton(onClick = { vm.refreshDevices() }) { Text("Refresh devices") }
            }

            // ---------------- Model ----------------
            SectionCard("Model") {
                if (!storageGranted) {
                    Button(onClick = { requestStorageAccess() }) {
                        Text("Grant storage access (read /sdcard/Download)")
                    }
                    Spacer(Modifier.height(6.dp))
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TextButton(onClick = { refreshKey.intValue++ }) { Text("Refresh file list") }
                    Text(
                        "${downloadsDir.absolutePath} · ${modelFiles.size} files",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                OutlinedTextField(
                    value = state.modelPath,
                    onValueChange = { v -> vm.update { it.copy(modelPath = v) } },
                    label = { Text("Diffusion model path (.gguf / .safetensors)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(4.dp))
                FileList(
                    files = modelFiles,
                    selected = state.modelPath,
                    onSelect = { p -> vm.update { it.copy(modelPath = p) } }
                )
                OutlinedTextField(
                    value = state.vaePath,
                    onValueChange = { v -> vm.update { it.copy(vaePath = v) } },
                    label = { Text("VAE path (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // ---------------- LoRA ----------------
            SectionCard("LoRA") {
                val candidates = modelFiles.filter {
                    val n = it.name.lowercase()
                    n.contains("lora") || n.contains("lcm") || n.contains("hyper") || n.contains("style")
                }
                if (candidates.isEmpty()) {
                    Text(
                        "No LoRA files detected in Download (name must contain 'lora'). You can still use files already in the list below.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                val allCandidates = if (candidates.isEmpty()) modelFiles else candidates
                if (allCandidates.isNotEmpty()) {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        allCandidates.forEach { f ->
                            val existing = state.loras.firstOrNull { it.path == f.absolutePath }
                            FilterChip(
                                selected = existing != null,
                                onClick = {
                                    vm.update { s ->
                                        val current = s.loras.toMutableList()
                                        val idx = current.indexOfFirst { it.path == f.absolutePath }
                                        if (idx >= 0) current.removeAt(idx)
                                        else current.add(LoraSelection(f.absolutePath, 0.8f, true))
                                        s.copy(loras = current)
                                    }
                                },
                                label = { Text(f.name) }
                            )
                        }
                    }
                }
                state.loras.forEach { lora ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(lora.path.substringAfterLast('/'), style = MaterialTheme.typography.bodySmall)
                            Slider(
                                value = lora.weight,
                                onValueChange = { w ->
                                    vm.update { s ->
                                        s.copy(loras = s.loras.map {
                                            if (it.path == lora.path) it.copy(weight = w) else it
                                        })
                                    }
                                },
                                valueRange = 0f..2f
                            )
                        }
                        Text(String.format("%.2f", lora.weight), style = MaterialTheme.typography.labelSmall)
                        Switch(
                            checked = lora.enabled,
                            onCheckedChange = { en ->
                                vm.update { s ->
                                    s.copy(loras = s.loras.map {
                                        if (it.path == lora.path) it.copy(enabled = en) else it
                                    })
                                }
                            }
                        )
                    }
                }
            }

            // ---------------- Prompt ----------------
            SectionCard("Prompt") {
                OutlinedTextField(
                    value = state.prompt,
                    onValueChange = { v -> vm.update { it.copy(prompt = v) } },
                    label = { Text("Prompt") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = state.negative,
                    onValueChange = { v -> vm.update { it.copy(negative = v) } },
                    label = { Text("Negative prompt") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // ---------------- Parameters ----------------
            SectionCard("Generation parameters") {
                IntSliderRow("Width", state.width, 256, 1024, 64, "px") { v ->
                    vm.update { it.copy(width = v) }
                }
                IntSliderRow("Height", state.height, 256, 1024, 64, "px") { v ->
                    vm.update { it.copy(height = v) }
                }
                IntSliderRow("Steps", state.steps, 1, 50, 1, "") { v ->
                    vm.update { it.copy(steps = v) }
                }
                FloatSliderRow("CFG scale", state.cfg, 1f, 15f, "%.1f") { v ->
                    vm.update { it.copy(cfg = v) }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = if (state.seed < 0) "random" else state.seed.toString(),
                        onValueChange = { v ->
                            val n = v.toLongOrNull()
                            if (n != null) vm.update { it.copy(seed = n) }
                        },
                        label = { Text("Seed") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    OutlinedButton(onClick = { vm.update { it.copy(seed = -1L) } }) { Text("Random") }
                }
                Spacer(Modifier.height(6.dp))
                Text("Sampler", style = MaterialTheme.typography.labelMedium)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SAMPLERS.forEach { s ->
                        FilterChip(
                            selected = state.sampler == s,
                            onClick = { vm.update { it.copy(sampler = s) } },
                            label = { Text(s) }
                        )
                    }
                }
                Text("Scheduler", style = MaterialTheme.typography.labelMedium)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SCHEDULERS.forEach { s ->
                        FilterChip(
                            selected = state.scheduler == s,
                            onClick = { vm.update { it.copy(scheduler = s) } },
                            label = { Text(s) }
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Flash attention", modifier = Modifier.weight(1f))
                    Switch(
                        checked = state.flashAttn,
                        onCheckedChange = { v -> vm.update { it.copy(flashAttn = v) }; vm.closeContext() }
                    )
                }
            }

            // ---------------- Image to image ----------------
            SectionCard("Image-to-image") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(onClick = { pickImage.launch("image/*") }) { Text("Pick initial image") }
                    if (state.initImage != null) {
                        Spacer(Modifier.width(8.dp))
                        Image(
                            bitmap = state.initImage.asImageBitmap(),
                            contentDescription = "Initial image",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(64.dp)
                                .clickable { vm.clearInitImage() }
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("${state.initW}×${state.initH} · tap to clear", style = MaterialTheme.typography.labelSmall)
                    }
                }
                if (state.initImage != null) {
                    FloatSliderRow("Denoise strength", state.strength, 0.05f, 1f, "%.2f") { v ->
                        vm.update { it.copy(strength = v) }
                    }
                } else {
                    Text(
                        "No initial image selected — text-to-image mode will be used.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // ---------------- Generate ----------------
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { vm.generate() },
                    enabled = !state.busy && state.modelPath.isNotBlank(),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(if (state.busy) "Generating…" else "Generate")
                }
                if (state.busy) {
                    OutlinedButton(onClick = { vm.cancel() }) { Text("Cancel") }
                }
            }
            if (state.busy) {
                Spacer(Modifier.height(6.dp))
                if (state.progress != null && state.progress >= 0f) {
                    LinearProgressIndicator(
                        progress = { (state.progress ?: 0f).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
            if (state.status.isNotBlank()) {
                Text(state.status, style = MaterialTheme.typography.labelSmall)
            }
            state.error?.let {
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }

            // ---------------- Result ----------------
            state.resultImage?.let { bmp ->
                SectionCard("Result (${state.resultW}×${state.resultH})") {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = "Generated image",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(bmp.width.toFloat() / bmp.height.toFloat())
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { vm.saveResult() }, enabled = !state.busy) { Text("Save PNG") }
                    }
                    if (state.savedUri != null) {
                        Text("Saved: ${state.savedUri}", style = MaterialTheme.typography.labelSmall)
                    }
                    HorizontalDivider(Modifier.padding(vertical = 8.dp))
                    Text("Real-ESRGAN upscale", fontWeight = FontWeight.SemiBold)
                    OutlinedTextField(
                        value = state.upscalerModel,
                        onValueChange = { v -> vm.update { it.copy(upscalerModel = v) } },
                        label = { Text("Upscaler model (.gguf / .safetensors)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    val upscalerCandidates = modelFiles.filter {
                        val n = it.name.lowercase()
                        n.contains("esrgan") || n.contains("upscal")
                    }.ifEmpty { modelFiles }
                    FileList(
                        files = upscalerCandidates,
                        selected = state.upscalerModel,
                        onSelect = { p -> vm.update { it.copy(upscalerModel = p) } },
                        maxHeight = 120.dp
                    )
                    IntSliderRow("Tile size", state.upscaleTile, 64, 512, 64, "px") { v ->
                        vm.update { it.copy(upscaleTile = v) }
                    }
                    Button(
                        onClick = { vm.upscale() },
                        enabled = !state.busy,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Upscale") }
                }
            }

            Spacer(Modifier.height(24.dp))
            Text(
                "Models, LoRAs and Real-ESRGAN weights are read from local storage. Everything runs on-device.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun SectionCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Column(Modifier.padding(12.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            content()
        }
    }
}

@Composable
private fun FileList(
    files: List<File>,
    selected: String,
    onSelect: (String) -> Unit,
    maxHeight: androidx.compose.ui.unit.Dp = 160.dp
) {
    if (files.isEmpty()) {
        Text(
            "No model files found. Grant storage access and tap refresh.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        return
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = maxHeight)
            .verticalScroll(rememberScrollState())
    ) {
        files.forEach { f ->
            val isSel = f.absolutePath == selected
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onSelect(f.absolutePath) }
                    .padding(vertical = 6.dp, horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    if (isSel) "●" else "○",
                    color = if (isSel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.width(8.dp))
                Column {
                    Text(f.name, style = MaterialTheme.typography.bodySmall, fontWeight = if (isSel) FontWeight.Bold else FontWeight.Normal)
                    Text(
                        "%.2f GB".format(f.length() / 1_000_000_000.0),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun IntSliderRow(label: String, value: Int, min: Int, max: Int, step: Int, unit: String, onChange: (Int) -> Unit) {
    Column {
        Text("$label: $value$unit", style = MaterialTheme.typography.labelMedium)
        val steps = ((max - min) / step - 1).coerceAtLeast(0)
        Slider(
            value = value.toFloat(),
            onValueChange = { raw ->
                val snapped = (min + ((raw - min) / step).roundToInt() * step).coerceIn(min, max)
                if (snapped != value) onChange(snapped)
            },
            valueRange = min.toFloat()..max.toFloat(),
            steps = steps
        )
    }
}

@Composable
private fun FloatSliderRow(label: String, value: Float, min: Float, max: Float, format: String, onChange: (Float) -> Unit) {
    Column {
        Text("$label: ${String.format(format, value)}", style = MaterialTheme.typography.labelMedium)
        Slider(
            value = value.coerceIn(min, max),
            onValueChange = { onChange(it) },
            valueRange = min..max
        )
    }
}
