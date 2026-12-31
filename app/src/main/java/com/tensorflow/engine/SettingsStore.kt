package com.tensorflow.engine

import android.content.Context
import org.json.JSONObject
import java.io.File

/**
 * Versioned settings export/import/validation over [Prefs]. Export files are
 * written atomically to app-private storage and can be shared by the user.
 */
object SettingsStore {
    private const val EXPORT_FILE = "settings_export.json"

    fun exportJson(context: Context): String {
        val o = JSONObject()
        o.put("schema", "tensordiff.settings")
        o.put("version", Prefs.SCHEMA_VERSION)
        val values = JSONObject()
        Prefs.all(context).forEach { (k, v) -> values.put(k, v) }
        o.put("settings", values)
        return o.toString(2)
    }

    fun exportToFile(context: Context): File {
        val f = File(context.filesDir, EXPORT_FILE)
        val tmp = File(context.filesDir, "$EXPORT_FILE.tmp")
        tmp.writeText(exportJson(context))
        if (!tmp.renameTo(f)) {
            tmp.copyTo(f, overwrite = true)
            tmp.delete()
        }
        return f
    }

    data class ImportResult(val ok: Boolean, val applied: Int, val message: String)

    fun validate(json: String): ImportResult {
        return try {
            val root = JSONObject(json)
            if (root.optString("schema") != "tensordiff.settings") {
                return ImportResult(false, 0, "Unrecognized settings format")
            }
            val version = root.optInt("version", -1)
            if (version > Prefs.SCHEMA_VERSION) {
                return ImportResult(false, 0, "Backup version $version is newer than this app supports")
            }
            val values = root.optJSONObject("settings")
                ?: return ImportResult(false, 0, "Missing settings object")
            var valid = 0
            val keys = values.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                if (k !in Prefs.ALL_KEYS) continue
                val v = values.get(k)
                if (v !is Boolean && v !is Int && v !is String) {
                    return ImportResult(false, 0, "Invalid value type for $k")
                }
                valid++
            }
            ImportResult(true, valid, "Valid settings backup (v$version, $valid entries)")
        } catch (t: Throwable) {
            ImportResult(false, 0, "Invalid JSON: ${t.message}")
        }
    }

    fun importJson(context: Context, json: String): ImportResult {
        val check = validate(json)
        if (!check.ok) return check
        val values = JSONObject(json).getJSONObject("settings")
        val edit = context.getSharedPreferences("tensordiff_prefs", Context.MODE_PRIVATE).edit()
        val keys = values.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            if (k !in Prefs.ALL_KEYS) continue
            when (val v = values.get(k)) {
                is Boolean -> edit.putBoolean(k, v)
                is Int -> edit.putInt(k, v)
                is String -> edit.putString(k, v)
            }
        }
        edit.apply()
        return check
    }
}
