package com.saife48.tensordiff.engine

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class Preset(
    val name: String,
    val params: GenParams,
    val builtin: Boolean = false
)

/**
 * Custom generation presets. The built-in "Default" preset always exists and
 * restores the app defaults; user presets can be created, overwritten and
 * deleted freely.
 */
object PresetStore {
    private const val FILE = "presets.json"
    private const val DEFAULT_NAME = "Default"

    private fun file(context: Context): File = File(context.filesDir, FILE)

    fun defaultParams(): GenParams = GenParams()

    fun list(context: Context): List<Preset> {
        val out = ArrayList<Preset>()
        out.add(Preset(DEFAULT_NAME, defaultParams(), builtin = true))
        val f = file(context)
        if (f.exists()) {
            try {
                val arr = JSONArray(f.readText())
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val name = o.getString("name")
                    if (name == DEFAULT_NAME) continue
                    out.add(Preset(name, GenParams.fromJson(o.getJSONObject("params"))))
                }
            } catch (_: Throwable) {
            }
        }
        return out
    }

    /** Creates or overwrites a user preset. Returns false for the builtin name. */
    fun save(context: Context, name: String, params: GenParams): Boolean {
        val trimmed = name.trim()
        if (trimmed.isEmpty() || trimmed == DEFAULT_NAME) return false
        val entries = list(context).filter { !it.builtin }.toMutableList()
        entries.removeAll { it.name == trimmed }
        entries.add(Preset(trimmed, params))
        persist(context, entries)
        return true
    }

    fun delete(context: Context, name: String) {
        val entries = list(context).filter { !it.builtin && it.name != name }
        persist(context, entries)
    }

    private fun persist(context: Context, entries: List<Preset>) {
        try {
            val arr = JSONArray()
            entries.filter { !it.builtin }.forEach { p ->
                arr.put(JSONObject().apply {
                    put("name", p.name)
                    put("params", p.params.toJson())
                })
            }
            file(context).writeText(arr.toString())
        } catch (_: Throwable) {
        }
    }
}
