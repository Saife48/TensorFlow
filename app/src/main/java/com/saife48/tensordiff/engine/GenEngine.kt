package com.saife48.tensordiff.engine

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.saife48.tensordiff.service.GenerationService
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

/** Everything a single generation run needs, captured up front. */
data class GenerateRequest(
    val params: GenParams,
    val seed: Long,
    val initChw: ByteArray?,
    val initW: Int,
    val initH: Int,
    val maskChw: ByteArray?,
    val loraPaths: Array<String>,
    val loraMults: FloatArray
)

/** Paths/options needed to explicitly load a model context before generating. */
data class LoadParams(
    val modelPath: String,
    val vaePath: String,
    val backend: String,
    val diffusionModelPath: String,
    val clipLPath: String,
    val clipGPath: String,
    val t5xxlPath: String,
    val flashAttn: Boolean
)

/**
 * Singleton engine owning the native stable-diffusion.cpp context.
 *
 * Generation and upscaling always run on a single dedicated worker thread so
 * the UI and the foreground service can observe progress via StateFlows. If
 * a run is active when the app is backgrounded or the screen locks, the
 * foreground service (started via [startRequested]) keeps the process alive
 * and holds a partial wake lock until the run finishes.
 */
object GenEngine {
    const val OP_GENERATE = "generate"
    const val OP_UPSCALE = "upscale"
    const val OP_LOAD = "load"

    private val executor: ExecutorService = Executors.newSingleThreadExecutor()

    private val _state = MutableStateFlow<EngineState>(EngineState.Idle)
    val state: StateFlow<EngineState> = _state

    private val _progress = MutableStateFlow(EngineProgress())
    val progress: StateFlow<EngineProgress> = _progress

    val progressListener = object : ProgressListener {
        override fun onProgress(stage: String, completed: Long, total: Long) {
            _progress.value = EngineProgress(stage, completed, total)
        }
    }

    private var ctxHandle: Long = 0L
    private var ctxKey = ""

    val isRunning: Boolean get() = _state.value is EngineState.Running

    /** Cached model context, created on first use. Runs on the worker thread only. */
    fun ensureContext(
        modelPath: String,
        vaePath: String,
        backend: String,
        diffusionModelPath: String = "",
        clipLPath: String = "",
        clipGPath: String = "",
        t5xxlPath: String = "",
        flashAttn: Boolean = false
    ): Long {
        val key = "$modelPath|$vaePath|$backend|$diffusionModelPath|$clipLPath|$clipGPath|$t5xxlPath|$flashAttn"
        if (ctxHandle != 0L && ctxKey == key) return ctxHandle
        closeContext()
        ctxHandle = NativeSD.nativeCreateContext(
            modelPath, vaePath, backend,
            diffusionModelPath, clipLPath, clipGPath, t5xxlPath,
            Runtime.getRuntime().availableProcessors().coerceIn(2, 8),
            flashAttn,
            progressListener
        )
        ctxKey = key
        return ctxHandle
    }

    fun closeContext() {
        if (ctxHandle != 0L) {
            try {
                NativeSD.nativeDestroyContext(ctxHandle)
            } catch (_: Throwable) {
            }
            ctxHandle = 0L
            ctxKey = ""
        }
    }

    fun invalidateContext() = closeContext()

    fun cancel() {
        if (ctxHandle != 0L) {
            try {
                NativeSD.nativeCancel(ctxHandle)
            } catch (_: Throwable) {
            }
        }
    }

    /** Explicitly loads (and caches) the native model context on the worker thread. */
    fun loadModel(context: Context, p: LoadParams, startService: Boolean): Boolean {
        if (isRunning) return false
        _progress.value = EngineProgress("loading", 0, 0)
        _state.value = EngineState.Running(OP_LOAD, "Loading model")
        if (startService) startForegroundService(context)
        executor.execute {
            val result: Result<GenResult?> = try {
                ensureContext(
                    p.modelPath, p.vaePath, p.backend,
                    p.diffusionModelPath, p.clipLPath, p.clipGPath, p.t5xxlPath,
                    p.flashAttn
                )
                Result.success(null)
            } catch (t: Throwable) {
                Result.failure(t)
            }
            publishResult(OP_LOAD, result)
        }
        return true
    }

    /**
     * Starts a generation. Returns false if the engine is already busy.
     * The completion is delivered through [state]; observe it instead of
     * waiting on this call.
     */
    fun generate(context: Context, req: GenerateRequest, startService: Boolean): Boolean {
        if (isRunning) return false
        _progress.value = EngineProgress("loading", 0, 0)
        _state.value = EngineState.Running(OP_GENERATE, "Generating")
        if (startService) startForegroundService(context)
        executor.execute {
            val result: Result<GenResult> = try {
                val p = req.params
                val handle = ensureContext(
                    p.modelPath, p.vaePath, p.backend,
                    p.diffusionModelPath, p.clipLPath, p.clipGPath, p.t5xxlPath,
                    p.flashAttn
                )
                Result.success(
                    NativeSD.nativeGenerate(
                        handle, p.prompt, p.negative, p.width, p.height, p.steps, p.cfg,
                        req.seed, p.sampler, p.scheduler, p.strength,
                        req.initChw, req.initW, req.initH, req.maskChw,
                        req.loraPaths, req.loraMults
                    )
                )
            } catch (t: Throwable) {
                Result.failure(t)
            }
            publishResult(OP_GENERATE, result)
        }
        return true
    }

    /** Starts a Real-ESRGAN upscale of the given image. Returns false if busy. */
    fun upscale(
        context: Context,
        modelPath: String,
        backend: String,
        tileSize: Int,
        chw: ByteArray,
        w: Int,
        h: Int,
        startService: Boolean
    ): Boolean {
        if (isRunning) return false
        _progress.value = EngineProgress("loading", 0, 0)
        _state.value = EngineState.Running(OP_UPSCALE, "Upscaling")
        if (startService) startForegroundService(context)
        executor.execute {
            val result: Result<GenResult> = try {
                Result.success(
                    NativeSD.nativeUpscale(
                        modelPath, backend,
                        Runtime.getRuntime().availableProcessors().coerceIn(2, 8),
                        tileSize, chw, w, h, progressListener
                    )
                )
            } catch (t: Throwable) {
                Result.failure(t)
            }
            publishResult(OP_UPSCALE, result)
        }
        return true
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

    private fun startForegroundService(context: Context) {
        try {
            val ctx = context.applicationContext
            ContextCompat.startForegroundService(ctx, Intent(ctx, GenerationService::class.java))
        } catch (_: Throwable) {
            // No service or no permission: the run continues in-process anyway.
        }
    }
}
