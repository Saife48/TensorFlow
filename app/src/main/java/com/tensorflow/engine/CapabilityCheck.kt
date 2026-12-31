package com.tensorflow.engine

import java.io.File

data class CapabilityReport(
    val format: String,
    val architectureHint: String,
    val backendAvailable: Boolean,
    val warnings: List<String>,
    val requiredFiles: List<String>
)

/**
 * Conservative, real capability detection based on file accessibility, extension,
 * naming hints and the backend device list returned by stable-diffusion.cpp.
 * It never claims a capability the native engine has not reported.
 */
object CapabilityCheck {
    fun inspect(
        modelPath: String,
        diffusionModelPath: String,
        clipLPath: String,
        clipGPath: String,
        t5xxlPath: String,
        vaePath: String,
        backend: Backend,
        devicesText: String,
        loras: List<LoraSelection>
    ): CapabilityReport {
        val warnings = ArrayList<String>()
        val split = modelPath.isBlank() && diffusionModelPath.isNotBlank()
        val primary = if (split) diffusionModelPath else modelPath
        val f = File(primary)
        val ext = f.extension.lowercase()
        val format = if (ext in setOf("gguf", "safetensors", "ckpt", "pt", "pth")) ext.uppercase() else "unknown"
        val name = f.name.lowercase()
        val arch = when {
            "flux" in name -> "Flux (name hint)"
            "sdxl" in name || "xl" in name -> "SDXL (name hint)"
            "sd3" in name -> "SD3 (name hint)"
            "lcm" in name -> "LCM / distilled (name hint)"
            "sd2" in name || "2.1" in name -> "SD 2.x (name hint)"
            else -> "Unidentified (architecture is not probed by the app)"
        }

        if (primary.isBlank()) warnings.add("No diffusion model path selected.")
        else if (!f.isFile) warnings.add("Model file is not accessible at the entered path.")
        else if (f.length() < 1024L * 1024) warnings.add("Model file is unusually small (<1 MB); it may be incomplete.")
        if (format == "unknown" && primary.isNotBlank()) warnings.add("Unsupported model extension '.$ext'.")

        if (!backend.isAvailable(devicesText)) {
            warnings.add("${backend.label} backend was not reported by the native engine; CPU fallback will be used.")
        }
        if (split) {
            warnings.add("Split-component model: text encoder paths must match the model architecture.")
            if (clipLPath.isBlank() && t5xxlPath.isBlank() && clipGPath.isBlank()) {
                warnings.add("No text encoder component path set; load will likely fail.")
            }
        }
        if ("flux" in name && t5xxlPath.isBlank() && modelPath.isBlank()) {
            warnings.add("Flux split models typically require a T5-XXL encoder path.")
        }
        if ("sdxl" in name && clipLPath.isBlank() && clipGPath.isBlank() && modelPath.isBlank()) {
            warnings.add("SDXL split models typically require CLIP-L and CLIP-G encoder paths.")
        }
        if (vaePath.isNotBlank() && !File(vaePath).isFile) {
            warnings.add("Custom VAE file is not accessible.")
        }
        loras.filter { it.enabled }.forEach { l ->
            if (!File(l.path).isFile) warnings.add("LoRA not accessible: ${l.path.substringAfterLast('/')}")
        }
        val required = buildList {
            add(if (split) diffusionModelPath else modelPath)
            if (split) {
                if (clipLPath.isNotBlank()) add(clipLPath)
                if (clipGPath.isNotBlank()) add(clipGPath)
                if (t5xxlPath.isNotBlank()) add(t5xxlPath)
            }
            if (vaePath.isNotBlank()) add(vaePath)
        }.filter { it.isNotBlank() }

        return CapabilityReport(
            format = format,
            architectureHint = arch,
            backendAvailable = backend.isAvailable(devicesText),
            warnings = warnings,
            requiredFiles = required
        )
    }
}
