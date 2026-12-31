package com.saife48.tensordiff.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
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
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.saife48.tensordiff.MainViewModel
import com.saife48.tensordiff.ui.navigation.AppRoute
import kotlinx.coroutines.launch
import com.saife48.tensordiff.engine.Backend
import com.saife48.tensordiff.engine.ImageUtils
import com.saife48.tensordiff.engine.LogStore
import com.saife48.tensordiff.engine.LoraSelection
import com.saife48.tensordiff.engine.Prefs
import java.io.File

private val SAMPLERS = listOf("euler_a", "euler", "dpm++2m", "dpm++2m_sde", "heun", "lcm", "dpm2")
private val SCHEDULERS = listOf("discrete", "karras", "exponential", "sgm_uniform", "simple", "kl_optimal")

private fun hasStorageAccess(context: Context): Boolean =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        Environment.isExternalStorageManager()
    } else {
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_EXTERNAL_STORAGE) ==
            PackageManager.PERMISSION_GRANTED
    }

private fun hasNotificationAccess(context: Context): Boolean =
    Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TensorDiffApp(vm: MainViewModel = viewModel()) {
    val state = vm.state
    val context = LocalContext.current

    val downloadsDir = remember {
        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
    }
    var modelFiles by remember { mutableStateOf<List<File>>(emptyList()) }
    var activeModelDir by remember { mutableStateOf(downloadsDir) }
    var storageGranted by remember { mutableStateOf(false) }
    var notificationsGranted by remember { mutableStateOf(false) }
    val refreshKey = remember { mutableIntStateOf(0) }

    fun refresh() {
        val saved = Prefs.getString(context, Prefs.MODEL_DIR)
        activeModelDir = File(saved).takeIf { it.isDirectory } ?: downloadsDir
        modelFiles = ImageUtils.listModelFiles(activeModelDir)
        storageGranted = hasStorageAccess(context)
        notificationsGranted = hasNotificationAccess(context)
    }

    LaunchedEffect(refreshKey.intValue) { refresh() }

    val notifLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { notificationsGranted = it }

    LaunchedEffect(storageGranted) {
        if (Build.VERSION.SDK_INT >= 33 && !notificationsGranted) {
            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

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

    val pickModelFolder = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            } catch (_: Throwable) {
            }
            val path = ImageUtils.treeUriToPath(context, uri)
            if (path != null) {
                Prefs.setString(context, Prefs.MODEL_DIR, path)
                LogStore.i("model", "Model folder selected: $path")
                Toast.makeText(context, "Model folder: $path", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(
                    context,
                    "Could not resolve folder path. Grant storage access and pick a folder on internal storage.",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
        refreshKey.intValue++
    }

    fun requestStorageAccess() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                context.startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                        Uri.parse("package:${context.packageName}")
                    )
                )
            } catch (t: Throwable) {
                context.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
            }
        } else {
            requestReadPermission.launch(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
    }

    val appVersion = remember { appVersionName(context) }
    val scrollState = rememberScrollState()
    val scope = rememberCoroutineScope()
    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route ?: AppRoute.Generate.route
    val destinations = listOf(AppRoute.Generate, AppRoute.History, AppRoute.Models, AppRoute.Settings)

    var showLogs by remember { mutableStateOf(false) }
    if (showLogs) {
        LogViewerDialog(
            onDismiss = { showLogs = false },
            settingsSummary = { vm.logSettingsSummary() }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Local Diffusion", fontWeight = FontWeight.Bold)
                        Text(
                            "Pixel Edition · on-device · v$appVersion",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                actions = {
                    TextButton(onClick = { scope.launch { scrollState.animateScrollTo(0) } }) { Text("Top") }
                    IconButton(onClick = { showLogs = true }) {
                        Icon(Icons.Filled.BugReport, contentDescription = "Debug logs")
                    }
                }
            )
        },
        bottomBar = {
            NavigationBar {
                destinations.forEach { dest ->
                    val icon = when (dest) {
                        AppRoute.Generate -> Icons.Filled.AutoAwesome
                        AppRoute.History -> Icons.Filled.History
                        AppRoute.Models -> Icons.Filled.Folder
                        AppRoute.Settings -> Icons.Filled.Settings
                    }
                    NavigationBarItem(
                        selected = currentRoute == dest.route,
                        onClick = {
                            navController.navigate(dest.route) {
                                popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        icon = { Icon(icon, contentDescription = dest.label) },
                        label = { Text(dest.label) }
                    )
                }
            }
        }
    ) { padding ->
        NavHost(
            navController = navController,
            startDestination = AppRoute.Generate.route,
            modifier = Modifier.fillMaxSize().padding(padding)
        ) {
            composable(AppRoute.Generate.route) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(scrollState)
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
            // -------------------------------------------------- Performance dashboard (top)
            SectionCard(
                "Performance dashboard",
                "Live device/backend state. Keep this near the top for quick checks before generating."
            ) {
                val snap = remember { mutableStateOf<com.saife48.tensordiff.engine.MemorySnapshot?>(null) }
                LaunchedEffect(state.systemMonitor) {
                    if (state.systemMonitor) {
                        while (true) {
                            snap.value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { com.saife48.tensordiff.engine.SystemMonitor.snapshot() }
                            kotlinx.coroutines.delay(2000)
                        }
                    } else {
                        snap.value = null
                    }
                }
                Text("Backend: ${state.backend.label} · Device: " + (if (state.backend == Backend.CPU) "cpu" else state.backend.resolve(state.devicesText)), style = MaterialTheme.typography.bodySmall)
                Text("Generation: " + if (state.busy) (state.status.ifBlank { "running" }) else "idle", style = MaterialTheme.typography.bodySmall)
                if (state.engineVersion.isNotBlank()) {
                    Text("sd.cpp ${state.engineVersion}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                val m = snap.value
                if (state.systemMonitor && m != null) {
                    Text(m.ramText(), style = MaterialTheme.typography.labelSmall)
                    Text(m.swapText(), style = MaterialTheme.typography.labelSmall)
                    Text(m.zramText(), style = MaterialTheme.typography.labelSmall)
                    Text(m.rootText(), style = MaterialTheme.typography.labelSmall)
                } else {
                    Text("Enable System resource monitor in Settings for RAM/swap/zRAM details.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            // -------------------------------------------------- Backend
            SectionCard(
                "Compute backend",
                "Choose where the diffusion math runs. Vulkan is the recommended default for " +
                    "the Mali-G710 GPU. If the GPU driver misbehaves (artifacts, crashes), " +
                    "switch to OpenCL or fall back to the CPU. The model reloads on switch."
            ) {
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
                    "Active device: " +
                        (if (state.backend == Backend.CPU) "cpu"
                        else state.backend.resolve(state.devicesText)),
                    style = MaterialTheme.typography.bodySmall
                )
                if (state.engineVersion.isNotBlank()) {
                    Text(
                        "sd.cpp ${state.engineVersion}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                TextButton(onClick = { vm.refreshDevices() }) { Text("Refresh devices") }
            }

            // -------------------------------------------------- Model
            SectionCard(
                "Model",
                "Local diffusion model (.gguf or .safetensors). Tap 'Pick folder' to browse " +
                    "any folder, or paste a path directly. Tap 'Load model' to load weights " +
                    "before generating. Weights stay on your device; nothing is uploaded."
            ) {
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
                    TextButton(onClick = { pickModelFolder.launch(null) }) { Text("Pick folder") }
                    TextButton(onClick = { refreshKey.intValue++ }) { Text("Refresh") }
                }
                Text(
                    "${activeModelDir.absolutePath} · ${modelFiles.size} model files",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = state.modelPath,
                    onValueChange = { v -> vm.update { it.copy(modelPath = v) } },
                    label = { Text("Diffusion model path (.gguf / .safetensors)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { vm.loadModel() },
                        enabled = !state.busy && (state.modelPath.isNotBlank() || state.diffusionModelPath.isNotBlank()),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(if (state.busy) "Loading…" else "Load model")
                    }
                    OutlinedButton(
                        onClick = { vm.cancel() },
                        enabled = state.busy
                    ) {
                        Text("Cancel")
                    }
                }
                Spacer(Modifier.height(4.dp))
                FileList(
                    files = modelFiles,
                    selected = state.modelPath,
                    onSelect = { p -> vm.selectModel(p) }
                )
                OutlinedTextField(
                    value = state.vaePath,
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
                    OutlinedTextField(
                        value = state.diffusionModelPath,
                        onValueChange = { v -> vm.update { it.copy(diffusionModelPath = v) } },
                        label = { Text("Diffusion model path (UNet, optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = state.clipLPath,
                        onValueChange = { v -> vm.update { it.copy(clipLPath = v) } },
                        label = { Text("CLIP-L path (optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = state.clipGPath,
                        onValueChange = { v -> vm.update { it.copy(clipGPath = v) } },
                        label = { Text("CLIP-G path (optional, SDXL)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = state.t5xxlPath,
                        onValueChange = { v -> vm.update { it.copy(t5xxlPath = v) } },
                        label = { Text("T5XXL path (optional, Flux/SD3)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Spacer(Modifier.height(4.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        if (state.hasModelProfile) "Profile saved for this model" else "No profile for this model",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedButton(onClick = { vm.saveModelProfile() }, enabled = !state.busy) {
                        Text("Save profile")
                    }
                    if (state.hasModelProfile) {
                        OutlinedButton(onClick = { vm.removeModelProfile() }) { Text("Remove") }
                    }
                }
            }

            // -------------------------------------------------- Presets
            SectionCard(
                "Presets",
                "Save the current settings as a named preset and reapply it later. " +
                    "The Default preset restores the built-in defaults and cannot be deleted."
            ) {
                var presetName by remember { mutableStateOf("") }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = presetName,
                        onValueChange = { presetName = it },
                        label = { Text("New preset name") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    OutlinedButton(
                        onClick = {
                            if (presetName.isNotBlank()) {
                                vm.savePresetAs(presetName.trim())
                                presetName = ""
                            }
                        },
                        enabled = presetName.isNotBlank() && !state.busy
                    ) { Text("Save") }
                }
                Spacer(Modifier.height(6.dp))
                state.presets.forEach { preset ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)
                    ) {
                        Text(
                            preset.name + if (preset.builtin) " (built-in)" else "",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedButton(onClick = { vm.applyPreset(preset) }) { Text("Apply") }
                        if (!preset.builtin) {
                            TextButton(onClick = { vm.deletePreset(preset) }) { Text("Delete") }
                        }
                    }
                }
            }

            // -------------------------------------------------- Prompt
            SectionCard("Prompt studio", collapsible = true) {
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

            // -------------------------------------------------- Parameters
            SectionCard(
                "Generation parameters",
                "Resolution, sampling steps, CFG guidance and seed control the generation. " +
                    "Tap the '?' icons for details on each parameter."
            ) {
                InfoSliderRow(
                    "Width", "Output image width. Multiples of 64 work best with Stable Diffusion 1.x/2.x. Bigger costs more RAM and time.",
                    state.width, 256, 1024, 64, "px", state.showInfoIcons
                ) { v -> vm.update { it.copy(width = v) } }
                InfoSliderRow(
                    "Height", "Output image height. Multiples of 64 work best. 512x512 is the sweet spot for SD1.x on a phone.",
                    state.height, 256, 1024, 64, "px", state.showInfoIcons
                ) { v -> vm.update { it.copy(height = v) } }
                InfoSliderRow(
                    "Steps", "How many denoising steps. 15-25 is typical; more steps refine details but take proportionally longer.",
                    state.steps, 1, 50, 1, "", state.showInfoIcons
                ) { v -> vm.update { it.copy(steps = v) } }
                InfoFloatSliderRow(
                    "CFG scale", "How strictly the image follows the prompt. Low values: creative; high values: literal, can look over-saturated. 5-8 is typical.",
                    state.cfg, 1f, 15f, "%.1f", state.showInfoIcons
                ) { v -> vm.update { it.copy(cfg = v) } }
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
                    if (state.showInfoIcons) InfoIcon(
                        "Fixed seeds reproduce the same image from the same prompt and settings. " +
                            "Negative = a new random seed every generation."
                    )
                    Spacer(Modifier.width(8.dp))
                    OutlinedButton(onClick = { vm.update { it.copy(seed = -1L) } }) { Text("Random") }
                }
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Sampler", style = MaterialTheme.typography.labelMedium)
                    if (state.showInfoIcons) InfoIcon(
                        "The numerical solver. euler_a is fast and creative; dpm++2m gives very " +
                            "clean results at 20+ steps; lcm is made for few-step generation."
                    )
                }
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
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Scheduler", style = MaterialTheme.typography.labelMedium)
                    if (state.showInfoIcons) InfoIcon(
                        "How noise levels are spread across steps. karras and exponential " +
                            "usually give sharper results than discrete."
                    )
                }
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
                    if (state.showInfoIcons) InfoIcon(
                        "A faster, memory-friendlier attention kernel. Try it — if a model " +
                            "produces artifacts with it on, turn it off."
                    )
                    Switch(
                        checked = state.flashAttn,
                        onCheckedChange = { v ->
                            vm.update { it.copy(flashAttn = v) }
                        }
                    )
                }
            }

            // -------------------------------------------------- Img2Img + Inpainting
            SectionCard(
                "Image-to-image & inpainting",
                "Start from a photo instead of pure noise: pick an image, set the denoise " +
                    "strength, and optionally paint a mask so only the painted region is " +
                    "regenerated (inpainting)."
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(onClick = { pickImage.launch("image/*") }, enabled = !state.busy) {
                        Text("Pick initial image")
                    }
                    if (state.initImage != null) {
                        Spacer(Modifier.width(8.dp))
                        Image(
                            bitmap = state.initImage.asImageBitmap(),
                            contentDescription = "Initial image",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .padding(2.dp)
                                .height(56.dp)
                                .aspectRatio(state.initW.toFloat() / state.initH.toFloat())
                                .clickable { vm.clearInitImage() }
                        )
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                "${state.initW}×${state.initH} · tap to remove",
                                style = MaterialTheme.typography.labelSmall
                            )
                            TextButton(onClick = { vm.useInitImageSize() }) {
                                Text("Use image size for output")
                            }
                        }
                    }
                }
                if (state.initImage != null) {
                    InfoFloatSliderRow(
                        "Denoise strength", "0.1 keeps most of the original image; 1.0 ignores it almost entirely. Around 0.5 balances fidelity and change.",
                        state.strength, 0.05f, 1f, "%.2f", state.showInfoIcons
                    ) { v -> vm.update { it.copy(strength = v) } }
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
                } else {
                    Text(
                        "No initial image selected — text-to-image mode will be used.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // -------------------------------------------------- LoRA
            SectionCard(
                "LoRA",
                "Small adapter models that shift the style or subject of the base model. " +
                    "Combine several and weight each from 0 to 2."
            ) {
                val candidates = modelFiles.filter {
                    val n = it.name.lowercase()
                    n.contains("lora") || n.contains("lcm") || n.contains("hyper") || n.contains("style")
                }
                val allCandidates = if (candidates.isEmpty()) modelFiles else candidates
                if (allCandidates.isEmpty()) {
                    Text(
                        "No model files in the selected folder (LoRA names usually contain 'lora').",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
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
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    lora.path.substringAfterLast('/'),
                                    style = MaterialTheme.typography.bodySmall
                                )
                                if (state.showInfoIcons) InfoIcon(
                                    "How strongly this LoRA is applied. 1.0 = full effect."
                                )
                            }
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

            // -------------------------------------------------- Generate
            SectionCard("Generate", collapsible = false) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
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
                IconButton(onClick = {
                    vm.setFeature(Prefs.SHOW_PREVIEW, !state.showPreview)
                }) {
                    Icon(
                        imageVector = if (state.showPreview) Icons.Filled.Visibility
                        else Icons.Filled.VisibilityOff,
                        contentDescription = if (state.showPreview) "Hide preview" else "Show preview",
                        tint = if (state.showPreview) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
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
                if (!state.backgroundGeneration) {
                    Text(
                        "Background generation is off — keep the app in the foreground or the run may be stopped.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            } else if (state.backgroundGeneration && !notificationsGranted) {
                TextButton(onClick = {
                    notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }) {
                    Text("Allow notifications for background progress")
                }
            }
            if (state.status.isNotBlank()) {
                Text(state.status, style = MaterialTheme.typography.labelSmall)
            }
            state.error?.let {
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }

            // -------------------------------------------------- Result
            if (!state.showPreview) {
                Text(
                    "Preview hidden — generation continues and results are saved to history.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (state.showPreview) {
                state.resultImage?.let { bmp ->
                    SectionCard("Result (${state.resultW}×${state.resultH})", collapsible = true) {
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
                            OutlinedButton(
                                onClick = { vm.saveResult() },
                                enabled = !state.busy
                            ) { Text("Save PNG") }
                        }
                        if (state.savedUri != null) {
                            Text("Saved: ${state.savedUri}", style = MaterialTheme.typography.labelSmall)
                        }
                        HorizontalDivider(Modifier.padding(vertical = 8.dp))
                        UpscalerSection(vm, modelFiles)
                    }
                }
            } else {
                // Preview hidden: keep upscaling reachable without the preview.
                if (state.resultImage != null) {
                    SectionCard("Upscale (preview hidden)", collapsible = true, initiallyExpanded = false) {
                        UpscalerSection(vm, modelFiles)
                    }
                }
            }

            // History and Settings are available from the bottom navigation tabs.

            Spacer(Modifier.height(24.dp))
            Text(
                "Models, LoRAs and Real-ESRGAN weights stay local. Everything runs on-device.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(16.dp))
            }
                }
            }
            composable(AppRoute.History.route) {
                Column(
                    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp)
                ) {
                    SectionCard(
                        "Generation history",
                        "Every generated image with its full metadata (prompt, seed, sampler, ...), " +
                            "stored in app-private storage. Tap a thumbnail for details, to reuse its " +
                            "settings or to delete it. Survives app updates."
                    ) {
                        HistoryPanel(
                            entries = state.history,
                            loadBitmap = { entry -> loadHistoryBitmap(context, entry) },
                            onReuse = { vm.reuseHistoryParams(it) },
                            onDelete = { vm.deleteHistoryEntry(it) },
                            onClearAll = { vm.clearHistory() }
                        )
                    }
                }
            }
            composable(AppRoute.Models.route) {
                Column(
                    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp)
                ) {
                    SectionCard(
                        "Model manager",
                        "Local diffusion model (.gguf or .safetensors). Tap 'Pick folder' to browse " +
                            "any folder, or paste a path directly. Tap 'Load model' to load weights " +
                            "before generating. Weights stay on your device; nothing is uploaded."
                    ) {
                        if (!storageGranted) {
                            Button(onClick = { requestStorageAccess() }) { Text("Grant storage access (read /sdcard/Download)") }
                            Spacer(Modifier.height(6.dp))
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = { pickModelFolder.launch(null) }) { Text("Pick folder") }
                            TextButton(onClick = { refreshKey.intValue++ }) { Text("Refresh") }
                        }
                        Text(
                            "${activeModelDir.absolutePath} · ${modelFiles.size} model files",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedTextField(
                            value = state.modelPath,
                            onValueChange = { v -> vm.update { it.copy(modelPath = v) } },
                            label = { Text("Diffusion model path (.gguf / .safetensors)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(4.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { vm.loadModel() },
                                enabled = !state.busy && (state.modelPath.isNotBlank() || state.diffusionModelPath.isNotBlank()),
                                modifier = Modifier.weight(1f)
                            ) { Text(if (state.busy) "Loading…" else "Load model") }
                            OutlinedButton(onClick = { vm.cancel() }, enabled = state.busy) { Text("Cancel") }
                        }
                        Spacer(Modifier.height(4.dp))
                        FileList(files = modelFiles, selected = state.modelPath, onSelect = { p -> vm.selectModel(p) })
                        OutlinedTextField(
                            value = state.vaePath,
                            onValueChange = { v -> vm.update { it.copy(vaePath = v) } },
                            label = { Text("VAE path (optional)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(4.dp))
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                if (state.hasModelProfile) "Profile saved for this model" else "No profile for this model",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedButton(onClick = { vm.saveModelProfile() }, enabled = !state.busy) { Text("Save profile") }
                            if (state.hasModelProfile) { OutlinedButton(onClick = { vm.removeModelProfile() }) { Text("Remove") } }
                        }
                    }
                }
            }
            composable(AppRoute.Settings.route) {
                Column(
                    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp)
                ) {
                    SectionCard("Settings", "All optional features can be switched on or off here. Choices persist.") {
                        SettingsPanel(
                            showPreview = state.showPreview,
                            autoHistory = state.autoHistory,
                            backgroundGeneration = state.backgroundGeneration,
                            systemMonitor = state.systemMonitor,
                            autoModelProfiles = state.autoModelProfiles,
                            showInfoIcons = state.showInfoIcons,
                            onToggle = { key, value -> vm.setFeature(key, value) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun UpscalerSection(vm: MainViewModel, modelFiles: List<File>) {
    val state = vm.state
    Column {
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
        InfoSliderRow(
            "Tile size", "Upscaling runs in tiles to save RAM. 128 is safe; larger tiles are faster but use more memory.",
            state.upscaleTile, 64, 512, 64, "px", state.showInfoIcons
        ) { v -> vm.update { it.copy(upscaleTile = v) } }
        Button(
            onClick = { vm.upscale() },
            enabled = !state.busy && state.resultImage != null,
            modifier = Modifier.fillMaxWidth()
        ) { Text("Upscale") }
    }
}

private fun appVersionName(context: Context): String =
    try {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "?"
    } catch (_: Throwable) {
        "?"
    }
