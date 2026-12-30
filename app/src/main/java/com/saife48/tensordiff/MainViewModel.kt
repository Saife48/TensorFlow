package com.saife48.tensordiff

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.saife48.tensordiff.engine.Backend
import com.saife48.tensordiff.engine.ImageUtils
import com.saife48.tensordiff.engine.NativeSD
import com.saife48.tensordiff.engine.ProgressListener
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.random.Random

data class LoraSelection(val path: String, val weight: Float = 0.8f, val enabled: Boolean = true)

data class AppState(
    val backend: Backend = Backend.VULKAN,
    val devicesText: String = "",
    val systemInfo: String = "",
    val engineVersion: String = "",

    val modelPath: String = "",
    val vaePath: String = "",
    val loras: List<LoraSelection> = emptyList(),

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

    val initImage: Bitmap? = null,
    val initChw: ByteArray? = null,
    val initW: Int = 0,
    val initH: Int = 0,

    val upscalerModel: String = "",
    val upscaleTile: Int = 128,

    val busy: Boolean = false,
    val progress: Float? = null,
    val status: String = "",
    val error: String? = null,

    val resultImage: Bitmap? = null,
    val resultW: Int = 0,
    val resultH: Int = 0,
    val savedUri: String? = null
)

class MainViewModel(app: Application) : AndroidViewModel(app) {

    var state by mutableStateOf(AppState())
        private set

    private val mainHandler = Handler(Looper.getMainLooper())
    private var ctxHandle: Long = 0L
    private var ctxKey: String = ""

    private val progressListener = object : ProgressListener {
        override fun onProgress(stage: String, completed: Long, total: Long) {
            val p = if (total > 0L) completed.toFloat() / total.toFloat() else -1f
            mainHandler.post {
                state = state.copy(
                    progress = if (p >= 0f) p else state.progress,
                    status = if (stage.isNotBlank()) "$stage $completed/$total" else state.status
                )
            }
        }
    }

    init {
        viewModelScope.launch(Dispatchers.IO) {
            val devices = NativeSD.listDevices()
            val info = NativeSD.systemInfo()
            val version = NativeSD.version()
            withContext(Dispatchers.Main) {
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
        }
    }

    fun update(block: (AppState) -> AppState) {
        state = block(state)
    }

    fun refreshDevices() {
        viewModelScope.launch(Dispatchers.IO) {
            val devices = NativeSD.listDevices()
            withContext(Dispatchers.Main) { state = state.copy(devicesText = devices) }
        }
    }

    fun selectBackend(backend: Backend) {
        if (state.busy || backend == state.backend) return
        state = state.copy(backend = backend, status = "Backend: ${backend.label}")
        closeContext()
    }

    fun setSeedFromRandom() {
        state = state.copy(seed = Random.nextLong(1, Long.MAX_VALUE))
    }

    fun setInitImage(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val bmp = ImageUtils.loadScaled(getApplication(), uri)
                if (bmp == null) {
                    withContext(Dispatchers.Main) {
                        state = state.copy(error = "Could not decode the selected image")
                    }
                    return@launch
                }
                val chw = ImageUtils.bitmapToChw(bmp)
                withContext(Dispatchers.Main) {
                    state = state.copy(
                        initImage = bmp,
                        initChw = chw,
                        initW = bmp.width,
                        initH = bmp.height,
                        error = null
                    )
                }
            } catch (t: Throwable) {
                withContext(Dispatchers.Main) {
                    state = state.copy(error = "Could not load image: ${t.message}")
                }
            }
        }
    }

    fun clearInitImage() {
        state = state.copy(initImage = null, initChw = null, initW = 0, initH = 0)
    }

    private suspend fun ensureContextLocked(keyModel: String, keyVae: String, backend: Backend): Long {
        val key = "$keyModel|$keyVae|${backend.label}|${state.flashAttn}"
        if (ctxHandle != 0L && ctxKey == key) return ctxHandle
        closeContext()
        val device = backend.resolve(state.devicesText)
        val threads = Runtime.getRuntime().availableProcessors().coerceIn(2, 8)
        val handle = NativeSD.nativeCreateContext(
            keyModel,
            keyVae,
            device,
            threads,
            state.flashAttn,
            progressListener
        )
        ctxHandle = handle
        ctxKey = key
        return handle
    }

    fun closeContext() {
        if (ctxHandle != 0L) {
            NativeSD.nativeDestroyContext(ctxHandle)
            ctxHandle = 0L
            ctxKey = ""
        }
    }

    fun cancel() {
        if (ctxHandle != 0L) {
            try {
                NativeSD.nativeCancel(ctxHandle)
            } catch (_: Throwable) {
            }
        }
    }

    fun generate() {
        val s = state
        if (s.busy) return
        if (s.modelPath.isBlank()) {
            state = s.copy(error = "Select a model file (.gguf or .safetensors) first")
            return
        }
        if (!File(s.modelPath).exists()) {
            state = s.copy(error = "Model file not found: ${s.modelPath}")
            return
        }
        viewModelScope.launch {
            state = state.copy(
                busy = true,
                error = null,
                progress = null,
                status = "Loading model / preparing",
                savedUri = null
            )
            try {
                val snapshot = state
                val w = round64(snapshot.width)
                val h = round64(snapshot.height)
                val seed = if (snapshot.seed < 0L) Random.nextLong(1, Long.MAX_VALUE) else snapshot.seed
                val loras = snapshot.loras.filter { it.enabled }

                val result = withContext(Dispatchers.IO) {
                    val handle = ensureContextLocked(snapshot.modelPath, snapshot.vaePath, snapshot.backend)
                    val gen = NativeSD.nativeGenerate(
                        handle,
                        snapshot.prompt,
                        snapshot.negative,
                        w,
                        h,
                        snapshot.steps,
                        snapshot.cfg,
                        seed,
                        snapshot.sampler,
                        snapshot.scheduler,
                        snapshot.strength,
                        snapshot.initChw,
                        snapshot.initW,
                        snapshot.initH,
                        loras.map { it.path }.toTypedArray(),
                        loras.map { it.weight }.toFloatArray()
                    )
                    Triple(ImageUtils.chwToBitmap(gen.pixels, gen.width, gen.height), gen.width, gen.height)
                }
                state = state.copy(
                    busy = false,
                    progress = 1f,
                    status = "Done (seed $seed)",
                    resultImage = result.first,
                    resultW = result.second,
                    resultH = result.third,
                    seed = seed
                )
            } catch (t: Throwable) {
                state = state.copy(
                    busy = false,
                    error = t.message ?: "Generation failed",
                    status = ""
                )
            }
        }
    }

    fun upscale() {
        val s = state
        if (s.busy) return
        val bmp = s.resultImage
        if (bmp == null) {
            state = s.copy(error = "Generate an image before upscaling")
            return
        }
        if (s.upscalerModel.isBlank() || !File(s.upscalerModel).exists()) {
            state = s.copy(error = "Select a Real-ESRGAN model (.gguf/.safetensors/.pth)")
            return
        }
        viewModelScope.launch {
            state = state.copy(busy = true, error = null, progress = null, status = "Upscaling", savedUri = null)
            try {
                val snapshot = state
                val chw = ImageUtils.bitmapToChw(bmp)
                val result = withContext(Dispatchers.IO) {
                    val device = snapshot.backend.resolve(snapshot.devicesText)
                    val threads = Runtime.getRuntime().availableProcessors().coerceIn(2, 8)
                    val res = NativeSD.nativeUpscale(
                        snapshot.upscalerModel,
                        device,
                        threads,
                        snapshot.upscaleTile,
                        chw,
                        bmp.width,
                        bmp.height,
                        progressListener
                    )
                    Triple(ImageUtils.chwToBitmap(res.pixels, res.width, res.height), res.width, res.height)
                }
                state = state.copy(
                    busy = false,
                    progress = 1f,
                    status = "Upscaled to ${result.second}x${result.third}",
                    resultImage = result.first,
                    resultW = result.second,
                    resultH = result.third
                )
            } catch (t: Throwable) {
                state = state.copy(busy = false, error = t.message ?: "Upscale failed", status = "")
            }
        }
    }

    fun saveResult() {
        val bmp = state.resultImage ?: return
        val ctx: Context = getApplication()
        val name = "tensordiff_${System.currentTimeMillis()}.png"
        val uri = ImageUtils.savePng(ctx, bmp, name)
        state = state.copy(
            savedUri = uri,
            error = if (uri == null) "Could not save image (storage permission?)" else null,
            status = if (uri != null) "Saved to Pictures/TensorFlow" else state.status
        )
    }

    override fun onCleared() {
        closeContext()
        super.onCleared()
    }

    companion object {
        fun round64(v: Int): Int = ((v.coerceIn(64, 2048) + 32) / 64) * 64
    }
}
