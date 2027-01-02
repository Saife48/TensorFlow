package com.tensorflow.engine

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.tensorflow.service.GenerationService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

sealed class EngineState {
    object Idle : EngineState()
    data class Running(val op: String, val label: String) : EngineState()
    data class Done(val op: String, val result: GenResult?) : EngineState()
    data class Failed(val op: String, val message: String) : EngineState()
}

data class EngineProgress(
    val stage: String = "",
    val completed: Long = 0,
    val total: Long = 0
) {
    val fraction: Float? get() = if (total > 0) (completed.toFloat() / total.toFloat()) else null
}

/**
 * Shared lifecycle state of the app-level engine. Every screen reads this so
 * the model state is always presented consistently.
 */
enum class EngineStatus {
    /** No context; nothing in memory. */
    UNLOADED,

    /** A context exists and weights are being read right now. */
    LOADING,

    /** Weights are resident; generation can start immediately. */
    READY,

    /** A generation is running. */
    GENERATING,

    /** The last load failed; no usable context. Reload required. */
    ERROR
}

/** Everything a single generation run needs, captured up front. */
data class GenerateRequest(
    val params: GenParams,
    val seed: Long,
    val initRgb: ByteArray?,
    val initW: Int,
    val initH: Int,
    val maskRgb: ByteArray?,
    val loraPaths: Array<String>,
    val loraMults: FloatArray
)

/**
 * Paths/options that define which weights the context reads. Changing any of
 * these after a load requires an explicit reload; generation never applies a
 * new configuration silently.
 */
data class LoadParams(
    val modelPath: String,
    val vaePath: String,
    val backend: String,
    val diffusionModelPath: String,
    val clipLPath: String,
    val clipGPath: String,
    val t5xxlPath: String,
    val wtype: String = "",
    val flashAttn: Boolean
) {
    /** Identity of the loaded weights; two equal keys share one loaded model. */
    val key: String
        get() = "$modelPath|$vaePath|$backend|$diffusionModelPath|$clipLPath|$clipGPath|$t5xxlPath|$wtype|$flashAttn"
}

/**
 * App-level engine owning the native stable-diffusion.cpp context.
 *
 * Load, generate and unload are separate operations, all funneled through one
 * dedicated worker thread so they never overlap:
 *  - [loadModel] creates the context AND reads the weights (sd_ctx_preload_models);
 *    only after it succeeds does the engine report [EngineStatus.READY].
 *  - [generate] requires a READY context for the exact current configuration;
 *    it never loads, reloads or recreates anything.
 *  - [unload] frees the context and the weights.
 *
 * The UI observes [status] (lifecycle), [state] (operation results) and
 * [progress] (per-step/loading bytes). If a run is active when the app is
 * backgrounded, the foreground service keeps the process alive.
 */
object GenEngine {
    const val OP_GENERATE = "generate"
    const val OP_UPSCALE = "upscale"
    const val OP_LOAD = "load"
    const val OP_UNLOAD = "unload"

    private val executor: ExecutorService = Executors.newSingleThreadExecutor()

    private val _state = MutableStateFlow<EngineState>(EngineState.Idle)
    val state: StateFlow<EngineState> = _state

    private val _progress = MutableStateFlow(EngineProgress())
    val progress: StateFlow<EngineProgress> = _progress

    private val _status = MutableStateFlow(EngineStatus.UNLOADED)
    val status: StateFlow<EngineStatus> = _status

    val progressListener = object : ProgressListener {
        override fun onProgress(stage: String, completed: Long, total: Long) {
            _progress.value = EngineProgress(stage, completed, total)
        }
    }

    private var ctxHandle: Long = 0L
    private var loadedKey: String = ""

    val isRunning: Boolean get() = _status.value == EngineStatus.GENERATING

    /** Key of the currently loaded weights, or null when nothing is loaded. */
    fun loadedKey(): String? = ctxHandle.takeIf { it != 0L }?.let { loadedKey }

    /**
     * Loads a model: creates a fresh context and reads all configured weights.
     * Any previously loaded weights are freed first. On failure the context is
     * released and the status becomes [EngineStatus.ERROR].
     */
    fun loadModel(context: Context, p: LoadParams, startService: Boolean): Boolean {
        if (_status.value == EngineStatus.LOADING || _status.value == EngineStatus.GENERATING) return false
        _progress.value = EngineProgress("loading", 0, 0)
        _status.value = EngineStatus.LOADING
        _state.value = EngineState.Running(OP_LOAD, "Loading model")
        if (startService) startForegroundService(context)
        executor.execute {
            try {
                closeContextQuiet()
                val handle = NativeSD.nativeCreateContext(
                    p.modelPath, p.vaePath, p.backend,
                    p.diffusionModelPath, p.clipLPath, p.clipGPath, p.t5xxlPath,
                    p.wtype,
                    Runtime.getRuntime().availableProcessors().coerceIn(2, 8),
                    p.flashAttn,
                    progressListener
                )
                if (handle == 0L) throw IllegalStateException("Context creation failed")
                ctxHandle = handle
                loadedKey = p.key
                NativeSD.nativePreload(handle)
                _status.value = EngineStatus.READY
                _state.value = EngineState.Done(OP_LOAD, null)
            } catch (t: Throwable) {
                closeContextQuiet()
                _status.value = EngineStatus.ERROR
                _state.value = EngineState.Failed(OP_LOAD, t.message ?: "Model load failed")
            }
        }
        return true
    }

    /**
     * Starts a generation against the loaded context. Returns false without
     * side effects when the engine is busy or no model matching [req]'s
     * configuration is loaded — generation never loads or reloads weights.
     */
    fun generate(context: Context, req: GenerateRequest, startService: Boolean): Boolean {
        val st = _status.value
        if (st == EngineStatus.LOADING || st == EngineStatus.GENERATING) return false
        if (ctxHandle == 0L || loadedKey != req.params.contextKey()) return false
        _progress.value = EngineProgress("sampling", 0, 0)
        _status.value = EngineStatus.GENERATING
        _state.value = EngineState.Running(OP_GENERATE, "Generating")
        if (startService) startForegroundService(context)
        executor.execute {
            try {
                val p = req.params
                val result = NativeSD.nativeGenerate(
                    ctxHandle, p.prompt, p.negative, p.width, p.height, p.steps, p.cfg,
                    req.seed, p.sampler, p.scheduler, p.strength,
                    req.initRgb, req.initW, req.initH, req.maskRgb,
                    req.loraPaths, req.loraMults
                )
                // Weights stay resident after a finished run.
                _status.value = EngineStatus.READY
                _state.value = EngineState.Done(OP_GENERATE, result)
            } catch (t: Throwable) {
                _status.value = EngineStatus.READY
                _state.value = EngineState.Failed(OP_GENERATE, t.message ?: "Generation failed")
            }
        }
        return true
    }

    /**
     * Frees the loaded context and weights. Refused while a load or generation
     * is in flight (cancel the run first).
     */
    fun unload(): Boolean {
        val st = _status.value
        if (st == EngineStatus.LOADING || st == EngineStatus.GENERATING) return false
        executor.execute {
            closeContextQuiet()
            _status.value = EngineStatus.UNLOADED
            _state.value = EngineState.Done(OP_UNLOAD, null)
        }
        return true
    }

    /** Starts a Real-ESRGAN upscale of the given image. Returns false if busy. */
    fun upscale(
        context: Context,
        modelPath: String,
        backend: String,
        tileSize: Int,
        rgb: ByteArray,
        w: Int,
        h: Int,
        startService: Boolean
    ): Boolean {
        if (_status.value == EngineStatus.LOADING || _status.value == EngineStatus.GENERATING) return false
        _progress.value = EngineProgress("loading", 0, 0)
        _state.value = EngineState.Running(OP_UPSCALE, "Upscaling")
        if (startService) startForegroundService(context)
        executor.execute {
            val result: Result<GenResult> = try {
                Result.success(
                    NativeSD.nativeUpscale(
                        modelPath, backend,
                        Runtime.getRuntime().availableProcessors().coerceIn(2, 8),
                        tileSize, rgb, w, h, progressListener
                    )
                )
            } catch (t: Throwable) {
                Result.failure(t)
            }
            publishResult(OP_UPSCALE, result)
        }
        return true
    }

    fun cancel() {
        if (ctxHandle != 0L) {
            try {
                NativeSD.nativeCancel(ctxHandle)
            } catch (_: Throwable) {
            }
        }
    }

    private fun publishResult(op: String, result: Result<GenResult?>) {
        _state.value = result.fold(
            onSuccess = { EngineState.Done(op, it) },
            onFailure = { EngineState.Failed(op, it.message ?: "Operation failed") }
        )
    }

    /**
     * Call after handling a terminal state (Done/Failed) so a freshly
     * collected flow sees Idle instead of replaying the old result.
     */
    fun acknowledge() {
        if (_state.value !is EngineState.Running) {
            _state.value = EngineState.Idle
        }
    }

    private fun closeContextQuiet() {
        if (ctxHandle != 0L) {
            try {
                NativeSD.nativeDestroyContext(ctxHandle)
            } catch (_: Throwable) {
            }
            ctxHandle = 0L
            loadedKey = ""
        }
    }

    /** App shutdown: frees the native context and weights. */
    fun closeContext() {
        closeContextQuiet()
        _status.value = EngineStatus.UNLOADED
    }

    private fun startForegroundService(context: Context) {
        try {
            val ctx = context.applicationContext
            ContextCompat.startForegroundService(ctx, Intent(ctx, GenerationService::class.java))
        } catch (_: Throwable) {
            // No service or no permission: the run continues in-process anyway.
        }
    }
}
