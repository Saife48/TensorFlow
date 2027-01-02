package com.tensorflow.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.tensorflow.MainViewModel
import com.tensorflow.engine.Backend
import com.tensorflow.engine.CapabilityCheck
import com.tensorflow.engine.CapabilityReport
import com.tensorflow.engine.EngineStatus
import com.tensorflow.engine.GenMode
import com.tensorflow.engine.LoraSelection
import com.tensorflow.engine.MemorySnapshot
import com.tensorflow.engine.Prefs
import com.tensorflow.engine.SystemMonitor
import com.tensorflow.ui.FileList
import com.tensorflow.ui.InfoFloatSliderRow
import com.tensorflow.ui.InfoIcon
import com.tensorflow.ui.InfoSliderRow
import com.tensorflow.ui.MaskEditor
import com.tensorflow.ui.SectionCard
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

private val SAMPLERS = listOf("euler_a", "euler", "dpm++2m", "dpm++2m_sde", "heun", "lcm", "dpm2")
private val SCHEDULERS = listOf("discrete", "karras", "exponential", "sgm_uniform", "simple", "kl_optimal")

@Composable
fun GenerateScreen(
    vm: MainViewModel,
    shell: AppShellState,
    scrollState: androidx.compose.foundation.ScrollState
) {
    val state = vm.state
    val runtime = vm.runtime
    val modelFiles = shell.modelFiles
    val activeModelDir = shell.activeModelDir
    val notificationsGranted = shell.notificationsGranted

    // Resource polling lives at screen scope so collapsing a card does not restart it.
    var snapshot by remember { mutableStateOf<MemorySnapshot?>(null) }
    LaunchedEffect(state.systemMonitor, state.monitorIntervalMs) {
        if (state.systemMonitor) {
            while (isActive) {
                snapshot = withContext(Dispatchers.IO) { SystemMonitor.snapshot() }
                delay(state.monitorIntervalMs.toLong())
            }
        } else {
            snapshot = null
        }
    }

    // Compatibility check runs on IO only while its section is expanded.
    var compatExpanded by rememberSaveable { mutableStateOf(false) }
    var compatReport by remember { mutableStateOf<CapabilityReport?>(null) }
    var compatLoading by remember { mutableStateOf(false) }
    LaunchedEffect(
        compatExpanded, state.modelPath, state.diffusionModelPath, state.clipLPath,
        state.clipGPath, state.t5xxlPath, state.vaePath, state.backend,
        state.devicesText, state.loras
    ) {
        if (!compatExpanded) return@LaunchedEffect
        compatLoading = true
        val report = withContext(Dispatchers.IO) {
            CapabilityCheck.inspect(
                modelPath = state.modelPath,
                diffusionModelPath = state.diffusionModelPath,
                clipLPath = state.clipLPath,
                clipGPath = state.clipGPath,
                t5xxlPath = state.t5xxlPath,
                vaePath = state.vaePath,
                backend = state.backend,
                devicesText = state.devicesText,
                loras = state.loras
            )
        }
        if (isActive) {
            compatReport = report
            compatLoading = false
        }
    }

    var historyExpanded by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(shell.historyJump) {
        if (shell.historyJump > 0) historyExpanded = true
    }

    val modeSection: @Composable () -> Unit = {
        ModeSelector(state.genMode) { vm.setGenMode(it) }
    }
    val dashboardSection: @Composable () -> Unit = {
        DashboardSection(
            backend = state.backend,
            devicesText = state.devicesText,
            engineVersion = state.engineVersion,
            busy = runtime.busy,
            status = runtime.status,
            systemMonitor = state.systemMonitor,
            compactDashboard = state.compactDashboard,
            highMemoryWarnings = state.highMemoryWarnings,
            snapshot = snapshot
        )
    }
    val modelSection: @Composable () -> Unit = {
        ModelSection(vm, shell, modelFiles, activeModelDir)
    }
    val promptSection: @Composable () -> Unit = {
        PromptStudio(vm, state.showInfoIcons, state.recentPrompts)
    }
    val generateSection: @Composable () -> Unit = {
        GenerateSection(
            vm = vm,
            busy = runtime.busy,
            progress = runtime.progress,
            status = runtime.status,
            error = runtime.error,
            showPreview = state.showPreview,
            backgroundGeneration = state.backgroundGeneration,
            notificationsGranted = notificationsGranted,
            hasModel = state.modelPath.isNotBlank() || state.diffusionModelPath.isNotBlank(),
            requestNotifications = shell.requestNotifications
        )
    }
    val resultSection: @Composable () -> Unit = {
        ResultSection(vm, runtime, state.showPreview, state.showInfoIcons, modelFiles)
    }
    val paramsSection: @Composable () -> Unit = {
        ParametersSection(vm, state)
    }
    val imageSection: @Composable () -> Unit = {
        ImageSection(vm, shell, state)
    }
    val loraSection: @Composable () -> Unit = {
        LoraSection(vm, state, modelFiles)
    }
    val backendSection: @Composable () -> Unit = {
        BackendSection(vm, state)
    }
    val presetsSection: @Composable () -> Unit = {
        PresetsSection(vm, state)
    }
    val compatibilitySection: @Composable () -> Unit = {
        SectionCard("Compatibility check", collapsible = true, expanded = compatExpanded, onExpandedChange = { compatExpanded = it }) {
            when {
                compatLoading -> Text("Checking local files…", style = MaterialTheme.typography.bodySmall)
                compatReport == null -> Text("Expand to inspect the selected model and backend.", style = MaterialTheme.typography.bodySmall)
                else -> {
                    val report = compatReport!!
                    Text("Format: ${report.format} · ${report.architectureHint}", style = MaterialTheme.typography.bodySmall)
                    Text("Backend available: " + if (report.backendAvailable) "yes" else "no (CPU fallback)", style = MaterialTheme.typography.bodySmall)
                    Text("Required files: ${report.requiredFiles.size}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (report.warnings.isEmpty()) {
                        Text("No compatibility warnings detected.", style = MaterialTheme.typography.labelSmall)
                    } else {
                        report.warnings.forEach { w ->
                            Text("• $w", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
    }
    val historyCard: @Composable () -> Unit = {
        SectionCard(
            "History",
            collapsible = true,
            expanded = historyExpanded,
            onExpandedChange = { historyExpanded = it },
            badge = "${state.history.size}"
        ) { HistorySection(vm) }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 600.dp
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(horizontal = if (wide) 20.dp else 12.dp, vertical = 8.dp)
        ) {
            modeSection()
            dashboardSection()
            if (wide) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.weight(1f)) {
                        modelSection()
                        promptSection()
                        generateSection()
                        resultSection()
                        historyCard()
                    }
                    Column(Modifier.weight(1f)) {
                        paramsSection()
                        imageSection()
                        loraSection()
                        backendSection()
                        presetsSection()
                        compatibilitySection()
                    }
                }
            } else {
                modelSection()
                promptSection()
                generateSection()
                resultSection()
                paramsSection()
                imageSection()
                loraSection()
                backendSection()
                presetsSection()
                compatibilitySection()
                historyCard()
            }
            Spacer(Modifier.height(20.dp))
            Text(
                "Models, LoRAs and Real-ESRGAN weights stay local. Everything runs on-device.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun ModeSelector(mode: GenMode, onSelect: (GenMode) -> Unit) {
    SectionCard("Generation mode", collapsible = false) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.horizontalScroll(rememberScrollState())
        ) {
            GenMode.entries.forEach { m ->
                FilterChip(
                    selected = mode == m,
                    onClick = { onSelect(m) },
                    label = { Text(m.label) }
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(mode.description, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun DashboardSection(
    backend: Backend,
    devicesText: String,
    engineVersion: String,
    busy: Boolean,
    status: String,
    systemMonitor: Boolean,
    compactDashboard: Boolean,
    highMemoryWarnings: Boolean,
    snapshot: MemorySnapshot?
) {
    SectionCard(
        "Performance dashboard",
        info = "Live backend/device state. Keep this near the top for quick checks before generating.",
        collapsible = true
    ) {
        Text(
            "Backend: ${backend.label} · Device: " +
                (if (backend == Backend.CPU) "cpu" else backend.resolve(devicesText)),
            style = MaterialTheme.typography.bodySmall
        )
        Text(
            "Generation: " + if (busy) (status.ifBlank { "running" }) else "idle",
            style = MaterialTheme.typography.bodySmall
        )
        if (engineVersion.isNotBlank()) {
            Text("sd.cpp $engineVersion", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        val m = snapshot
        if (systemMonitor && m != null) {
            Text(m.ramText(), style = MaterialTheme.typography.labelSmall)
            Text(m.processText(), style = MaterialTheme.typography.labelSmall)
            if (!compactDashboard) {
                Text(m.swapText(), style = MaterialTheme.typography.labelSmall)
                Text(m.zramText(), style = MaterialTheme.typography.labelSmall)
                Text(m.cpuText(), style = MaterialTheme.typography.labelSmall)
                Text(m.tempText(), style = MaterialTheme.typography.labelSmall)
                Text(m.gpuText(), style = MaterialTheme.typography.labelSmall)
                Text(m.rootText(), style = MaterialTheme.typography.labelSmall)
            }
            if (highMemoryWarnings && m.ramTotalKb > 0 && m.ramUsedKb.toDouble() / m.ramTotalKb > 0.85) {
                Text(
                    "High memory use (>85%). Consider a smaller resolution or fewer steps.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
            if (highMemoryWarnings && (m.cpuTempC ?: 0f) >= 50f) {
                Text(
                    "Elevated reported temperature (${String.format("%.1f", m.cpuTempC!!)} °C); performance may throttle.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
        } else {
            Text("Enable Resource monitor in Settings for RAM/CPU/thermal details.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun ModelSection(
    vm: MainViewModel,
    shell: AppShellState,
    modelFiles: List<ModelFile>,
    activeModelDir: File
) {
    val s = vm.state
    val r = vm.runtime
    val selectedName = s.modelPath.substringAfterLast('/').ifBlank {
        s.diffusionModelPath.substringAfterLast('/')
    }
    SectionCard(
        "Model",
        info = "Local diffusion model (.gguf or .safetensors). Pick a folder or paste a path, then tap Load model. Weights stay on your device.",
        collapsible = true,
        initiallyExpanded = false,
        badge = selectedName.take(24)
    ) {
        if (!shell.storageGranted) {
            Button(onClick = shell.requestStorageAccess) {
                Text("Grant storage access (read /sdcard/Download)")
            }
            Spacer(Modifier.height(6.dp))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = shell.pickModelFolder) { Text("Pick folder") }
            TextButton(onClick = shell.refreshModels) { Text("Refresh") }
        }
        Text(
            "${activeModelDir.absolutePath} · ${modelFiles.size} model files",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        OutlinedTextField(
            value = s.modelPath,
            onValueChange = { v -> vm.update { it.copy(modelPath = v) } },
            label = { Text("Diffusion model path (.gguf / .safetensors)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = { vm.requestLoad() },
                enabled = !r.busy && (s.modelPath.isNotBlank() || s.diffusionModelPath.isNotBlank()),
                modifier = Modifier.weight(1f)
            ) { Text(if (r.busy && vm.engineStatus == EngineStatus.LOADING) "Loading…" else "Load model") }
            if (vm.engineStatus == EngineStatus.READY && vm.engineStale) {
                OutlinedButton(onClick = { vm.requestLoad() }, enabled = !r.busy) { Text("Reload") }
            }
            if (!r.busy && (vm.engineStatus == EngineStatus.READY || vm.engineStatus == EngineStatus.ERROR)) {
                OutlinedButton(onClick = { vm.unloadModel() }) { Text("Unload") }
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            when (vm.engineStatus) {
                EngineStatus.UNLOADED -> "Engine: unloaded"
                EngineStatus.LOADING -> "Engine: loading weights…"
                EngineStatus.READY -> if (vm.engineStale) "Engine: loaded — settings changed, reload to apply"
                else "Engine: ready"
                EngineStatus.GENERATING -> "Engine: generating"
                EngineStatus.ERROR -> "Engine: load failed"
            },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(4.dp))
        FileList(files = modelFiles, selected = s.modelPath, onSelect = { p -> vm.selectModel(p) })
        OutlinedTextField(
            value = s.vaePath,
            onValueChange = { v -> vm.update { it.copy(vaePath = v) } },
            label = { Text("VAE path (optional)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        var showAdvancedModel by remember { mutableStateOf(false) }
        TextButton(onClick = { showAdvancedModel = !showAdvancedModel }) {
            Text(if (showAdvancedModel) "Hide split-component paths" else "Split-component model paths (advanced)")
        }
        if (showAdvancedModel) {
            Text(
                "For UNet-only / split GGUF workflows. Leave Model path empty and set the " +
                    "diffusion model + text-encoder paths you need (SDXL: clip_l + clip_g; Flux: clip_l + t5xxl). " +
                    "For normal single-file .safetensors/.gguf checkpoints, leave these empty.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedTextField(value = s.diffusionModelPath, onValueChange = { v -> vm.update { it.copy(diffusionModelPath = v) } }, label = { Text("Diffusion model path (UNet, optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = s.clipLPath, onValueChange = { v -> vm.update { it.copy(clipLPath = v) } }, label = { Text("CLIP-L path (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = s.clipGPath, onValueChange = { v -> vm.update { it.copy(clipGPath = v) } }, label = { Text("CLIP-G path (optional, SDXL)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = s.t5xxlPath, onValueChange = { v -> vm.update { it.copy(t5xxlPath = v) } }, label = { Text("T5XXL path (optional, Flux/SD3)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        }
        Spacer(Modifier.height(4.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                if (s.hasModelProfile) "Profile saved for this model" else "No profile for this model",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
            OutlinedButton(onClick = { vm.saveModelProfile() }, enabled = !r.busy) { Text("Save profile") }
            if (s.hasModelProfile) OutlinedButton(onClick = { vm.removeModelProfile() }) { Text("Remove") }
        }
    }
}

@Composable
private fun GenerateSection(
    vm: MainViewModel,
    busy: Boolean,
    progress: Float?,
    status: String,
    error: String?,
    showPreview: Boolean,
    backgroundGeneration: Boolean,
    notificationsGranted: Boolean,
    hasModel: Boolean,
    requestNotifications: () -> Unit
) {
    SectionCard("Generate", collapsible = false) {
        val engineStatus = vm.engineStatus
        val stale = vm.engineStale
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = { vm.generate() },
                enabled = !busy && engineStatus == EngineStatus.READY && !stale,
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    when {
                        busy && engineStatus == EngineStatus.LOADING -> "Loading…"
                        busy -> "Generating…"
                        else -> "Generate"
                    }
                )
            }
            if (busy && engineStatus == EngineStatus.GENERATING) {
                OutlinedButton(onClick = { vm.cancel() }) { Text("Cancel") }
            }
            if (!busy && (engineStatus == EngineStatus.READY || engineStatus == EngineStatus.ERROR)) {
                OutlinedButton(onClick = { vm.unloadModel() }) { Text("Unload") }
            }
            IconButton(onClick = { vm.setFeature(Prefs.SHOW_PREVIEW, !showPreview) }) {
                Icon(
                    imageVector = if (showPreview) Icons.Filled.Visibility else Icons.Filled.VisibilityOff,
                    contentDescription = if (showPreview) "Hide preview" else "Show preview",
                    tint = if (showPreview) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        // Shared engine state line — every screen shows the same lifecycle.
        when {
            engineStatus == EngineStatus.LOADING -> {
                Spacer(Modifier.height(6.dp))
                if (progress != null && progress >= 0f) {
                    LinearProgressIndicator(progress = { progress.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                if (status.isNotBlank()) {
                    Text(status, style = MaterialTheme.typography.labelSmall)
                }
            }
            stale -> {
                Spacer(Modifier.height(6.dp))
                Text(
                    "Model, VAE, backend or flash attention changed since loading.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error
                )
                OutlinedButton(onClick = { vm.requestLoad() }) { Text("Reload to apply") }
            }
            engineStatus == EngineStatus.READY -> {
                Spacer(Modifier.height(4.dp))
                Text("Model ready · weights in memory", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            engineStatus == EngineStatus.UNLOADED && !busy -> {
                Spacer(Modifier.height(4.dp))
                Text(
                    if (hasModel) "No model loaded — tap Load model below."
                    else "Pick a model in Model or the Models tab, then tap Load model.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            engineStatus == EngineStatus.ERROR -> {
                Spacer(Modifier.height(4.dp))
                Text(
                    error ?: "Model failed to load — tap Load model to retry.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
        if (busy && engineStatus == EngineStatus.GENERATING) {
            if (progress != null && progress >= 0f) {
                LinearProgressIndicator(progress = { progress.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
            } else {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            if (!backgroundGeneration) {
                Text(
                    "Background generation is off — keep the app in the foreground or the run may be stopped.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
        } else if (!busy && backgroundGeneration && !notificationsGranted) {
            TextButton(onClick = requestNotifications) { Text("Allow notifications for background progress") }
        }
        if (status.isNotBlank() && engineStatus != EngineStatus.LOADING) {
            Spacer(Modifier.height(4.dp))
            Text(status, style = MaterialTheme.typography.labelSmall)
        }
        if (error != null && engineStatus != EngineStatus.ERROR) {
            Spacer(Modifier.height(4.dp))
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                    Text(error, color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                    TextButton(onClick = { vm.dismissError() }) { Text("Dismiss") }
                }
            }
        }
    }
}

@Composable
private fun ResultSection(
    vm: MainViewModel,
    runtime: com.tensorflow.RuntimeState,
    showPreview: Boolean,
    showInfoIcons: Boolean,
    modelFiles: List<ModelFile>
) {
    if (!showPreview) {
        if (runtime.resultImage != null) {
            Text(
                "Preview hidden — generation continues and results are saved to history.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            SectionCard("Upscale (preview hidden)", collapsible = true, initiallyExpanded = false) {
                UpscalerSection(vm, modelFiles, showInfoIcons, runtime.busy, runtime.resultImage != null)
            }
        }
        return
    }
    val bmp = runtime.resultImage ?: return
    SectionCard("Result (${runtime.resultW}×${runtime.resultH})", collapsible = true) {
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
            OutlinedButton(onClick = { vm.saveResult() }, enabled = !runtime.busy) { Text("Save PNG") }
        }
        if (runtime.savedUri != null) {
            Text("Saved: ${runtime.savedUri}", style = MaterialTheme.typography.labelSmall)
        }
        HorizontalDivider(Modifier.padding(vertical = 8.dp))
        UpscalerSection(vm, modelFiles, showInfoIcons, runtime.busy, true)
    }
}

@Composable
private fun UpscalerSection(
    vm: MainViewModel,
    modelFiles: List<ModelFile>,
    showInfoIcons: Boolean,
    busy: Boolean,
    hasResult: Boolean
) {
    val s = vm.state
    Column {
        Text("Real-ESRGAN upscale", fontWeight = FontWeight.SemiBold)
        OutlinedTextField(
            value = s.upscalerModel,
            onValueChange = { v -> vm.update { it.copy(upscalerModel = v) } },
            label = { Text("Upscaler model (.gguf / .safetensors)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        val candidates = modelFiles.filter {
            val n = it.name.lowercase()
            n.contains("esrgan") || n.contains("upscal")
        }
        FileList(
            files = candidates,
            selected = s.upscalerModel,
            onSelect = { p -> vm.update { it.copy(upscalerModel = p) } },
            maxHeight = 120.dp
        )
        InfoSliderRow(
            "Tile size", "Upscaling runs in tiles to save RAM. 128 is safe; larger tiles are faster but use more memory.",
            s.upscaleTile, 64, 512, 64, "px", showInfoIcons
        ) { v -> vm.update { it.copy(upscaleTile = v) } }
        Button(
            onClick = { vm.upscale() },
            enabled = !busy && hasResult,
            modifier = Modifier.fillMaxWidth()
        ) { Text("Upscale") }
    }
}

@Composable
private fun ParametersSection(vm: MainViewModel, state: com.tensorflow.AppState) {
    SectionCard(
        "Generation parameters",
        "Resolution, sampling steps, CFG guidance and seed control the generation. " +
            "Tap the '?' icons for details on each parameter.",
        collapsible = true
    ) {
        InfoSliderRow("Width", "Output image width. Multiples of 64 work best with Stable Diffusion 1.x/2.x. Bigger costs more RAM and time.", state.width, 256, 1024, 64, "px", state.showInfoIcons) { v -> vm.update { it.copy(width = v) } }
        InfoSliderRow("Height", "Output image height. Multiples of 64 work best. 512x512 is the sweet spot for SD1.x on a phone.", state.height, 256, 1024, 64, "px", state.showInfoIcons) { v -> vm.update { it.copy(height = v) } }
        InfoSliderRow("Steps", "How many denoising steps. 15-25 is typical; more steps refine details but take proportionally longer.", state.steps, 1, 50, 1, "", state.showInfoIcons) { v -> vm.update { it.copy(steps = v) } }
        InfoFloatSliderRow("CFG scale", "How strictly the image follows the prompt. Low values: creative; high values: literal, can look over-saturated. 5-8 is typical.", state.cfg, 1f, 15f, "%.1f", state.showInfoIcons) { v -> vm.update { it.copy(cfg = v) } }

        // Local text buffer allows clearing, backspacing and editing digit by digit.
        var seedText by remember { mutableStateOf(if (state.seed < 0) "" else state.seed.toString()) }
        LaunchedEffect(state.seed) {
            val desired = if (state.seed < 0) "" else state.seed.toString()
            if (seedText != desired) seedText = desired
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = seedText,
                onValueChange = { raw ->
                    val filtered = raw.filter { it.isDigit() || it == '-' }
                    seedText = filtered
                    val parsed = filtered.trim().toLongOrNull()
                    vm.update { it.copy(seed = parsed ?: -1L) }
                },
                label = { Text("Seed") },
                placeholder = { Text("random") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            if (state.showInfoIcons) InfoIcon(
                "Fixed seeds reproduce the same image from the same prompt and settings. " +
                    "Leave blank for a new random seed every generation."
            )
            Spacer(Modifier.width(8.dp))
            OutlinedButton(onClick = { vm.update { it.copy(seed = -1L) } }) { Text("Random") }
        }
        Spacer(Modifier.height(6.dp))
        Text("Sampler", style = MaterialTheme.typography.labelMedium)
        if (state.showInfoIcons) InfoIcon("The numerical solver. euler_a is fast and creative; dpm++2m gives very clean results at 20+ steps; lcm is made for few-step generation.")
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SAMPLERS.forEach { s ->
                FilterChip(selected = state.sampler == s, onClick = { vm.update { it.copy(sampler = s) } }, label = { Text(s) })
            }
        }
        Text("Scheduler", style = MaterialTheme.typography.labelMedium)
        if (state.showInfoIcons) InfoIcon("How noise levels are spread across steps. karras and exponential usually give sharper results than discrete.")
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SCHEDULERS.forEach { s ->
                FilterChip(selected = state.scheduler == s, onClick = { vm.update { it.copy(scheduler = s) } }, label = { Text(s) })
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Flash attention", modifier = Modifier.weight(1f))
            if (state.showInfoIcons) InfoIcon("A faster, memory-friendlier attention kernel. Try it — if a model produces artifacts with it on, turn it off.")
            Switch(checked = state.flashAttn, onCheckedChange = { v -> vm.update { it.copy(flashAttn = v) } })
        }
    }
}

@Composable
private fun ImageSection(vm: MainViewModel, shell: AppShellState, state: com.tensorflow.AppState) {
    val contextual = state.genMode != GenMode.TXT2IMG
    SectionCard(
        "Image-to-image & inpainting",
        "Pick an initial image, set the denoise strength, and for Inpaint paint a mask over the region to repaint.",
        collapsible = true,
        initiallyExpanded = contextual,
        badge = if (contextual) state.genMode.label else null
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = shell.pickImage, enabled = !vm.runtime.busy) { Text("Pick initial image") }
            if (state.initImage != null) {
                Spacer(Modifier.width(8.dp))
                Image(
                    bitmap = state.initImage!!.asImageBitmap(),
                    contentDescription = "Initial image",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .padding(2.dp)
                        .height(56.dp)
                        .aspectRatio(state.initW.toFloat() / state.initH.toFloat().coerceAtLeast(1f))
                        .clickable(role = Role.Button, onClickLabel = "Remove initial image") { vm.clearInitImage() }
                )
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text("${state.initW}×${state.initH} · tap to remove", style = MaterialTheme.typography.labelSmall)
                    TextButton(onClick = { vm.useInitImageSize() }) { Text("Use image size for output") }
                }
            }
        }
        if (state.initImage == null) {
            Text(
                if (contextual) "No initial image selected — pick one to use ${state.genMode.label}."
                else "No initial image selected — Text to image mode ignores init images and masks.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            InfoFloatSliderRow("Denoise strength", "0.1 keeps most of the original image; 1.0 ignores it almost entirely. Around 0.5 balances fidelity and change.", state.strength, 0.05f, 1f, "%.2f", state.showInfoIcons) { v -> vm.update { it.copy(strength = v) } }
            Spacer(Modifier.height(6.dp))
            MaskEditor(
                image = state.initImage,
                imageWidth = state.initW,
                imageHeight = state.initH,
                strokes = state.maskStrokes,
                brushRadius = state.maskBrushSize,
                inverted = state.maskInverted,
                showInfo = state.showInfoIcons,
                onStroke = { vm.addMaskStroke(it) },
                onUndo = { vm.undoMaskStroke() },
                onClear = { vm.clearMaskStrokes() },
                onInvertedChange = { vm.setMaskInverted(it) },
                onBrushSizeChange = { vm.setMaskBrushSize(it) }
            )
        }
    }
}

@Composable
private fun LoraSection(vm: MainViewModel, state: com.tensorflow.AppState, modelFiles: List<ModelFile>) {
    SectionCard("LoRA", "Small adapter models that shift style or subject. Combine several and weight each from 0 to 2.", collapsible = true, initiallyExpanded = false) {
        val candidates = modelFiles.filter {
            val n = it.name.lowercase()
            n.contains("lora") || n.contains("lcm") || n.contains("hyper") || n.contains("style")
        }
        val allCandidates = if (candidates.isEmpty()) modelFiles else candidates
        if (allCandidates.isEmpty()) {
            Text("No model files in the selected folder (LoRA names usually contain 'lora').", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(lora.path.substringAfterLast('/'), style = MaterialTheme.typography.bodySmall)
                        if (state.showInfoIcons) InfoIcon("How strongly this LoRA is applied. 1.0 = full effect.")
                    }
                    Slider(
                        value = lora.weight,
                        onValueChange = { w -> vm.update { s -> s.copy(loras = s.loras.map { if (it.path == lora.path) it.copy(weight = w) else it }) } },
                        valueRange = 0f..2f
                    )
                }
                Text(String.format("%.2f", lora.weight), style = MaterialTheme.typography.labelSmall)
                Switch(
                    checked = lora.enabled,
                    onCheckedChange = { en -> vm.update { s -> s.copy(loras = s.loras.map { if (it.path == lora.path) it.copy(enabled = en) else it }) } }
                )
            }
        }
    }
}

@Composable
private fun BackendSection(vm: MainViewModel, state: com.tensorflow.AppState) {
    SectionCard(
        "Compute backend",
        "Choose where the diffusion math runs. Vulkan is the recommended default for the Mali-G710 GPU. If the GPU driver misbehaves (artifacts, crashes), switch to OpenCL or fall back to the CPU. The model reloads on switch.",
        collapsible = true,
        initiallyExpanded = false
    ) {
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Backend.entries.forEach { b ->
                val available = b.isAvailable(state.devicesText)
                FilterChip(
                    selected = state.backend == b,
                    onClick = { vm.selectBackend(b) },
                    label = { Text(if (available) b.label else "${b.label} (n/a)") },
                    enabled = !vm.runtime.busy
                )
            }
        }
        Text("Active device: " + (if (state.backend == Backend.CPU) "cpu" else state.backend.resolve(state.devicesText)), style = MaterialTheme.typography.bodySmall)
        if (state.engineVersion.isNotBlank()) {
            Text("sd.cpp ${state.engineVersion}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        TextButton(onClick = { vm.refreshDevices() }) { Text("Refresh devices") }
    }
}

@Composable
private fun PresetsSection(vm: MainViewModel, state: com.tensorflow.AppState) {
    SectionCard(
        "Presets",
        "Save the current settings as a named preset and reapply it later. The Default preset restores built-in defaults.",
        collapsible = true,
        initiallyExpanded = false
    ) {
        var presetName by remember { mutableStateOf("") }
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(value = presetName, onValueChange = { presetName = it }, label = { Text("New preset name") }, singleLine = true, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(8.dp))
            OutlinedButton(onClick = { if (presetName.isNotBlank()) { vm.savePresetAs(presetName.trim()); presetName = "" } }, enabled = presetName.isNotBlank() && !vm.runtime.busy) { Text("Save") }
        }
        Spacer(Modifier.height(6.dp))
        state.presets.forEach { preset ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                Text(preset.name + if (preset.builtin) " (built-in)" else "", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                OutlinedButton(onClick = { vm.applyPreset(preset) }) { Text("Apply") }
                if (!preset.builtin) TextButton(onClick = { vm.deletePreset(preset) }) { Text("Delete") }
            }
        }
    }
}
