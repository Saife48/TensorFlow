package com.tensorflow.engine

import android.content.Context
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Offline backup / restore of user configuration and history metadata.
 * Images are included only when explicitly requested (they are sent as base64
 * inside the exported JSON file, which stays on-device unless shared by the user).
 */
object BackupManager {
    const val SCHEMA = "tensordiff.backup"
    const val VERSION = 1
    private const val FILE_NAME = "tensordiff_backup.json"

    data class Validation(val ok: Boolean, val version: Int, val categories: List<String>, val message: String)

    fun exportBackup(context: Context, includeImages: Boolean): File {
        val root = JSONObject()
        root.put("schema", SCHEMA)
        root.put("version", VERSION)
        root.put("created_ms", System.currentTimeMillis())
        root.put("app", "TensorFlow (com.tensorflow)")

        val data = JSONObject()
        data.put("settings", JSONObject(SettingsStore.exportJson(context)).getJSONObject("settings"))
        data.put("presets", readJsonArray(File(context.filesDir, "presets.json")))
        data.put("model_profiles", readJsonArray(File(context.filesDir, "model_profiles.json")))
        data.put("history", readJsonArray(File(context.filesDir, "history/history.json")))

        if (includeImages) {
            val images = JSONArray()
            HistoryStore.dir(context).listFiles { f -> f.extension.lowercase() == "png" }
                ?.sortedBy { it.name }?.forEach { f ->
                    try {
                        val obj = JSONObject()
                        obj.put("name", f.name)
                        obj.put("base64", Base64.encodeToString(f.readBytes(), Base64.NO_WRAP))
                        images.put(obj)
                    } catch (_: Throwable) {
                    }
                }
            data.put("images", images)
        }
        root.put("data", data)

        val f = File(context.filesDir, FILE_NAME)
        val tmp = File(context.filesDir, "$FILE_NAME.tmp")
        tmp.writeText(root.toString(2))
        if (!tmp.renameTo(f)) {
            tmp.copyTo(f, overwrite = true)
            tmp.delete()
        }
        return f
    }

    fun validate(json: String): Validation {
        return try {
            val root = JSONObject(json)
            if (root.optString("schema") != SCHEMA) {
                return Validation(false, -1, emptyList(), "Unrecognized backup format")
            }
            val v = root.optInt("version", -1)
            if (v > VERSION) return Validation(false, v, emptyList(), "Backup version $v is newer than supported ($VERSION)")
            if (v < 1) return Validation(false, v, emptyList(), "Invalid backup version")
            val data = root.optJSONObject("data") ?: return Validation(false, v, emptyList(), "Missing data section")
            val present = listOf("settings", "presets", "model_profiles", "history", "images")
                .filter { data.has(it) }
            Validation(true, v, present, "Valid backup v$v · categories: ${present.joinToString()}")
        } catch (t: Throwable) {
            Validation(false, -1, emptyList(), "Invalid backup JSON: ${t.message}")
        }
    }

    /** Restores only the selected categories. Existing data in those categories is overwritten. */
    fun restore(context: Context, json: String, categories: Set<String>): Validation {
        val check = validate(json)
        if (!check.ok) return check
        val data = JSONObject(json).getJSONObject("data")

        if ("settings" in categories && data.has("settings")) {
            val settingsJson = JSONObject().apply {
                put("schema", "tensordiff.settings")
                put("version", Prefs.SCHEMA_VERSION)
                put("settings", data.getJSONObject("settings"))
            }
            SettingsStore.importJson(context, settingsJson.toString())
        }
        fun restoreArray(key: String, dest: File) {
            if (key !in categories || !data.has(key)) return
            val arr = data.optJSONArray(key) ?: return
            val tmp = File(dest.parentFile, "${dest.name}.restore.tmp")
            tmp.writeText(arr.toString(2))
            if (!tmp.renameTo(dest)) {
                tmp.copyTo(dest, overwrite = true)
                tmp.delete()
            }
        }
        restoreArray("presets", File(context.filesDir, "presets.json"))
        restoreArray("model_profiles", File(context.filesDir, "model_profiles.json"))
        restoreArray("history", File(context.filesDir, "history/history.json"))
        if ("images" in categories && data.has("images")) {
            val images = data.getJSONArray("images")
            val dir = HistoryStore.dir(context)
            for (i in 0 until images.length()) {
                val o = images.getJSONObject(i)
                val name = o.optString("name").substringAfterLast('/')
                if (name.isBlank() || name.contains("..")) continue
                try {
                    File(dir, name).writeBytes(Base64.decode(o.getString("base64"), Base64.NO_WRAP))
                } catch (_: Throwable) {
                }
            }
        }
        return check
    }

    private fun readJsonArray(f: File): JSONArray = try {
        if (f.exists()) JSONArray(f.readText()) else JSONArray()
    } catch (_: Throwable) {
        JSONArray()
    }
}
