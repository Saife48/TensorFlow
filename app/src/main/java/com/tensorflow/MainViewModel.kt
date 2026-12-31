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
import com.tensorflow.engine.GenEngine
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
    val initChw: ByteArray? = null,
    val initW: Int = 0,
    val initH: Int = 0,

    // Inpainting
    val maskStrokes: List<MaskStroke> = emptyList(),
    val maskBrushSize: Float = 0.04f,
    val maskInverted: Boolean = false,

    // Upscaling
    val upscalerModel: String = "",
    val upscaleTile: Int = 128,

    // Runtime
    val busy: Boolean = false,
    val progress: Float? = null,
    val status: String = "",
    val error: String? = null,
    val resultImage: Bitmap? = null,
    val resultW: Int = 0,
    val resultH: Int = 0,
    val savedUri: String? = null,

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
    val setupCompleted: Boolean = false,
    val themeConfig: ThemeConfig = ThemeConfig(),

    // Stores
    val history: List<HistoryEntry> = emptyList(),
    val presets: List<Preset> = emptyList(),
    val recentPrompts: List<String> = emptyList()
)

class MainViewModel(app: Application) : AndroidViewModel(app) {

    var state by mutableStateOf(AppState())
        private set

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
            setupCompleted = Prefs.getBoolean(app, Prefs.SETUP_COMPLETED, false),
            themeConfig = ThemeStore.load(app),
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

        // Mirror engine progress into UI state while a run is active.
        viewModelScope.launch {
            GenEngine.progress.collect { p ->
                if (state.busy) {
                    state = state.copy(
                        progress = p.fraction,
                        status = if (p.stage.isNotBlank() && p.total > 0) {
                            "${p.stage} ${p.completed}/${p.total}"
                        } else if (p.stage.isNotBlank()) {
                            p.stage
                        } else state.status
                    )
                }
            }
        }

        // React to engine completion: update UI, auto-save history.
        viewModelScope.launch {
            GenEngine.state.collect { s ->
                when (s) {
                    is EngineState.Running -> state = state.copy(
                        busy = true, error = null, savedUri = null, progress = null
                    )
                    is EngineState.Done -> {
                        handleDone(s)
                        GenEngine.acknowledge()
                    }
                    is EngineState.Failed -> {
                        LogStore.e("engine", "${s.op} failed: ${s.message}")
                        state = state.copy(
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
            if (s.op == GenEngine.OP_LOAD) {
                LogStore.i("engine", "Model loaded successfully")
                state = state.copy(busy = false, progress = 1f, status = "Model loaded · ready to generate")
            } else {
                state = state.copy(busy = false, progress = null, status = "Done")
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
            val b = ImageUtils.chwToBitmap(res.pixels, res.width, res.height)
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
            busy = false,
            progress = 1f,
            status = if (wasUpscale) "Upscaled to ${res.width}x${res.height}" else "Done",
            resultImage = bmp,
            resultW = res.width,
            resultH = res.height,
            history = if (autoHistory) history else state.history,
            recentPrompts = recentPrompts,
            savedUri = savedUri ?: state.savedUri,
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
        if (state.busy || backend == state.backend) return
        state = state.copy(backend = backend, status = "Backend: ${backend.label}")
        GenEngine.invalidateContext()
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
            Prefs.SETUP_COMPLETED -> state.copy(setupCompleted = value)
            else -> return
        }
        Prefs.setBoolean(app, key, value)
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
        state = state.copy(themeConfig = config)
    }

    fun reloadSettings() {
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
            setupCompleted = Prefs.getBoolean(app, Prefs.SETUP_COMPLETED, false),
            themeConfig = ThemeStore.load(app)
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
                    loras = p.loras,
                    status = "Applied saved profile for ${path.substringAfterLast('/')}"
                )
            }
        }
        state = next
        state = state.copy(hasModelProfile = ModelProfileStore.load(app, path) != null)
        GenEngine.invalidateContext()
    }

    fun saveModelProfile() {
        val path = state.modelPath
        if (path.isBlank()) {
            state = state.copy(error = "Select a model before saving its profile")
            return
        }
        ModelProfileStore.save(app, path, currentParams())
        state = state.copy(
            hasModelProfile = true,
            status = "Profile saved for ${path.substringAfterLast('/')}"
        )
    }

    fun removeModelProfile() {
        val path = state.modelPath
        if (path.isBlank()) return
        ModelProfileStore.remove(app, path)
        state = state.copy(hasModelProfile = false, status = "Profile removed")
    }

    // -------------------------------------------------------------------------
    // Image-to-image / inpainting
    // -------------------------------------------------------------------------

    fun setInitImage(uri: Uri) {
        viewModelScope.launch {
            try {
                val pair = withContext(Dispatchers.IO) {
                    val bmp = ImageUtils.loadScaled(getApplication(), uri)
                    if (bmp == null) null else bmp to ImageUtils.bitmapToChw(bmp)
                }
                if (pair == null) {
                    state = state.copy(error = "Could not decode the selected image")
                    return@launch
                }
                val (bmp, chw) = pair
                state = state.copy(
                    initImage = bmp,
                    initChw = chw,
                    initW = bmp.width,
                    initH = bmp.height,
                    maskStrokes = emptyList(),
                    error = null
                )
            } catch (t: Throwable) {
                state = state.copy(error = "Could not load image: ${t.message}")
            }
        }
    }

    fun clearInitImage() {
        state = state.copy(
            initImage = null, initChw = null, initW = 0, initH = 0,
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

    /** Rasterizes the painted strokes into a planar U8 mask (255 = repaint). */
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
            val plane = w * h
            val out = ByteArray(3 * plane)
            for (i in 0 until plane) {
                val white = (px[i] ushr 24) > 127
                val v = if (white xor s.maskInverted) 255 else 0
                out[i] = v.toByte()
                out[plane + i] = v.toByte()
                out[2 * plane + i] = v.toByte()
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
            initImageUsed = state.initImage != null,
            maskUsed = state.maskStrokes.isNotEmpty(),
            upscalerModel = if (upscaled) state.upscalerModel else "",
            timeMs = System.currentTimeMillis()
        )

    fun cancel() {
        GenEngine.cancel()
        state = state.copy(status = "Cancelling…")
    }

    /** Explicitly loads the selected model into the native engine (no image generated). */
    fun loadModel() {
        val s = state
        if (s.busy || GenEngine.isRunning) return
        val hasMain = s.modelPath.isNotBlank() && File(s.modelPath).exists()
        val hasDiff = s.diffusionModelPath.isNotBlank() && File(s.diffusionModelPath).exists()
        if (!hasMain && !hasDiff) {
            state = s.copy(error = "Select a model file first, or set a diffusion model path")
            return
        }
        state = state.copy(busy = true, error = null, progress = null, status = "Loading model…")
        val device = s.backend.resolve(s.devicesText)
        LogStore.i(
            "engine",
            "Load start model='${s.modelPath}' diffusion='${s.diffusionModelPath}' " +
                "clip_l='${s.clipLPath}' clip_g='${s.clipGPath}' t5xxl='${s.t5xxlPath}' " +
                "vae='${s.vaePath}' backend='$device' flash=${s.flashAttn}"
        )
        GenEngine.loadModel(
            app,
            com.tensorflow.engine.LoadParams(
                modelPath = s.modelPath,
                vaePath = s.vaePath,
                backend = device,
                diffusionModelPath = s.diffusionModelPath,
                clipLPath = s.clipLPath,
                clipGPath = s.clipGPath,
                t5xxlPath = s.t5xxlPath,
                flashAttn = s.flashAttn
            ),
            s.backgroundGeneration
        )
    }

    fun generate() {
        val s = state
        if (s.busy || GenEngine.isRunning) return
        val hasMain = s.modelPath.isNotBlank() && File(s.modelPath).exists()
        val hasDiff = s.diffusionModelPath.isNotBlank() && File(s.diffusionModelPath).exists()
        if (!hasMain && !hasDiff) {
            state = s.copy(error = "Select a model file, or set a diffusion model path for split-component models")
            return
        }

        val seed = if (s.seed < 0L) Random.nextLong(1, Long.MAX_VALUE) else s.seed
        state = state.copy(
            busy = true, error = null, progress = null, savedUri = null,
            seed = seed,
            status = "Loading model / preparing"
        )

        val snapshot = state
        val w = round64(snapshot.width)
        val h = round64(snapshot.height)
        val loras = snapshot.loras.filter { it.enabled }
        val maskChw = if (snapshot.initImage != null) rasterizeMask() else null
        val params = currentParams().copy(width = w, height = h, seed = seed)
        lastRunParams = params
        lastRunWasUpscale = false
        LogStore.i("engine", "Generate start model='${params.modelPath}' diffusion='${params.diffusionModelPath}' vae='${params.vaePath}' backend='${params.backend}' ${params.width}x${params.height} steps=${params.steps} cfg=${params.cfg} sampler=${params.sampler} sched=${params.scheduler} seed=${params.seed} flash=${params.flashAttn} img2img=${params.initImageUsed} mask=${params.maskUsed} loras=${params.loras.size}")

        val request = com.tensorflow.engine.GenerateRequest(
            params = params,
            seed = seed,
            initChw = snapshot.initChw,
            initW = snapshot.initW,
            initH = snapshot.initH,
            maskChw = maskChw,
            loraPaths = loras.map { it.path }.toTypedArray(),
            loraMults = loras.map { it.weight }.toFloatArray()
        )
        GenEngine.generate(app, request, snapshot.backgroundGeneration)
    }

    fun upscale() {
        val s = state
        if (s.busy || GenEngine.isRunning) return
        val bmp = s.resultImage
        if (bmp == null) {
            state = s.copy(error = "Generate an image before upscaling")
            return
        }
        if (s.upscalerModel.isBlank() || !File(s.upscalerModel).exists()) {
            state = s.copy(error = "Select a Real-ESRGAN model (.gguf/.safetensors/.pth)")
            return
        }

        state = state.copy(
            busy = true, error = null, progress = null, savedUri = null,
            status = "Upscaling"
        )
        val snapshot = state
        lastRunWasUpscale = true
        lastRunParams = currentParams(upscaled = true)
        LogStore.i("engine", "Upscale start model='${snapshot.upscalerModel}' backend='${snapshot.backend.resolve(snapshot.devicesText)}' tile=${snapshot.upscaleTile} src=${bmp.width}x${bmp.height}")
        val chw = ImageUtils.bitmapToChw(bmp)
        val device = snapshot.backend.resolve(snapshot.devicesText)
        GenEngine.upscale(
            app,
            snapshot.upscalerModel,
            device,
            snapshot.upscaleTile,
            chw,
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
            loras = p.loras,
            vaePath = if (p.vaePath.isNotBlank()) p.vaePath else state.vaePath,
            status = "Loaded settings from history"
        )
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
                loras = emptyList(),
                status = "Defaults restored"
            )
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
            loras = p.loras,
            status = "Preset '${preset.name}' applied"
        )
    }

    fun savePresetAs(name: String) {
        if (PresetStore.save(app, name, currentParams())) {
            refreshPresets()
            state = state.copy(status = "Preset '$name' saved")
        } else {
            state = state.copy(error = "Preset name '$name' is reserved or empty")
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
        val bmp = state.resultImage ?: return
        val name = "tensordiff_${System.currentTimeMillis()}.png"
        val uri = ImageUtils.savePng(app, bmp, name, state.galleryDir)
        state = state.copy(
            savedUri = uri,
            error = if (uri == null) "Could not save image (storage permission?)" else null,
            status = if (uri != null) "Saved to ${state.galleryDir}" else state.status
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
            appendLine("theme=${s.themeConfig.theme.id} font_scale=${s.themeConfig.fontScale} high_contrast=${s.themeConfig.highContrast} reduced_motion=${s.themeConfig.reducedMotion}")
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
