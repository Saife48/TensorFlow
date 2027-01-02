package com.tensorflow.engine

/**
 * JNI bridge to stable-diffusion.cpp (compiled with Vulkan + OpenCL + CPU backends).
 *
 * All heavy calls block the calling thread; invoke them from a background dispatcher.
 */
object NativeSD {

    init {
        System.loadLibrary("tensordiff")
    }

    external fun nativeSetCrashFilePath(path: String)

    fun installCrashFile(context: android.content.Context) {
        try {
            val f = java.io.File(context.filesDir, "logs/last_crash.txt")
            f.parentFile?.mkdirs()
            nativeSetCrashFilePath(f.absolutePath)
        } catch (t: Throwable) {
            LogStore.w("native", "Could not install native crash file: ${t.message}")
        }
    }

    external fun nativeListDevices(): String
    external fun nativeSystemInfo(): String
    external fun nativeVersion(): String

    /**
     * Creates a generation context. `backend` is a backend assignment string such as
     * "cpu", "Vulkan0" or "OpenCL0" (see [listDevices]). Creating a context only
     * stores the configuration — call [nativePreload] to read the weights.
     *
     * `wtype` optionally overrides the weight type at load time (in-memory
     * conversion, e.g. "q8_0"/"q4_0"); empty keeps the file's stored types.
     *
     * For split-component models (e.g. SDXL/Flux GGUF UNet + separate text encoders),
     * pass the component paths via [diffusionModelPath]/[clipLPath]/[clipGPath]/[t5xxlPath]
     * and leave [modelPath] empty. For single-file checkpoints, pass [modelPath].
     */
    external fun nativeCreateContext(
        modelPath: String,
        vaePath: String,
        backend: String,
        diffusionModelPath: String,
        clipLPath: String,
        clipGPath: String,
        t5xxlPath: String,
        wtype: String,
        threads: Int,
        flashAttn: Boolean,
        listener: ProgressListener?
    ): Long

    /** Reads the configured model weights into the context without sampling. */
    external fun nativePreload(handle: Long)

    external fun nativeDestroyContext(handle: Long)
    external fun nativeCancel(handle: Long)

    external fun nativeGenerate(
        handle: Long,
        prompt: String,
        negative: String,
        width: Int,
        height: Int,
        steps: Int,
        cfg: Float,
        seed: Long,
        sampler: String,
        scheduler: String,
        strength: Float,
        initImage: ByteArray?,
        initWidth: Int,
        initHeight: Int,
        maskImage: ByteArray?,
        loraPaths: Array<String>,
        loraMults: FloatArray
    ): GenResult

    external fun nativeUpscale(
        modelPath: String,
        backend: String,
        threads: Int,
        tileSize: Int,
        image: ByteArray,
        width: Int,
        height: Int,
        listener: ProgressListener?
    ): GenResult

    fun listDevices(): String = try {
        nativeListDevices()
    } catch (t: Throwable) {
        "error: ${t.message}"
    }

    fun systemInfo(): String = try {
        nativeSystemInfo()
    } catch (t: Throwable) {
        "error: ${t.message}"
    }

    fun version(): String = try {
        nativeVersion()
    } catch (t: Throwable) {
        "error: ${t.message}"
    }
}
