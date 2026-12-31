package com.saife48.tensordiff.engine

import java.io.File

data class MemorySnapshot(
    val ramTotalKb: Long,
    val ramAvailKb: Long,
    val swapTotalKb: Long,
    val swapUsedKb: Long,
    val zramPresent: Boolean,
    val zramSizeKb: Long,
    val zramUsedKb: Long,
    val rootAvailable: Boolean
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
            rootAvailable = rootAvailable()
        )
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
