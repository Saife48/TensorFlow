package com.saife48.tensordiff.engine

import android.content.Context
import org.json.JSONObject
import java.io.File

/**
 * Model-specific profiles: remembers preferred generation settings per
 * diffusion model, applied automatically when the model is selected
 * (if the auto-profile toggle is on).
 */
object ModelProfileStore {
    private const val FILE = "model_profiles.json"

    private fun file(context: Context): File = File(context.filesDir, FILE)

    private fun index(context: Context): JSONObject =
        try {
            val f = file(context)
            if (f.exists()) JSONObject(f.readText()) else JSONObject()
        } catch (_: Throwable) {
            JSONObject()
        }

    fun load(context: Context, modelPath: String): GenParams? {
        if (modelPath.isBlank()) return null
        return try {
            val o = index(context).optJSONObject(modelPath) ?: return null
            GenParams.fromJson(o)
        } catch (_: Throwable) {
            null
        }
    }

    fun save(context: Context, modelPath: String, params: GenParams) {
        if (modelPath.isBlank()) return
        try {
            val o = index(context)
            o.put(modelPath, params.toJson())
            file(context).writeText(o.toString())
        } catch (_: Throwable) {
        }
    }

    fun remove(context: Context, modelPath: String) {
        try {
            val o = index(context)
            o.remove(modelPath)
            file(context).writeText(o.toString())
        } catch (_: Throwable) {
        }
    }
}
