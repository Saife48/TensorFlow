package com.saife48.tensordiff.engine

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.max

enum class LogLevel(val label: String, val priority: Int) {
    DEBUG("D", 0),
    INFO("I", 1),
    WARN("W", 2),
    ERROR("E", 3);

    companion object {
        fun fromNative(level: Int): LogLevel = when (level) {
            0 -> DEBUG   // SD_LOG_DEBUG
            1 -> DEBUG   // SD_LOG_VERBOSE
            2 -> INFO    // SD_LOG_INFO
            3 -> WARN    // SD_LOG_WARN
            4 -> ERROR   // SD_LOG_ERROR
            else -> INFO
        }
    }
}

data class LogEntry(
    val timeMs: Long,
    val level: LogLevel,
    val tag: String,
    val message: String
) {
    fun format(): String {
        val ts = SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(Date(timeMs))
        return "$ts ${level.label}/$tag: $message"
    }
}

/**
 * Thread-safe in-memory log ring buffer (last [MAX_LINES]) plus crash persistence.
 *
 * Native C++/JNI logs arrive via [nativeLog] (called from JNI). Kotlin code logs via [i]/[w]/[e].
 * The last crash/error is persisted to app-private storage so it survives process death.
 */
object LogStore {
    private const val MAX_LINES = 500
    private const val LOG_FILE = "logs/last_run.log"
    private const val CRASH_FILE = "logs/last_crash.txt"

    private val lock = Any()
    private val entries = ArrayList<LogEntry>(MAX_LINES)
    private val listeners = CopyOnWriteArrayList<() -> Unit>()

    @Volatile private var appContext: Context? = null
    @Volatile private var installedHandler = false
    @Volatile private var lastCrashText: String? = null

    fun init(context: Context) {
        val app = context.applicationContext
        appContext = app
        ensureDir(app)
        loadLastCrash(app)
        installCrashHandler(app)
    }

    fun add(level: LogLevel, tag: String, message: String) {
        val entry = LogEntry(System.currentTimeMillis(), level, tag, message.trimEnd())
        synchronized(lock) {
            entries.add(entry)
            val overflow = entries.size - MAX_LINES
            if (overflow > 0) {
                entries.subList(0, overflow).clear()
            }
        }
        // Persist errors/crashes immediately; also mirror to rolling log.
        if (level == LogLevel.ERROR) {
            persistCrashLine(entry)
        }
        appendRolling(entry)
        notifyListeners()
    }

    fun d(tag: String, msg: String) = add(LogLevel.DEBUG, tag, msg)
    fun i(tag: String, msg: String) = add(LogLevel.INFO, tag, msg)
    fun w(tag: String, msg: String) = add(LogLevel.WARN, tag, msg)
    fun e(tag: String, msg: String) = add(LogLevel.ERROR, tag, msg)

    /**
     * Called from JNI (native thread). Keep it tiny and safe.
     * level: 0=DEBUG 1=VERBOSE 2=INFO 3=WARN 4=ERROR (sd_log_level_t)
     */
    @JvmStatic
    fun nativeLog(level: Int, message: String) {
        add(LogLevel.fromNative(level), "native", message)
    }

    fun snapshot(): List<LogEntry> = synchronized(lock) { ArrayList(entries) }

    fun clear() {
        synchronized(lock) { entries.clear() }
        val app = appContext
        if (app != null) {
            try { File(app.filesDir, LOG_FILE).delete() } catch (_: Throwable) {}
        }
        notifyListeners()
    }

    fun addListener(listener: () -> Unit) { listeners.add(listener) }
    fun removeListener(listener: () -> Unit) { listeners.remove(listener) }

    private fun notifyListeners() {
        for (l in listeners) {
            try { l() } catch (_: Throwable) {}
        }
    }

    fun getLastCrashText(): String? = lastCrashText

    fun clearLastCrash() {
        lastCrashText = null
        val app = appContext ?: return
        try { File(app.filesDir, CRASH_FILE).delete() } catch (_: Throwable) {}
    }

    fun buildCopyText(settingsSummary: String): String {
        val sb = StringBuilder()
        sb.appendLine("=== TensorFlow debug log ===")
        sb.appendLine("time: ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.US).format(Date())}")
        sb.appendLine("device: ${Build.MANUFACTURER} ${Build.MODEL} (SDK ${Build.VERSION.SDK_INT}, ${Build.SUPPORTED_ABIS.joinToString()})")
        sb.appendLine()
        sb.appendLine("=== Settings ===")
        sb.appendLine(settingsSummary.trim())
        sb.appendLine()
        val crash = lastCrashText
        if (!crash.isNullOrBlank()) {
            sb.appendLine("=== Last crash (previous run) ===")
            sb.appendLine(crash.trim())
            sb.appendLine()
        }
        sb.appendLine("=== Log (${snapshot().size} lines) ===")
        for (e in snapshot()) {
            sb.appendLine(e.format())
        }
        return sb.toString()
    }

    fun copyToClipboard(context: Context, settingsSummary: String): Boolean {
        return try {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("TensorFlow logs", buildCopyText(settingsSummary)))
            true
        } catch (_: Throwable) {
            false
        }
    }

    private fun ensureDir(app: Context) {
        try { File(app.filesDir, "logs").mkdirs() } catch (_: Throwable) {}
    }

    private fun loadLastCrash(app: Context) {
        try {
            val f = File(app.filesDir, CRASH_FILE)
            if (f.exists()) {
                val text = f.readText().trim()
                if (text.isNotEmpty()) {
                    lastCrashText = text
                    // Surface it in the in-memory log so the viewer shows it immediately.
                    synchronized(lock) {
                        entries.add(0, LogEntry(f.lastModified(), LogLevel.ERROR, "crash", "Previous crash detected:\n$text"))
                        val overflow = entries.size - MAX_LINES
                        if (overflow > 0) entries.subList(0, overflow).clear()
                    }
                }
            }
        } catch (_: Throwable) {
        }
    }

    private fun persistCrashLine(entry: LogEntry) {
        val app = appContext ?: return
        synchronized(lock) {
            try {
                ensureDir(app)
                val f = File(app.filesDir, CRASH_FILE)
                // Keep a small crash file: last error line + context.
                val existing = if (f.exists()) f.readText() else ""
                val block = entry.format()
                val combined = (existing + "\n" + block).trim()
                // cap to ~16KB
                val capped = if (combined.length > 16000) combined.takeLast(16000) else combined
                f.writeText(capped)
                lastCrashText = capped
            } catch (_: Throwable) {
            }
        }
    }

    private fun appendRolling(entry: LogEntry) {
        val app = appContext ?: return
        synchronized(lock) {
            try {
                ensureDir(app)
                val f = File(app.filesDir, LOG_FILE)
                // Simple rolling: if too big, trim to tail.
                if (f.exists() && f.length() > 256_000) {
                    val tail = f.readText().takeLast(96_000)
                    f.writeText(tail)
                }
                f.appendText(entry.format() + "\n")
            } catch (_: Throwable) {
            }
        }
    }

    private fun installCrashHandler(app: Context) {
        if (installedHandler) return
        synchronized(this) {
            if (installedHandler) return
            val previous = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
                try {
                    val sw = StringWriter()
                    throwable.printStackTrace(PrintWriter(sw))
                    val text = "Uncaught ${throwable.javaClass.name} on thread '${thread.name}': ${throwable.message}\n$sw"
                    val entry = LogEntry(System.currentTimeMillis(), LogLevel.ERROR, "crash", text)
                    // write synchronously to crash file
                    ensureDir(app)
                    val f = File(app.filesDir, CRASH_FILE)
                    val capped = if (text.length > 32000) text.takeLast(32000) else text
                    f.writeText(entry.format() + "\n" + capped)
                    lastCrashText = capped
                    try { File(app.filesDir, LOG_FILE).appendText(entry.format() + "\n") } catch (_: Throwable) {}
                } catch (_: Throwable) {
                } finally {
                    previous?.uncaughtException(thread, throwable)
                }
            }
            installedHandler = true
        }
    }
}
