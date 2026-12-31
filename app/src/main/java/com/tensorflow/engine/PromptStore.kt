package com.tensorflow.engine

import android.content.Context
import org.json.JSONArray
import java.io.File

data class PromptTemplate(val name: String, val prompt: String, val negative: String = "")

/**
 * Local prompt library: recent prompts (from completed generations), user snippets
 * and built-in templates. Everything stays in app-private storage.
 */
object PromptStore {
    private const val FILE = "prompt_library.json"
    private const val MAX_RECENT = 50

    val BUILTIN_TEMPLATES = listOf(
        PromptTemplate("Portrait", "photorealistic portrait, soft studio lighting, shallow depth of field, 85mm", "blurry, deformed, extra fingers, watermark"),
        PromptTemplate("Landscape", "cinematic landscape, golden hour, dramatic clouds, ultra detailed, natural colors", "oversaturated, artifacts, text"),
        PromptTemplate("Product", "studio product photography, clean backdrop, sharp focus, soft reflections", "cluttered, distorted, low quality"),
        PromptTemplate("Anime", "anime illustration, clean lineart, vibrant colors, detailed background", "lowres, bad anatomy, watermark")
    )

    private fun file(context: Context) = File(context.filesDir, FILE)

    fun loadRecents(context: Context): List<String> {
        val f = file(context)
        if (!f.exists()) return emptyList()
        return try {
            val arr = JSONArray(f.readText())
            (0 until arr.length()).map { arr.getString(it) }.filter { it.isNotBlank() }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    fun addRecent(context: Context, prompt: String): List<String> {
        val text = prompt.trim()
        if (text.isBlank()) return loadRecents(context)
        val updated = (listOf(text) + loadRecents(context)).distinct().take(MAX_RECENT)
        val arr = JSONArray()
        updated.forEach { arr.put(it) }
        try {
            val f = file(context)
            val tmp = File(f.parentFile, "${f.name}.tmp")
            tmp.writeText(arr.toString(2))
            if (!tmp.renameTo(f)) {
                tmp.copyTo(f, overwrite = true)
                tmp.delete()
            }
        } catch (_: Throwable) {
        }
        return updated
    }

    fun clearRecents(context: Context) {
        file(context).delete()
    }
}
