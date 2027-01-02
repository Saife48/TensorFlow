package com.tensorflow

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.tensorflow.engine.Backend
import com.tensorflow.engine.EngineState
import com.tensorflow.engine.EngineStatus
import com.tensorflow.engine.GenEngine
import com.tensorflow.engine.GenMode
import com.tensorflow.engine.GenParams
import com.tensorflow.engine.HistoryEntry
import com.tensorflow.engine.HistoryStore
import com.tensorflow.engine.ImageUtils
import com.tensorflow.engine.LogStore
import com.tensorflow.engine.LoraSelection
import com.tensorflow.engine.MaskStroke
import com.tensorflow.engine.ModelProfileStore
import com.tensorflow.engine.NativeSD
import com.tensorflow.engine.PromptStore
import com.tensorflow.engine.Preset
import com.tensorflow.engine.PresetStore
import com.tensorflow.engine.Prefs
import com.tensorflow.engine.SettingsStore
import com.tensorflow.ui.theme.AppTheme
import com.tensorflow.ui.theme.ThemeConfig
import com.tensorflow.ui.theme.ThemeStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.random.Random

data class AppState(
    // Engine / device
    val backend: Backend = Backend.VULKAN,
    val devicesText: String = "",
    val systemInfo: String = "",
    val engineVersion: String = "",

    // Model
    val modelPath: String = "",
    val vaePath: String = "",
    val diffusionModelPath: String = "",
    val clipLPath: String = "",
    val clipGPath: String = "",
    val t5xxlPath: String = "",
    val hasModelProfile: Boolean = false,
    val loras: List<LoraSelection> = emptyList(),

    // Generation parameters
    val genMode: GenMode = GenMode.TXT2IMG,
    val prompt: String = "a photo of a cat, highly detailed",
    val negative: String = "blurry, low quality, watermark",
    val width: Int = 512,
    val height: Int = 512,
    val steps: Int = 20,
    val cfg: Float = 6.0f,
    val seed: Long = -1L,
    val sampler: String = "euler_a",
    val scheduler: String = "discrete",
    val strength: Float = 0.6f,
    val flashAttn: Boolean = false,

    // Image-to-image
    val initImage: Bitmap? = null,
    val initRgb: ByteArray? = null,
    val initW: Int = 0,
    val initH: Int = 0,

    // Inpainting
    val maskStrokes: List<MaskStroke> = emptyList(),
    val maskBrushSize: Float = 0.04f,
    val maskInverted: Boolean = false,

    // Upscaling
    val upscalerModel: String = "",
    val upscaleTile: Int = 128,

    // Optional feature toggles (persisted)
    val showPreview: Boolean = true,
    val autoHistory: Boolean = true,
    val galleryAutoSave: Boolean = false,
    val galleryDir: String = "Pictures/TensorFlow",
    val backgroundGeneration: Boolean = true,
    val systemMonitor: Boolean = true,
    val autoModelProfiles: Boolean = true,
    val showInfoIcons: Boolean = true,
    val compactLayout: Boolean = false,
    val developerMode: Boolean = false,
    val verboseLogging: Boolean = false,
    val diagnosticOverlay: Boolean = false,
    val notifyCompletion: Boolean = true,
    val notifyProgress: Boolean = true,
    val notifyError: Boolean = true,
    val monitorIntervalMs: Int = 2000,
    val compactDashboard: Boolean = false,
    val highMemoryWarnings: Boolean = true,

    // Stores
    val history: List<HistoryEntry> = emptyList(),
    val presets: List<Preset> = emptyList(),
    val recentPrompts: List<String> = emptyList()
)

/**
 * Fast-changing execution state kept separate from [AppState] so progress
 * ticks and status updates do not recompose static configuration sections.
 */
data class RuntimeState(
    val busy: Boolean = false,
    val progress: Float? = null,
    val status: String = "",
    val error: String? = null,
    val resultImage: Bitmap? = null,
    val resultW: Int = 0,
    val resultH: Int = 0,
    val savedUri: String? = null,
    /** Non-null while the user must confirm loading a model that may not fit in RAM. */
    val pendingLoadWarning: LoadWarning? = null
)

/** RAM-fit warning shown before a risky model load. */
data class LoadWarning(
    val estimatedBytes: Long,
    val availBytes: Long
)

class MainViewModel(app: Application) : AndroidViewModel(app) {

    var state by mutableStateOf(AppState())
        private set

    var runtime by mutableStateOf(RuntimeState())
        private set

    /** Scoped observables so root theme/wizard never recompose on generation ticks. */
    var themeConfig by mutableStateOf(ThemeStore.load(app))
        private set

    var setupCompleted by mutableStateOf(Prefs.getBoolean(app, Prefs.SETUP_COMPLETED, false))
        private set

    /** Shared engine lifecycle state; every screen reads this. */
    var engineStatus by mutableStateOf(GenEngine.status.value)
        private set

    /** Key of the weights currently resident in the engine, or null when unloaded. */
    var engineLoadedKey by mutableStateOf(GenEngine.loadedKey())
        private set

    /**
     * True when model, VAE, backend, flash attention or weight type changed
     * after the current load. Generation is blocked until the user reloads.
     */
    val engineStale: Boolean
        get() = engineStatus == EngineStatus.READY &&
            engineLoadedKey != null &&
            engineLoadedKey != currentLoadParams().key

    private fun setStatus(text: String) {
        runtime = runtime.copy(status = text)
    }

    private fun setError(text: String?) {
        runtime = runtime.copy(error = text)
    }

    fun dismissError() = setError(null)

    // Parameters of the run currently in flight (for accurate history metadata).
    private var lastRunParams: GenParams? = null
    private var lastRunWasUpscale = false

    init {
        // Restore feature toggles synchronously (SharedPreferences is cheap).
        state = state.copy(
            showPreview = Prefs.getBoolean(app, Prefs.SHOW_PREVIEW, true),
            autoHistory = Prefs.getBoolean(app, Prefs.AUTO_HISTORY, true),
            galleryAutoSave = Prefs.getBoolean(app, Prefs.GALLERY_AUTO_SAVE, false),
            galleryDir = Prefs.getString(app, Prefs.GALLERY_DIR, "Pictures/TensorFlow"),
            backgroundGeneration = Prefs.getBoolean(app, Prefs.BACKGROUND_GEN, true),
            systemMonitor = Prefs.getBoolean(app, Prefs.SYSTEM_MONITOR, true),
            autoModelProfiles = Prefs.getBoolean(app, Prefs.AUTO_MODEL_PROFILES, true),
            showInfoIcons = Prefs.getBoolean(app, Prefs.SHOW_INFO_ICONS, true),
            compactLayout = Prefs.getBoolean(app, Prefs.COMPACT_LAYOUT, false),
            developerMode = Prefs.getBoolean(app, Prefs.DEVELOPER_MODE, false),
            verboseLogging = Prefs.getBoolean(app, Prefs.VERBOSE_LOGGING, false),
            diagnosticOverlay = Prefs.getBoolean(app, Prefs.DIAGNOSTIC_OVERLAY, false),
            notifyCompletion = Prefs.getBoolean(app, Prefs.NOTIFY_COMPLETION, true),
            notifyProgress = Prefs.getBoolean(app, Prefs.NOTIFY_PROGRESS, true),
            notifyError = Prefs.getBoolean(app, Prefs.NOTIFY_ERROR, true),
            monitorIntervalMs = Prefs.getInt(app, Prefs.MONITOR_INTERVAL_MS, 2000),
            compactDashboard = Prefs.getBoolean(app, Prefs.COMPACT_DASHBOARD, false),
            highMemoryWarnings = Prefs.getBoolean(app, Prefs.HIGH_MEMORY_WARNINGS, true),
            recentPrompts = PromptStore.loadRecents(app)
        )
        refreshPresets()
        refreshHistory()

        viewModelScope.launch {
            val devices = withContext(Dispatchers.IO) { NativeSD.listDevices() }
            val info = withContext(Dispatchers.IO) { NativeSD.systemInfo() }
            val version = withContext(Dispatchers.IO) { NativeSD.version() }
            val preferred = when {
                state.backend.isAvailable(devices) -> state.backend
                Backend.VULKAN.isAvailable(devices) -> Backend.VULKAN
                Backend.OPENCL.isAvailable(devices) -> Backend.OPENCL
                else -> Backend.CPU
            }
            state = state.copy(
                devicesText = devices,
                systemInfo = info,
                engineVersion = version,
                backend = preferred
            )
        }

        // Mirror the shared engine lifecycle (Unloaded/Loading/Ready/Generating/Error).
        viewModelScope.launch {
            GenEngine.status.collect { st ->
                engineStatus = st
                engineLoadedKey = GenEngine.loadedKey()
                val busyNow = st == EngineStatus.LOADING || st == EngineStatus.GENERATING
                if (runtime.busy != busyNow) runtime = runtime.copy(busy = busyNow)
            }
        }

        // Mirror engine progress into runtime state while a run is active.
        viewModelScope.launch {
            GenEngine.progress.collect { p ->
                if (runtime.busy) {
                    runtime = runtime.copy(
                        progress = p.fraction,
                        status = if (p.stage == "loading" && p.total > 0) {
                            "Loading weights ${ImageUtils.formatBytes(p.completed)} / ${ImageUtils.formatBytes(p.total)}"
                        } else if (p.stage.isNotBlank() && p.total > 0) {
                            "${p.stage} ${p.completed}/${p.total}"
                        } else if (p.stage.isNotBlank()) {
                            p.stage
                        } else runtime.status
                    )
                }
            }
        }

        // React to engine completion: update UI, auto-save history.
        viewModelScope.launch {
            GenEngine.state.collect { s ->
                when (s) {
                    is EngineState.Running -> runtime = runtime.copy(
                        busy = true, error = null, savedUri = null, progress = null
                    )
                    is EngineState.Done -> {
                        handleDone(s)
                        GenEngine.acknowledge()
                    }
                    is EngineState.Failed -> {
                        LogStore.e("engine", "${s.op} failed: ${s.message}")
                        runtime = runtime.copy(
                            busy = false, progress = null, status = "",
                            error = s.message
                        )
                        GenEngine.acknowledge()
                    }
                    is EngineState.Idle -> Unit
                }
            }
        }
    }

    private val app: Application get() = getApplication()

    private suspend fun handleDone(s: EngineState.Done) {
        val res = s.result
        if (res == null) {
            when (s.op) {
                GenEngine.OP_LOAD -> {
                    LogStore.i("engine", "Model loaded successfully (weights resident)")
                    runtime = runtime.copy(
                        busy = false, progress = 1f, status = "Model loaded · ready to generate"
                    )
                }
                GenEngine.OP_UNLOAD -> {
                    LogStore.i("engine", "Model unloaded; native memory freed")
                    runtime = runtime.copy(
                        busy = false, progress = null, status = "Model unloaded · memory freed",
                        resultImage = null
                    )
                }
                else -> runtime = runtime.copy(busy = false, progress = null, status = "Done")
            }
            return
        }
        val recentPrompts = if (s.op == GenEngine.OP_GENERATE && state.prompt.isNotBlank()) {
            PromptStore.addRecent(app, state.prompt)
        } else state.recentPrompts
        LogStore.i("engine", "${s.op} finished: ${res.width}x${res.height}")
        val wasUpscale = lastRunWasUpscale
        val autoHistory = state.autoHistory
        val galleryAutoSave = state.galleryAutoSave
        val galleryDir = state.galleryDir
        val runParams = lastRunParams
        val (bmp, history, savedUri) = withContext(Dispatchers.Default) {
            val b = ImageUtils.rgbToBitmap(res.pixels, res.width, res.height)
            var hist: List<HistoryEntry> = emptyList()
            if (autoHistory) {
                val params = (runParams ?: currentParams(upscaled = wasUpscale))
                    .copy(timeMs = System.currentTimeMillis())
                HistoryStore.save(app, b, params)
                hist = HistoryStore.list(app)
            }
            val uri = if (galleryAutoSave) {
                ImageUtils.savePng(app, b, "tensordiff_${System.currentTimeMillis()}.png", galleryDir)
            } else null
            Triple(b, hist, uri)
        }
        val galleryError = if (galleryAutoSave && savedUri == null) {
            "Auto-save to Gallery failed (check storage permission / destination)"
        } else null
        state = state.copy(
            history = if (autoHistory) history else state.history,
            recentPrompts = recentPrompts
        )
        runtime = runtime.copy(
            busy = false,
            progress = 1f,
            status = if (wasUpscale) "Upscaled to ${res.width}x${res.height}" else "Done",
            resultImage = bmp,
            resultW = res.width,
            resultH = res.height,
            savedUri = savedUri ?: runtime.savedUri,
            error = galleryError
        )
    }

    fun update(block: (AppState) -> AppState) {
        state = block(state)
    }

    // -------------------------------------------------------------------------
    // Devices / backend
    // -------------------------------------------------------------------------

    fun refreshDevices() {
        viewModelScope.launch {
            val devices = NativeSD.listDevices()
            val sys = NativeSD.systemInfo()
            val ver = NativeSD.version()
            state = state.copy(devicesText = devices, systemInfo = sys, engineVersion = ver)
            LogStore.i("device", "Engine $ver")
            LogStore.d("device", "systemInfo=$sys")
            LogStore.d("device", "devices=$devices")
        }
    }

    fun selectBackend(backend: Backend) {
        if (runtime.busy || backend == state.backend) return
        state = state.copy(backend = backend)
        // The loaded context is NOT touched here; the UI shows "Reload to apply"
        // and the user reloads explicitly.
        setStatus("Backend: ${backend.label}" + if (engineStatus == EngineStatus.READY) " · Reload to apply" else "")
    }

    // -------------------------------------------------------------------------
    // Feature toggles
    // -------------------------------------------------------------------------

    fun setFeature(key: String, value: Boolean) {
        state = when (key) {
            Prefs.SHOW_PREVIEW -> state.copy(showPreview = value)
            Prefs.AUTO_HISTORY -> state.copy(autoHistory = value)
            Prefs.GALLERY_AUTO_SAVE -> state.copy(galleryAutoSave = value)
            Prefs.BACKGROUND_GEN -> state.copy(backgroundGeneration = value)
            Prefs.SYSTEM_MONITOR -> state.copy(systemMonitor = value)
            Prefs.AUTO_MODEL_PROFILES -> state.copy(autoModelProfiles = value)
            Prefs.SHOW_INFO_ICONS -> state.copy(showInfoIcons = value)
            Prefs.COMPACT_LAYOUT -> state.copy(compactLayout = value)
            Prefs.DEVELOPER_MODE -> state.copy(developerMode = value)
            Prefs.VERBOSE_LOGGING -> state.copy(verboseLogging = value)
            Prefs.DIAGNOSTIC_OVERLAY -> state.copy(diagnosticOverlay = value)
            Prefs.NOTIFY_COMPLETION -> state.copy(notifyCompletion = value)
            Prefs.NOTIFY_PROGRESS -> state.copy(notifyProgress = value)
            Prefs.NOTIFY_ERROR -> state.copy(notifyError = value)
            Prefs.COMPACT_DASHBOARD -> state.copy(compactDashboard = value)
            Prefs.HIGH_MEMORY_WARNINGS -> state.copy(highMemoryWarnings = value)
            else -> return
        }
        Prefs.setBoolean(app, key, value)
        if (key == Prefs.SETUP_COMPLETED) setupCompleted = value
    }

    fun setStringSetting(key: String, value: String) {
        if (key !in Prefs.ALL_KEYS) return
        Prefs.setString(app, key, value)
        state = when (key) {
            Prefs.GALLERY_DIR -> state.copy(galleryDir = value)
            else -> state
        }
    }

    fun setIntSetting(key: String, value: Int) {
        if (key !in Prefs.ALL_KEYS) return
        Prefs.setInt(app, key, value)
        state = when (key) {
            Prefs.MONITOR_INTERVAL_MS -> state.copy(monitorIntervalMs = value.coerceIn(500, 10000))
            else -> state
        }
    }

    fun setTheme(config: ThemeConfig) {
        ThemeStore.save(app, config)
        themeConfig = config
    }

    fun reloadSettings() {
        themeConfig = ThemeStore.load(app)
        setupCompleted = Prefs.getBoolean(app, Prefs.SETUP_COMPLETED, false)
        state = state.copy(
            showPreview = Prefs.getBoolean(app, Prefs.SHOW_PREVIEW, true),
            autoHistory = Prefs.getBoolean(app, Prefs.AUTO_HISTORY, true),
            galleryAutoSave = Prefs.getBoolean(app, Prefs.GALLERY_AUTO_SAVE, false),
            galleryDir = Prefs.getString(app, Prefs.GALLERY_DIR, "Pictures/TensorFlow"),
            backgroundGeneration = Prefs.getBoolean(app, Prefs.BACKGROUND_GEN, true),
            systemMonitor = Prefs.getBoolean(app, Prefs.SYSTEM_MONITOR, true),
            autoModelProfiles = Prefs.getBoolean(app, Prefs.AUTO_MODEL_PROFILES, true),
            showInfoIcons = Prefs.getBoolean(app, Prefs.SHOW_INFO_ICONS, true),
            compactLayout = Prefs.getBoolean(app, Prefs.COMPACT_LAYOUT, false),
            developerMode = Prefs.getBoolean(app, Prefs.DEVELOPER_MODE, false),
            verboseLogging = Prefs.getBoolean(app, Prefs.VERBOSE_LOGGING, false),
            diagnosticOverlay = Prefs.getBoolean(app, Prefs.DIAGNOSTIC_OVERLAY, false),
            notifyCompletion = Prefs.getBoolean(app, Prefs.NOTIFY_COMPLETION, true),
            notifyProgress = Prefs.getBoolean(app, Prefs.NOTIFY_PROGRESS, true),
            notifyError = Prefs.getBoolean(app, Prefs.NOTIFY_ERROR, true),
            monitorIntervalMs = Prefs.getInt(app, Prefs.MONITOR_INTERVAL_MS, 2000),
            compactDashboard = Prefs.getBoolean(app, Prefs.COMPACT_DASHBOARD, false),
            highMemoryWarnings = Prefs.getBoolean(app, Prefs.HIGH_MEMORY_WARNINGS, true)
        )
    }

    // -------------------------------------------------------------------------
    // Model / profiles
    // -------------------------------------------------------------------------

    /** Selects a model file and, if enabled, applies its saved profile. */
    fun selectModel(path: String) {
        var next = state.copy(modelPath = path)
        if (state.autoModelProfiles) {
            ModelProfileStore.load(app, path)?.let { p ->
                next = next.copy(
                    vaePath = p.vaePath,
                    prompt = p.prompt,
                    negative = p.negative,
                    width = p.width,
                    height = p.height,
                    steps = p.steps,
                    cfg = p.cfg,
                    sampler = p.sampler,
                    scheduler = p.scheduler,
                    strength = p.strength,
                    flashAttn = p.flashAttn,
                    loras = p.loras
                )
                setStatus("Applied saved profile for ${path.substringAfterLast('/')}")
            }
        }
        state = next
        state = state.copy(hasModelProfile = ModelProfileStore.load(app, path) != null)
        // No silent context invalidation: if a different model is loaded, the
        // engine reports stale and the user must tap Load again.
    }

    fun saveModelProfile() {
        val path = state.modelPath
        if (path.isBlank()) {
            setError("Select a model before saving its profile")
            return
        }
        ModelProfileStore.save(app, path, currentParams())
        state = state.copy(hasModelProfile = true)
        setStatus("Profile saved for ${path.substringAfterLast('/')}")
    }

    fun removeModelProfile() {
        val path = state.modelPath
        if (path.isBlank()) return
        ModelProfileStore.remove(app, path)
        state = state.copy(hasModelProfile = false)
        setStatus("Profile removed")
    }

    // -------------------------------------------------------------------------
    // Image-to-image / inpainting
    // -------------------------------------------------------------------------

    fun setInitImage(uri: Uri) {
        viewModelScope.launch {
            try {
                val pair = withContext(Dispatchers.IO) {
                    val bmp = ImageUtils.loadScaled(getApplication(), uri)
                    if (bmp == null) null else bmp to ImageUtils.bitmapToRgb(bmp)
                }
                if (pair == null) {
                    setError("Could not decode the selected image")
                    return@launch
                }
                val (bmp, rgb) = pair
                state = state.copy(
                    initImage = bmp,
                    initRgb = rgb,
                    initW = bmp.width,
                    initH = bmp.height,
                    maskStrokes = emptyList()
                )
                setError(null)
            } catch (t: Throwable) {
                setError("Could not load image: ${t.message}")
            }
        }
    }

    fun clearInitImage() {
        state = state.copy(
            initImage = null, initRgb = null, initW = 0, initH = 0,
            maskStrokes = emptyList()
        )
    }

    /** Sizes the output to the initial image dimensions (rounded to 64). */
    fun useInitImageSize() {
        val w = state.initW
        val h = state.initH
        if (w <= 0 || h <= 0) return
        state = state.copy(
            width = MainViewModel.round64(w).coerceAtMost(1024),
            height = MainViewModel.round64(h).coerceAtMost(1024)
        )
    }

    fun addMaskStroke(stroke: MaskStroke) {
        state = state.copy(maskStrokes = state.maskStrokes + stroke)
    }

    fun undoMaskStroke() {
        if (state.maskStrokes.isEmpty()) return
        state = state.copy(maskStrokes = state.maskStrokes.dropLast(1))
    }

    fun clearMaskStrokes() {
        state = state.copy(maskStrokes = emptyList())
    }

    fun setMaskBrushSize(size: Float) {
        state = state.copy(maskBrushSize = size.coerceIn(0.005f, 0.15f))
    }

    fun setMaskInverted(inverted: Boolean) {
        state = state.copy(maskInverted = inverted)
    }

    /** Rasterizes the painted strokes into a packed RGB U8 mask (255 = repaint). */
    private fun rasterizeMask(): ByteArray? {
        val s = state
        val w = s.initW
        val h = s.initH
        if (w <= 0 || h <= 0 || s.maskStrokes.isEmpty()) return null
        return try {
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            val paint = Paint().apply {
                color = Color.WHITE
                style = Paint.Style.FILL
                isAntiAlias = true
            }
            for (stroke in s.maskStrokes) {
                val r = stroke.radius * w
                for (pt in stroke.points) {
                    canvas.drawCircle(pt.x * w, pt.y * h, r, paint)
                }
            }
            val px = IntArray(w * h)
            bmp.getPixels(px, 0, w, 0, 0, w, h)
            val out = ByteArray(3 * px.size)
            var o = 0
            for (c in px) {
                val white = (c ushr 24) > 127
                val v = if (white xor s.maskInverted) 255.toByte() else 0.toByte()
                out[o++] = v
                out[o++] = v
                out[o++] = v
            }
            out
        } catch (_: Throwable) {
            null
        }
    }

    // -------------------------------------------------------------------------
    // Generation / upscaling
    // -------------------------------------------------------------------------

    private fun currentParams(upscaled: Boolean = false): GenParams =
        GenParams(
            modelPath = state.modelPath,
            vaePath = state.vaePath,
            backend = state.backend.resolve(state.devicesText),
            diffusionModelPath = state.diffusionModelPath,
            clipLPath = state.clipLPath,
            clipGPath = state.clipGPath,
            t5xxlPath = state.t5xxlPath,
            prompt = state.prompt,
            negative = state.negative,
            width = state.width,
            height = state.height,
            steps = state.steps,
            cfg = state.cfg,
            seed = state.seed,
            sampler = state.sampler,
            scheduler = state.scheduler,
            strength = state.strength,
            flashAttn = state.flashAttn,
            loras = state.loras.filter { it.enabled },
            initImageUsed = state.genMode == GenMode.IMG2IMG || state.genMode == GenMode.INPAINT,
            maskUsed = state.genMode == GenMode.INPAINT,
            upscalerModel = if (upscaled) state.upscalerModel else "",
            timeMs = System.currentTimeMillis()
        )

    /** Switches between the generation modes actually implemented by the C API. */
    fun setGenMode(mode: GenMode) {
        if (runtime.busy || mode == state.genMode) return
        state = state.copy(genMode = mode)
        setStatus("${mode.label} mode")
        setError(null)
    }

    fun cancel() {
        GenEngine.cancel()
        setStatus("Cancelling…")
    }

    /**
     * LoadParams for the currently selected configuration. Used both for an
     * explicit load and to detect "Reload to apply" staleness.
     */
    private fun currentLoadParams(): com.tensorflow.engine.LoadParams {
        val s = state
        return com.tensorflow.engine.LoadParams(
            modelPath = s.modelPath,
            vaePath = s.vaePath,
            backend = s.backend.resolve(s.devicesText),
            diffusionModelPath = s.diffusionModelPath,
            clipLPath = s.clipLPath,
            clipGPath = s.clipGPath,
            t5xxlPath = s.t5xxlPath,
            flashAttn = s.flashAttn
        )
    }

    /** Sum of the on-disk sizes of all selected model component files. */
    private fun estimateWeightBytes(s: AppState): Long =
        listOf(s.modelPath, s.diffusionModelPath, s.clipLPath, s.clipGPath, s.t5xxlPath, s.vaePath)
            .filter { it.isNotBlank() }
            .sumOf { p -> try { File(p).length() } catch (_: Throwable) { 0L } }

    private fun availRamBytes(): Long = try {
        val am = app.getSystemService(android.content.Context.ACTIVITY_SERVICE)
            as android.app.ActivityManager
        val mi = android.app.ActivityManager.MemoryInfo()
        am.getMemoryInfo(mi)
        mi.availMem
    } catch (_: Throwable) {
        0L
    }

    /**
     * Entry point for the Load button. Checks the model is likely to fit in
     * free RAM first; if not, asks for confirmation before touching the engine.
     */
    fun requestLoad() {
        val s = state
        if (runtime.busy || GenEngine.isRunning) return
        val hasMain = s.modelPath.isNotBlank() && File(s.modelPath).exists()
        val hasDiff = s.diffusionModelPath.isNotBlank() && File(s.diffusionModelPath).exists()
        if (!hasMain && !hasDiff) {
            setError("Select a model file first, or set a diffusion model path")
            return
        }
        val estimated = estimateWeightBytes(s)
        val avail = availRamBytes()
        if (estimated > 0 && avail > 0 && estimated > avail * 9 / 10) {
            runtime = runtime.copy(pendingLoadWarning = LoadWarning(estimated, avail))
            return
        }
        loadModelConfirmed()
    }

    fun confirmLoad() {
        runtime = runtime.copy(pendingLoadWarning = null)
        loadModelConfirmed()
    }

    fun dismissLoadWarning() {
        runtime = runtime.copy(pendingLoadWarning = null)
    }

    /**
     * Explicitly loads the selected model into the native engine: creates the
     * context and reads all weights (no image generated).
     */
    private fun loadModelConfirmed() {
        val s = state
        if (runtime.busy || GenEngine.isRunning) return
        runtime = runtime.copy(
            busy = true, error = null, progress = null,
            savedUri = null, status = "Loading model…"
        )
        val p = currentLoadParams()
        LogStore.i(
            "engine",
            "Load start model='${p.modelPath}' diffusion='${p.diffusionModelPath}' " +
                "clip_l='${p.clipLPath}' clip_g='${p.clipGPath}' t5xxl='${p.t5xxlPath}' " +
                "vae='${p.vaePath}' wtype='${p.wtype}' backend='${p.backend}' flash=${p.flashAttn} " +
                "files≈${ImageUtils.formatBytes(estimateWeightBytes(s))}"
        )
        GenEngine.loadModel(app, p, s.backgroundGeneration)
    }

    /** Frees the loaded weights. Refused while a load or generation is running. */
    fun unloadModel() {
        if (runtime.busy) {
            setError("Cannot unload while the engine is busy — cancel the run first")
            return
        }
        if (!GenEngine.unload()) {
            setError("Nothing to unload")
            return
        }
        runtime = runtime.copy(busy = false, progress = null, status = "Unloading model…")
    }

    fun generate() {
        val s = state
        if (runtime.busy || GenEngine.isRunning) return
        // Generation never loads weights; it requires a READY, matching context.
        when {
            engineStatus == EngineStatus.UNLOADED -> {
                setError("No model loaded — tap Load model first")
                return
            }
            engineStatus == EngineStatus.LOADING -> return
            engineStatus == EngineStatus.ERROR -> {
                setError("The last load failed — tap Load model to retry")
                return
            }
            engineStale -> {
                setError("Model, VAE or backend changed since loading — tap Load model to apply")
                return
            }
        }
        if (s.genMode != GenMode.TXT2IMG && s.initRgb == null) {
            setError("Pick an initial image for ${s.genMode.label} mode, or switch to Text to image")
            return
        }
        if (s.genMode == GenMode.INPAINT && s.maskStrokes.isEmpty()) {
            setError("Paint a mask over the region to repaint, or switch to Image to image")
            return
        }

        val seed = if (s.seed < 0L) Random.nextLong(1, Long.MAX_VALUE) else s.seed
        state = state.copy(seed = seed)
        runtime = runtime.copy(
            busy = true, error = null, progress = null, savedUri = null,
            status = "Preparing"
        )

        val snapshot = state
        val w = round64(snapshot.width)
        val h = round64(snapshot.height)
        val loras = snapshot.loras.filter { it.enabled }
        val initRgb = if (snapshot.genMode == GenMode.TXT2IMG) null else snapshot.initRgb
        val maskRgb = if (snapshot.genMode == GenMode.INPAINT) rasterizeMask() else null
        val params = currentParams().copy(width = w, height = h, seed = seed)
        lastRunParams = params
        lastRunWasUpscale = false
        LogStore.i("engine", "Generate start mode=${params.initImageUsed}/${params.maskUsed} model='${params.modelPath}' diffusion='${params.diffusionModelPath}' vae='${params.vaePath}' backend='${params.backend}' ${params.width}x${params.height} steps=${params.steps} cfg=${params.cfg} sampler=${params.sampler} sched=${params.scheduler} seed=${params.seed} flash=${params.flashAttn} loras=${params.loras.size} (weights pre-loaded)")

        val request = com.tensorflow.engine.GenerateRequest(
            params = params,
            seed = seed,
            initRgb = initRgb,
            initW = snapshot.initW,
            initH = snapshot.initH,
            maskRgb = maskRgb,
            loraPaths = loras.map { it.path }.toTypedArray(),
            loraMults = loras.map { it.weight }.toFloatArray()
        )
        GenEngine.generate(app, request, snapshot.backgroundGeneration)
    }

    fun upscale() {
        val s = state
        if (runtime.busy || GenEngine.isRunning) return
        val bmp = runtime.resultImage
        if (bmp == null) {
            setError("Generate an image before upscaling")
            return
        }
        if (s.upscalerModel.isBlank() || !File(s.upscalerModel).exists()) {
            setError("Select a Real-ESRGAN model (.gguf/.safetensors/.pth)")
            return
        }

        runtime = runtime.copy(
            busy = true, error = null, progress = null, savedUri = null,
            status = "Upscaling"
        )
        val snapshot = state
        lastRunWasUpscale = true
        lastRunParams = currentParams(upscaled = true)
        LogStore.i("engine", "Upscale start model='${snapshot.upscalerModel}' backend='${snapshot.backend.resolve(snapshot.devicesText)}' tile=${snapshot.upscaleTile} src=${bmp.width}x${bmp.height}")
        val rgb = ImageUtils.bitmapToRgb(bmp)
        val device = snapshot.backend.resolve(snapshot.devicesText)
        GenEngine.upscale(
            app,
            snapshot.upscalerModel,
            device,
            snapshot.upscaleTile,
            rgb,
            bmp.width,
            bmp.height,
            snapshot.backgroundGeneration
        )
    }

    // -------------------------------------------------------------------------
    // History
    // -------------------------------------------------------------------------

    fun refreshHistory() {
        viewModelScope.launch {
            val entries = withContext(Dispatchers.IO) { HistoryStore.list(app) }
            state = state.copy(history = entries)
        }
    }

    fun deleteHistoryEntry(entry: HistoryEntry) {
        HistoryStore.delete(app, entry)
        refreshHistory()
    }

    fun clearHistory() {
        HistoryStore.clear(app)
        refreshHistory()
    }

    /** Loads the metadata of a past generation back into the settings. */
    fun reuseHistoryParams(entry: HistoryEntry) {
        val p = entry.params
        val mode = when {
            p.maskUsed -> GenMode.INPAINT
            p.initImageUsed -> GenMode.IMG2IMG
            else -> GenMode.TXT2IMG
        }
        state = state.copy(
            genMode = mode,
            prompt = p.prompt,
            negative = p.negative,
            width = p.width,
            height = p.height,
            steps = p.steps,
            cfg = p.cfg,
            seed = p.seed,
            sampler = p.sampler,
            scheduler = p.scheduler,
            strength = p.strength,
            loras = p.loras,
            vaePath = if (p.vaePath.isNotBlank()) p.vaePath else state.vaePath
        )
        setStatus("Loaded settings from history")
    }

    /** Saves a copy of a past generation to the configured gallery folder. */
    fun saveHistoryImage(entry: HistoryEntry): Boolean {
        val bmp = HistoryStore.loadBitmap(app, entry) ?: return false
        val uri = ImageUtils.savePng(app, bmp, "tensordiff_history_${entry.id}.png", state.galleryDir)
        setStatus(if (uri != null) "Saved to ${state.galleryDir}" else "Could not save image (storage permission?)")
        return uri != null
    }

    // -------------------------------------------------------------------------
    // Presets
    // -------------------------------------------------------------------------

    fun refreshPresets() {
        state = state.copy(presets = PresetStore.list(app))
    }

    fun applyPreset(preset: Preset) {
        if (preset.builtin) {
            // Restore defaults without touching the model selection.
            val d = PresetStore.defaultParams()
            state = state.copy(
                prompt = d.prompt,
                negative = d.negative,
                width = d.width,
                height = d.height,
                steps = d.steps,
                cfg = d.cfg,
                seed = d.seed,
                sampler = d.sampler,
                scheduler = d.scheduler,
                strength = d.strength,
                loras = emptyList()
            )
            setStatus("Defaults restored")
            return
        }
        val p = preset.params
        state = state.copy(
            prompt = p.prompt,
            negative = p.negative,
            width = p.width,
            height = p.height,
            steps = p.steps,
            cfg = p.cfg,
            seed = p.seed,
            sampler = p.sampler,
            scheduler = p.scheduler,
            strength = p.strength,
            loras = p.loras
        )
        setStatus("Preset '${preset.name}' applied")
    }

    fun savePresetAs(name: String) {
        if (PresetStore.save(app, name, currentParams())) {
            refreshPresets()
            setStatus("Preset '$name' saved")
        } else {
            setError("Preset name '$name' is reserved or empty")
        }
    }

    fun deletePreset(preset: Preset) {
        if (preset.builtin) return
        PresetStore.delete(app, preset.name)
        refreshPresets()
    }

    // -------------------------------------------------------------------------
    // Saving
    // -------------------------------------------------------------------------

    fun saveResult() {
        val bmp = runtime.resultImage ?: return
        val name = "tensordiff_${System.currentTimeMillis()}.png"
        val uri = ImageUtils.savePng(app, bmp, name, state.galleryDir)
        runtime = runtime.copy(
            savedUri = uri,
            error = if (uri == null) "Could not save image (storage permission?)" else null,
            status = if (uri != null) "Saved to ${state.galleryDir}" else runtime.status
        )
    }

    fun setSeedFromRandom() {
        state = state.copy(seed = Random.nextLong(1, Long.MAX_VALUE))
    }

    fun exportSettings(): String = SettingsStore.exportJson(app)

    fun importSettings(json: String): SettingsStore.ImportResult {
        val result = SettingsStore.importJson(app, json)
        if (result.ok) reloadSettings()
        return result
    }

    fun resetSettingsCategory(category: String) {
        Prefs.clearCategory(app, category)
        reloadSettings()
    }

    fun resetAllSettings() {
        Prefs.clearAll(app)
        reloadSettings()
    }

    override fun onCleared() {
        GenEngine.closeContext()
        super.onCleared()
    }

    fun logSettingsSummary(): String {
        val s = state
        val ver = try { app.packageManager.getPackageInfo(app.packageName,0).versionName ?: "?" } catch (_:Throwable) { "?" }
        return buildString {
            appendLine("app_version=$ver")
            appendLine("engine_status=${engineStatus.name} loaded=${engineLoadedKey != null} stale=$engineStale")
            appendLine("engine_version=${s.engineVersion}")
            appendLine("backend=${s.backend.label} (resolved=${s.backend.resolve(s.devicesText)})")
            appendLine("model=${s.modelPath}")
            appendLine("vae=${s.vaePath}")
            appendLine("diffusion_model=${s.diffusionModelPath}")
            appendLine("clip_l=${s.clipLPath}")
            appendLine("clip_g=${s.clipGPath}")
            appendLine("t5xxl=${s.t5xxlPath}")
            appendLine("upscaler=${s.upscalerModel}")
            appendLine("size=${s.width}x${s.height} steps=${s.steps} cfg=${s.cfg} seed=${s.seed}")
            appendLine("sampler=${s.sampler} scheduler=${s.scheduler} strength=${s.strength} flash_attn=${s.flashAttn}")
            appendLine("init_image=${s.initImage != null} mask_strokes=${s.maskStrokes.size} mask_inverted=${s.maskInverted}")
            appendLine("loras=${s.loras.joinToString { it.path.substringAfterLast('/') + ':' + it.weight + ':' + (if(it.enabled) "on" else "off") }}")
            appendLine("background_generation=${s.backgroundGeneration} auto_history=${s.autoHistory} gallery_auto_save=${s.galleryAutoSave} gallery_dir=${s.galleryDir} preview=${s.showPreview}")
            appendLine("mode=${s.genMode.id}")
            appendLine("theme=${themeConfig.theme.id} font_scale=${themeConfig.fontScale} high_contrast=${themeConfig.highContrast} reduced_motion=${themeConfig.reducedMotion}")
            appendLine("monitor=${s.systemMonitor} interval_ms=${s.monitorIntervalMs} compact_dashboard=${s.compactDashboard} compact_layout=${s.compactLayout}")
            appendLine("developer_mode=${s.developerMode} verbose_logging=${s.verboseLogging} diagnostic_overlay=${s.diagnosticOverlay}")
            appendLine("notify=completion:${s.notifyCompletion},progress:${s.notifyProgress},error:${s.notifyError}")
            append("devices=${s.devicesText.replace("\n"," | ")}")
        }
    }
    companion object {
        fun round64(v: Int): Int = ((v.coerceIn(64, 2048) + 32) / 64) * 64
    }
}
