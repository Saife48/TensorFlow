package com.saife48.tensordiff.engine

enum class Backend(val label: String, val devicePrefix: String) {
    VULKAN("Vulkan", "Vulkan"),
    OPENCL("OpenCL", "OpenCL"),
    CPU("CPU", "CPU");

    /**
     * Resolves the backend assignment string passed to stable-diffusion.cpp.
     * Falls back to CPU when the requested device is not present in the device list.
     */
    fun resolve(devicesText: String): String {
        if (this == CPU) return "cpu"
        val match = devicesText.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .map { it.substringBefore('\t').trim() }
            .firstOrNull { it.startsWith(devicePrefix, ignoreCase = true) }
        return match ?: "cpu"
    }

    fun isAvailable(devicesText: String): Boolean =
        this == CPU || resolve(devicesText).startsWith(devicePrefix, ignoreCase = true)
}
