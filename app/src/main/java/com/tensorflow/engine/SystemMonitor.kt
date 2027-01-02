package com.tensorflow.engine

import java.io.File

data class MemorySnapshot(
    val ramTotalKb: Long,
    val ramAvailKb: Long,
    val swapTotalKb: Long,
    val swapUsedKb: Long,
    val zramPresent: Boolean,
    val zramSizeKb: Long,
    val zramUsedKb: Long,
    val rootAvailable: Boolean,
    val loadAvg: String = "unavailable",
    val processRssKb: Long = 0L,
    val cpuTempC: Float? = null,
    val gpuInfo: String = "unavailable"
) {
    val ramUsedKb: Long get() = (ramTotalKb - ramAvailKb).coerceAtLeast(0)

    fun gb(kb: Long): Double = kb / 1_000_000.0

    fun ramText(): String =
        "RAM  %.2f GB total · %.2f GB used · %.2f GB available".format(
            gb(ramTotalKb), gb(ramUsedKb), gb(ramAvailKb)
        )

    fun swapText(): String =
        if (swapTotalKb > 0)
            "Swap %.2f GB total · %.2f GB used".format(gb(swapTotalKb), gb(swapUsedKb))
        else
            "Swap not present"

    fun zramText(): String =
        if (zramPresent)
            "zRAM %.2f GB total · %.2f GB used".format(gb(zramSizeKb), gb(zramUsedKb))
        else
            "zRAM not detected"

    fun rootText(): String =
        if (rootAvailable) "Root: su binary present (commands may work)" else "Root: not available"

    fun cpuText(): String =
        if (loadAvg == "unavailable") "CPU utilization: unavailable" else "CPU load average (1/5/15m): $loadAvg"

    fun processText(): String =
        if (processRssKb > 0) "App process RSS: %.1f MB".format(processRssKb / 1024.0)
        else "App process RSS: unavailable"

    fun tempText(): String =
        cpuTempC?.let { "Thermal zone: %.1f °C (device-reported, approximate)".format(it) }
            ?: "Temperature: unavailable on this device"

    fun gpuText(): String = "GPU: $gpuInfo"
}

/**
 * Extremely lightweight system resource monitoring: a handful of small procfs
 * reads per snapshot, taken only while the monitor section is visible.
 */
object SystemMonitor {

    fun snapshot(): MemorySnapshot {
        val mem = parseMeminfo()
        val swapTotal = mem["SwapTotal"] ?: 0L
        val swapFree = mem["SwapFree"] ?: 0L
        var zramPresent = false
        var zramSize = 0L
        var zramUsed = 0L

        // /proc/swaps lists active swap areas; zram0 appears as /dev/block/zram0.
        try {
            File("/proc/swaps").useLines { lines ->
                lines.drop(1).forEach { line ->
                    val cols = line.trim().split(Regex("\\s+"))
                    if (cols.size >= 4 && cols[0].contains("zram")) {
                        zramPresent = true
                        zramSize = cols[2].toLongOrNull() ?: 0L
                        zramUsed = cols[3].toLongOrNull() ?: 0L
                    }
                }
            }
        } catch (_: Throwable) {
        }
        if (!zramPresent) {
            // Fallback: sysfs (bytes -> kB).
            val disksize = readLongFile("/sys/block/zram0/disksize")
            if (disksize != null && disksize > 0) {
                zramPresent = true
                zramSize = disksize / 1024
                val mm = readLongFile("/sys/block/zram0/mm_stat")
                zramUsed = (mm ?: 0L) / 1024
            }
        }

        return MemorySnapshot(
            ramTotalKb = mem["MemTotal"] ?: 0L,
            ramAvailKb = mem["MemAvailable"] ?: mem["MemFree"] ?: 0L,
            swapTotalKb = swapTotal,
            swapUsedKb = (swapTotal - swapFree).coerceAtLeast(0),
            zramPresent = zramPresent,
            zramSizeKb = zramSize,
            zramUsedKb = zramUsed,
            rootAvailable = rootAvailable(),
            loadAvg = readLoadAvg(),
            processRssKb = readProcessRssKb(),
            cpuTempC = readCpuTempC(),
            gpuInfo = readGpuInfo()
        )
    }

    private fun readLoadAvg(): String = try {
        File("/proc/loadavg").readText().trim().split(Regex("\\s+")).take(3).joinToString(" / ")
    } catch (_: Throwable) {
        "unavailable"
    }

    private fun readProcessRssKb(): Long = try {
        File("/proc/self/status").useLines { lines ->
            lines.firstOrNull { it.startsWith("VmRSS:") }
                ?.substringAfter(':')?.trim()?.split(Regex("\\s+"))?.firstOrNull()
                ?.toLongOrNull() ?: 0L
        }
    } catch (_: Throwable) {
        0L
    }

    /**
     * Best-effort thermal-zone reading. Kernel thermal zones report millidegrees C,
     * deci-degrees or plain degrees depending on the driver; accept only plausible
     * Celsius values (0..120) and return the hottest cpu/soc zone rather than
     * blindly dividing every value by 1000 (which produced 400+ °C nonsense).
     * Returns null when no trustworthy sensor is exposed; callers show "Unavailable".
     */
    private fun readCpuTempC(): Float? {
        val dir = File("/sys/class/thermal")
        val zones = try { dir.listFiles()?.filter { it.name.startsWith("thermal_zone") } } catch (_: Throwable) { null }
            ?: return null
        var hottest: Float? = null
        for (zone in zones.sortedBy { it.name }) {
            val type = readTextFile(File(zone, "type"))?.trim().orEmpty()
            if (!type.contains("cpu", ignoreCase = true) && !type.contains("soc", ignoreCase = true)) continue
            val raw = readLongFile(File(zone, "temp").absolutePath) ?: continue
            val celsius = when {
                raw >= 2_000L -> raw / 1000f     // millidegrees (e.g. 45000 -> 45.0)
                raw in 200L..1_999L -> raw / 10f // deci-degrees (e.g. 453 -> 45.3)
                raw in 0L..120L -> raw.toFloat() // plain degrees
                else -> continue
            }
            if (celsius !in 0f..120f) continue
            if (hottest == null || celsius > hottest!!) hottest = celsius
        }
        return hottest
    }

    private fun readGpuInfo(): String {
        val paths = listOf("/sys/class/kgsl/kgsl-3d0/gpu_model", "/sys/class/drm/card0/device/vendor")
        for (p in paths) {
            val v = readTextFile(File(p))?.trim()
            if (!v.isNullOrBlank()) return v.take(60)
        }
        return "unavailable (no reliable sysfs node)"
    }

    private fun readTextFile(f: File): String? = try {
        if (f.exists()) f.readText() else null
    } catch (_: Throwable) {
        null
    }

    private fun parseMeminfo(): Map<String, Long> {
        val out = HashMap<String, Long>()
        try {
            File("/proc/meminfo").useLines { lines ->
                for (line in lines) {
                    val idx = line.indexOf(':')
                    if (idx <= 0) continue
                    val key = line.substring(0, idx).trim()
                    val value = line.substring(idx + 1).trim()
                        .split(Regex("\\s+")).firstOrNull() ?: continue
                    value.toLongOrNull()?.let { out[key] = it }
                }
            }
        } catch (_: Throwable) {
        }
        return out
    }

    private fun readLongFile(path: String): Long? =
        try {
            File(path).readText().trim().toLongOrNull()
        } catch (_: Throwable) {
            null
        }

    private fun rootAvailable(): Boolean {
        val paths = listOf(
            "/system/bin/su", "/system/xbin/su", "/system/sbin/su",
            "/sbin/su", "/su/bin/su", "/magisk/.core/bin/su", "/debug_ramdisk/su"
        )
        return paths.any { File(it).exists() }
    }
}
