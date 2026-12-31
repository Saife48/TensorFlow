package com.saife48.tensordiff.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class HistoryEntry(
    val id: Long,
    val timeMs: Long,
    val fileName: String,
    val params: GenParams
)

/**
 * Generation history: one PNG plus a JSON metadata entry per generation,
 * stored in the app's private files dir (no storage permission required,
 * preserved across in-place app updates).
 */
object HistoryStore {
    private const val INDEX = "history.json"
    private const val DEFAULT_LIMIT = 200

    fun dir(context: Context): File =
        File(context.filesDir, "history").apply { if (!exists()) mkdirs() }

    private fun indexFile(context: Context): File = File(dir(context), INDEX)

    fun limit(context: Context): Int =
        Prefs.getInt(context, Prefs.HISTORY_LIMIT, DEFAULT_LIMIT).coerceAtLeast(10)

    fun list(context: Context): List<HistoryEntry> {
        val f = indexFile(context)
        if (!f.exists()) return emptyList()
        return try {
            val arr = JSONArray(f.readText())
            val out = ArrayList<HistoryEntry>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                out.add(
                    HistoryEntry(
                        id = o.getLong("id"),
                        timeMs = o.getLong("timeMs"),
                        fileName = o.getString("fileName"),
                        params = GenParams.fromJson(o.getJSONObject("params"))
                    )
                )
            }
            out.sortedByDescending { it.timeMs }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    /** Saves a PNG + metadata. Returns the new entry or null on failure. */
    fun save(context: Context, bitmap: Bitmap, params: GenParams): HistoryEntry? {
        return try {
            val id = System.currentTimeMillis()
            val fileName = "$id.png"
            val file = File(dir(context), fileName)
            file.outputStream().use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 95, out)
            }
            val entry = HistoryEntry(id = id, timeMs = id, fileName = fileName, params = params)
            val entries = ArrayList<HistoryEntry>()
            entries.add(entry)
            entries.addAll(list(context))
            val cap = limit(context)
            while (entries.size > cap) {
                val removed = entries.removeAt(entries.size - 1)
                try {
                    File(dir(context), removed.fileName).delete()
                } catch (_: Throwable) {
                }
            }
            indexFile(context).writeText(toJson(entries).toString())
            entry
        } catch (_: Throwable) {
            null
        }
    }

    fun delete(context: Context, entry: HistoryEntry) {
        try {
            File(dir(context), entry.fileName).delete()
        } catch (_: Throwable) {
        }
        val entries = list(context).filter { it.id != entry.id }
        indexFile(context).writeText(toJson(entries).toString())
    }

    fun clear(context: Context) {
        dir(context).listFiles()?.forEach { it.delete() }
    }

    fun file(context: Context, entry: HistoryEntry): File = File(dir(context), entry.fileName)

    /** Decodes a (possibly subsampled) thumbnail/full image of an entry. */
    fun loadBitmap(context: Context, entry: HistoryEntry, maxDim: Int = 1024): Bitmap? {
        val file = file(context, entry)
        if (!file.exists()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / sample > maxDim || bounds.outHeight / sample > maxDim) sample *= 2
        return BitmapFactory.decodeFile(
            file.absolutePath,
            BitmapFactory.Options().apply { inSampleSize = sample }
        )
    }

    private fun toJson(entries: List<HistoryEntry>): JSONArray =
        JSONArray().apply {
            entries.forEach { e ->
                put(
                    JSONObject().apply {
                        put("id", e.id)
                        put("timeMs", e.timeMs)
                        put("fileName", e.fileName)
                        put("params", e.params.toJson())
                    }
                )
            }
        }
}
