package com.tensorflow.engine

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.graphics.ImageDecoder
import java.io.File

object ImageUtils {

    /** Converts an ARGB bitmap to planar RGB (CHW U8), the layout used by sd.cpp tensors. */
    fun bitmapToChw(bitmap: Bitmap): ByteArray {
        val w = bitmap.width
        val h = bitmap.height
        val px = IntArray(w * h)
        bitmap.getPixels(px, 0, w, 0, 0, w, h)
        val plane = w * h
        val out = ByteArray(3 * plane)
        for (i in 0 until plane) {
            val c = px[i]
            out[i] = ((c shr 16) and 0xFF).toByte()
            out[plane + i] = ((c shr 8) and 0xFF).toByte()
            out[2 * plane + i] = (c and 0xFF).toByte()
        }
        return out
    }

    /** Converts planar RGB (CHW U8) back into an ARGB bitmap. */
    fun chwToBitmap(data: ByteArray, w: Int, h: Int): Bitmap {
        val plane = w * h
        val px = IntArray(plane)
        for (i in 0 until plane) {
            val r = data[i].toInt() and 0xFF
            val g = data[plane + i].toInt() and 0xFF
            val b = data[2 * plane + i].toInt() and 0xFF
            px[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bmp.setPixels(px, 0, w, 0, 0, w, h)
        return bmp
    }

    /** Decodes a content URI and scales it down so the longest side is at most [maxDim]. */
    fun loadScaled(context: Context, uri: Uri, maxDim: Int = 1024): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, bounds)
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / sample > maxDim || bounds.outHeight / sample > maxDim) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val raw = context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, opts)
        } ?: return null
        val scale = minOf(1f, maxDim.toFloat() / maxOf(raw.width, raw.height))
        return if (scale < 1f) {
            Bitmap.createScaledBitmap(
                raw,
                (raw.width * scale).toInt().coerceAtLeast(1),
                (raw.height * scale).toInt().coerceAtLeast(1),
                true
            )
        } else raw
    }

    fun savePng(
        context: Context,
        bitmap: Bitmap,
        name: String,
        relativePath: String = "Pictures/TensorFlow"
    ): String? {
        return try {
            // Restrict MediaStore relative path to a safe Pictures/... subfolder.
            val safePath = relativePath.trim()
                .split('/')
                .filter { it.isNotBlank() && it != "." && it != ".." }
                .take(4)
                .joinToString("/")
                .let { if (it.startsWith("Pictures/") || it.startsWith("DCIM/")) it else "Pictures/$it" }
                .ifEmpty { "Pictures/TensorFlow" }
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, name)
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Images.Media.RELATIVE_PATH, safePath)
                }
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: return null
            resolver.openOutputStream(uri)?.use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            uri.toString()
        } catch (t: Throwable) {
            null
        }
    }

    private val modelExtensions = setOf("gguf", "safetensors", "ckpt", "pt", "pth")

    /**
     * Resolves a SAF tree URI (ACTION_OPEN_DOCUMENT_TREE) to a real filesystem path
     * so native code can open the files directly. Works for primary shared storage
     * ("primary:Download/Models") and raw paths ("raw:/storage/emulated/0/...").
     */
    fun treeUriToPath(context: Context, uri: Uri): String? {
        return try {
            val docId = DocumentsContract.getTreeDocumentId(uri)
            val path = when {
                docId.startsWith("raw:") -> docId.removePrefix("raw:")
                docId.startsWith("primary:") ->
                    "/storage/emulated/0/" + docId.removePrefix("primary:").trimStart('/')
                else -> return null
            }
            val dir = File(path)
            if (dir.isDirectory) dir.absolutePath else null
        } catch (_: Throwable) {
            null
        }
    }

    /** Lists candidate model / LoRA / upscaler files in a directory. */
    fun listModelFiles(dir: File): List<File> {
        val files = try {
            dir.listFiles()
        } catch (t: Throwable) {
            null
        } ?: return emptyList()
        return files.filter { f ->
            f.isFile && f.length() > 1024 * 1024 &&
                f.extension.lowercase() in modelExtensions
        }.sortedBy { it.name.lowercase() }
    }
}
