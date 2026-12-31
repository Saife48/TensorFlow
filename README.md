# TensorFlow (com.saife48.tensordiff)

An Android app that runs local diffusion models on-device using
[stable-diffusion.cpp](https://github.com/leejet/stable-diffusion.cpp).
Built with Kotlin + Jetpack Compose, no Flutter, targeting **arm64-v8a**
(compiled for ARMv8.4-A + NEON + dotprod/fp16, tuned for the Pixel 7 Pro's
Tensor G2 / Mali-G710).

> Versioned releases (with APKs and notes) are published on the
> [Releases](https://github.com/Saife48/TensorFlow/releases) page.
> The APK filename and in-app version are kept in sync (e.g. `TensorFlow-v1.1.0.apk`).
> In-place updates preserve app data, history and presets because the package/signing
> identity stays the same.

## Features

- **Core engine**: stable-diffusion.cpp integrated through a C++/JNI bridge
  (`app/src/main/cpp/sd_jni.cpp`) compiled with `-O3` and ARMv8.4-A/NEON flags.
- **GPU + CPU backends**: Vulkan and OpenCL backends compiled in, plus CPU.
  A runtime toggle in the app switches between **Vulkan / OpenCL / CPU**
  (the context is recreated with the chosen ggml device).
- **Local models** from `/sdcard/Download`: `.gguf` and `.safetensors`
  (diffusion models, optional separate VAE, LoRAs).
- **Text-to-Image** with prompt, **negative prompt**, size, steps, CFG,
  seed, sampler and scheduler.
- **Image-to-Image** with a picked image and denoise strength, plus one-tap
  "use image size for output".
- **Inpainting**: paint a mask over the init image (brush size, undo, clear,
  invert). Painted areas are regenerated via sd.cpp's native `mask_image`.
- **LoRA loading** with per-LoRA weight and on/off.
- **Real-ESRGAN upscaling** with a local upscaler model and tile size control.
- **Preview toggle**: hide the on-screen preview without interrupting generation.
- **Generation history**: saved PNGs + full metadata in app-private storage
  (survives in-place updates), with reuse/delete.
- **Custom presets** (save/apply/edit) and **per-model profiles**.
- **Setting help** ("?" icons) explaining each setting.
- **System resource monitor** (RAM / zRAM / swap / root availability) from procfs.
- **Background generation** via a foreground service + wake lock (progress notification).
- **Optional feature toggles** in Settings — every new feature can be turned on/off.

## Project layout

```
app/src/main/cpp/CMakeLists.txt   builds stable-diffusion.cpp + JNI library
app/src/main/cpp/sd_jni.cpp       JNI bridge to the stable-diffusion C API
app/src/main/java/.../engine/     NativeSD, Backend, ImageUtils, GenResult
app/src/main/java/.../ui/         Compose UI
scripts/fetch_sd.sh               fetches sd.cpp + ggml + OpenCL stub
.github/workflows/build.yml       CI: builds app-debug.apk on every push
```

## Build locally

Prerequisites: Android SDK (platform 35, build-tools 35), NDK `27.2.12479018`,
CMake `3.22.1`, JDK 17.

```bash
bash scripts/fetch_sd.sh           # downloads third_party/ stable-diffusion.cpp, ggml, OpenCL headers
./gradlew :app:assembleDebug
```

The APK ends up at `app/build/outputs/apk/debug/TensorFlow-v1.1.1.apk` (name tracks the version).

## CI

Every push to `main` runs `.github/workflows/build.yml` (Ubuntu, JDK 17, Android NDK),
builds the APK and uploads it as the `TensorFlow-APK` artifact. Tag pushes (`v*`) and manual
dispatch also publish a GitHub Release with the APK attached and versioned notes from `docs/releases/`.

## Using the app

1. Put model files (`.gguf` / `.safetensors`) in `/sdcard/Download`.
2. Open the app, tap **Grant storage access** (All files access) and
   **Refresh file list**, then pick a model.
3. Choose the backend: **Vulkan** (recommended on Mali-G710), **OpenCL**
   (experimental on Mali) or **CPU** as a fallback if the GPU driver misbehaves.
4. Enter a prompt / negative prompt, optionally pick an initial image, LoRAs
   and a Real-ESRGAN upscaler model, then tap **Generate**.
5. Use **Save PNG** to write results to `Pictures/TensorFlow`.
