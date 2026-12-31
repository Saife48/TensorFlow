package com.tensorflow.engine

/** Progress callback invoked from native code while generating/upscaling. */
interface ProgressListener {
    fun onProgress(stage: String, completed: Long, total: Long)
}
