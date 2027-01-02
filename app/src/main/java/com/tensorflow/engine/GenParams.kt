package com.tensorflow.engine

import androidx.compose.ui.geometry.Offset
import org.json.JSONArray
import org.json.JSONObject

data class LoraSelection(
    val path: String,
    val weight: Float = 0.8f,
    val enabled: Boolean = true
)

/** A single brush stroke of the inpainting mask. Points are normalized (0..1). */
data class MaskStroke(
    val points: List<Offset>,
    val radius: Float
)

/** Generation modes supported by the bundled stable-diffusion.cpp C API. */
enum class GenMode(val id: String, val label: String, val description: String) {
    TXT2IMG("txt2img", "Text to image", "Generate from pure noise using only the prompt."),
    IMG2IMG("img2img", "Image to image", "Transform an initial image using denoise strength."),
    INPAINT("inpaint", "Inpaint", "Repaint only the region marked by a painted mask.");

    companion object {
        fun fromId(id: String?): GenMode = entries.firstOrNull { it.id == id } ?: TXT2IMG
    }
}

/**
 * A complete snapshot of the generation parameters used for one image,
 * persisted with history entries, presets and per-model profiles.
 */
data class GenParams(
    val modelPath: String = "",
    val vaePath: String = "",
    val backend: String = "",
    // Split-component loading (optional). For UNet-only GGUF workflows pass
    // diffusionModelPath (+ clip/text-encoder paths as needed) and leave modelPath empty.
    val diffusionModelPath: String = "",
    val clipLPath: String = "",
    val clipGPath: String = "",
    val t5xxlPath: String = "",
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
    val loras: List<LoraSelection> = emptyList(),
    val initImageUsed: Boolean = false,
    val maskUsed: Boolean = false,
    val upscalerModel: String = "",
    val timeMs: Long = 0
) {
    /**
     * Identity of the weights this parameter set needs. Must match
     * [LoadParams.key] for generation to run against a loaded context.
     */
    fun contextKey(wtype: String = ""): String =
        "$modelPath|$vaePath|$backend|$diffusionModelPath|$clipLPath|$clipGPath|$t5xxlPath|$wtype|$flashAttn"

    fun toJson(): JSONObject = JSONObject().apply {
        put("modelPath", modelPath)
        put("vaePath", vaePath)
        put("backend", backend)
        put("diffusionModelPath", diffusionModelPath)
        put("clipLPath", clipLPath)
        put("clipGPath", clipGPath)
        put("t5xxlPath", t5xxlPath)
        put("prompt", prompt)
        put("negative", negative)
        put("width", width)
        put("height", height)
        put("steps", steps)
        put("cfg", cfg.toDouble())
        put("seed", seed)
        put("sampler", sampler)
        put("scheduler", scheduler)
        put("strength", strength.toDouble())
        put("flashAttn", flashAttn)
        put("loras", JSONArray().apply {
            loras.forEach { l ->
                put(JSONObject().apply {
                    put("path", l.path)
                    put("weight", l.weight.toDouble())
                    put("enabled", l.enabled)
                })
            }
        })
        put("initImageUsed", initImageUsed)
        put("maskUsed", maskUsed)
        put("upscalerModel", upscalerModel)
        put("timeMs", timeMs)
    }

    companion object {
        fun fromJson(o: JSONObject): GenParams {
            val loras = ArrayList<LoraSelection>()
            val arr = o.optJSONArray("loras")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val lo = arr.getJSONObject(i)
                    loras.add(
                        LoraSelection(
                            path = lo.optString("path", ""),
                            weight = lo.optDouble("weight", 0.8).toFloat(),
                            enabled = lo.optBoolean("enabled", true)
                        )
                    )
                }
            }
            return GenParams(
                modelPath = o.optString("modelPath", ""),
                vaePath = o.optString("vaePath", ""),
                backend = o.optString("backend", ""),
                diffusionModelPath = o.optString("diffusionModelPath", ""),
                clipLPath = o.optString("clipLPath", ""),
                clipGPath = o.optString("clipGPath", ""),
                t5xxlPath = o.optString("t5xxlPath", ""),
                prompt = o.optString("prompt", ""),
                negative = o.optString("negative", ""),
                width = o.optInt("width", 512),
                height = o.optInt("height", 512),
                steps = o.optInt("steps", 20),
                cfg = o.optDouble("cfg", 6.0).toFloat(),
                seed = o.optLong("seed", -1L),
                sampler = o.optString("sampler", "euler_a"),
                scheduler = o.optString("scheduler", "discrete"),
                strength = o.optDouble("strength", 0.6).toFloat(),
                flashAttn = o.optBoolean("flashAttn", false),
                loras = loras,
                initImageUsed = o.optBoolean("initImageUsed", false),
                maskUsed = o.optBoolean("maskUsed", false),
                upscalerModel = o.optString("upscalerModel", ""),
                timeMs = o.optLong("timeMs", 0L)
            )
        }
    }
}
