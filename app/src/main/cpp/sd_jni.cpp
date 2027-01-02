// JNI bridge between Kotlin (com.tensorflow) and stable-diffusion.cpp.
//
// The backend ("Vulkan0" / "OpenCL0" / "cpu") is chosen at context creation
// time, so the Java layer can rebuild the context whenever the user switches
// the compute backend.

#include <jni.h>
#include <android/log.h>

#include <cstring>
#include <cstdint>
#include <string>
#include <vector>
#include <signal.h>
#include <ucontext.h>
#include <unistd.h>
#include <fcntl.h>

#include "stable-diffusion.h"

#define TAG "TensorDiff"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)

static JavaVM* g_vm = nullptr;
static jclass g_logStoreClass = nullptr;
static jmethodID g_logStoreNativeLog = nullptr;
static char g_crashFilePath[1024] = {0};

static void write_str(int fd, const char* s) {
    if (!s) return;
    size_t n = 0; while (s[n]) n++;
    if (n > 0) write(fd, s, n);
}

static void write_int(int fd, int s) {
    char tmp[16]; int t = 0;
    if (s == 0) { tmp[t++] = '0'; }
    else {
        unsigned int u = (s < 0) ? (unsigned int)(-s) : (unsigned int)s;
        if (s < 0) write_str(fd, "-");
        while (u > 0 && t < 15) { tmp[t++] = char('0' + (u % 10)); u /= 10; }
    }
    while (t > 0) { char c = tmp[--t]; write(fd, &c, 1); }
}

static void write_hex(int fd, uintptr_t v) {
    const char* hex = "0123456789abcdef";
    char buf[2 + sizeof(uintptr_t) * 2 + 1];
    size_t n = 0;
    buf[n++] = '0'; buf[n++] = 'x';
    for (int shift = (int)(sizeof(uintptr_t) * 8 - 4); shift >= 0; shift -= 4) {
        buf[n++] = hex[(v >> shift) & 0xF];
    }
    write(fd, buf, n);
}

static void crash_signal_handler(int sig, siginfo_t* info, void* uctx) {
    if (g_crashFilePath[0] != '\0') {
        int fd = open(g_crashFilePath, O_WRONLY | O_CREAT | O_APPEND, 0600);
        if (fd >= 0) {
            write_str(fd, "FATAL: native signal ");
            write_int(fd, sig);
            if (info) {
                write_str(fd, " code=");
                write_int(fd, info->si_code);
                write_str(fd, " addr=");
                write_hex(fd, (uintptr_t) info->si_addr);
            }
            if (uctx) {
                auto* uc = static_cast<ucontext_t*>(uctx);
                write_str(fd, " pc=");
                write_hex(fd, (uintptr_t) uc->uc_mcontext.pc);
            }
            write_str(fd, "\nNative crash captured. Reopen the app and tap Logs to see last native errors.\n");
            close(fd);
        }
    }
    // Restore default and re-raise so the system handles it normally.
    signal(sig, SIG_DFL);
    raise(sig);
}

static void install_crash_handlers() {
    struct sigaction sa;
    memset(&sa, 0, sizeof(sa));
    sa.sa_sigaction = crash_signal_handler;
    sigemptyset(&sa.sa_mask);
    sa.sa_flags = SA_SIGINFO | SA_RESETHAND;
    sigaction(SIGSEGV, &sa, nullptr);
    sigaction(SIGABRT, &sa, nullptr);
    sigaction(SIGFPE, &sa, nullptr);
    sigaction(SIGILL, &sa, nullptr);
    sigaction(SIGBUS, &sa, nullptr);
}

static JNIEnv* getEnvForCurrentThread(bool* didAttach) {
    *didAttach = false;
    if (!g_vm) return nullptr;
    JNIEnv* env = nullptr;
    if (g_vm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6) == JNI_OK) {
        return env;
    }
    // Native callback threads (ggml/Vulkan workers) are not JVM-attached.
    if (g_vm->AttachCurrentThread(&env, nullptr) == JNI_OK) {
        *didAttach = true;
        return env;
    }
    return nullptr;
}

// ---------------------------------------------------------------------------
// Logging
// ---------------------------------------------------------------------------
static void log_cb(enum sd_log_level_t level, const char* text, void* /*data*/) {
    if (!text) return;
    // Strip trailing newlines printed by ggml/sd.cpp.
    size_t len = strlen(text);
    while (len > 0 && (text[len - 1] == '\n' || text[len - 1] == '\r')) len--;
    if (len == 0) return;
    int prio = ANDROID_LOG_INFO;
    switch (level) {
        case SD_LOG_DEBUG:   prio = ANDROID_LOG_DEBUG; break;
        case SD_LOG_VERBOSE: prio = ANDROID_LOG_VERBOSE; break;
        case SD_LOG_INFO:    prio = ANDROID_LOG_INFO; break;
        case SD_LOG_WARN:    prio = ANDROID_LOG_WARN; break;
        case SD_LOG_ERROR:   prio = ANDROID_LOG_ERROR; break;
    }
    __android_log_print(prio, TAG, "sd: %.*s", (int) len, text);

    // Mirror into the in-app log buffer (best-effort; never crash).
    if (g_vm && g_logStoreClass && g_logStoreNativeLog) {
        bool didAttach = false;
        JNIEnv* env = getEnvForCurrentThread(&didAttach);
        if (env) {
            jstring jmsg = env->NewStringUTF(std::string(text, len).c_str());
            if (jmsg) {
                env->CallStaticVoidMethod(g_logStoreClass, g_logStoreNativeLog, (jint) level, jmsg);
                env->DeleteLocalRef(jmsg);
            }
            if (env->ExceptionCheck()) {
                env->ExceptionClear();
            }
            // Do not detach: ggml may reuse the thread and reattaching is costly.
            (void) didAttach;
        }
    }
}

extern "C" JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM* vm, void* /*reserved*/) {
    g_vm = vm;
    JNIEnv* env = nullptr;
    if (vm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6) == JNI_OK && env) {
        jclass cls = env->FindClass("com/tensorflow/engine/LogStore");
        if (cls) {
            g_logStoreClass = reinterpret_cast<jclass>(env->NewGlobalRef(cls));
            g_logStoreNativeLog = env->GetStaticMethodID(cls, "nativeLog", "(ILjava/lang/String;)V");
            env->DeleteLocalRef(cls);
            if (env->ExceptionCheck()) env->ExceptionClear();
        } else if (env->ExceptionCheck()) {
            env->ExceptionClear();
        }
    }
    sd_set_log_callback(log_cb, nullptr, false);
    install_crash_handlers();
    return JNI_VERSION_1_6;
}

static std::string jstring_to_std(JNIEnv* env, jstring s);

extern "C" JNIEXPORT void JNICALL
Java_com_tensorflow_engine_NativeSD_nativeSetCrashFilePath(
        JNIEnv* env, jobject /*thiz*/, jstring jPath) {
    const std::string path = jstring_to_std(env, jPath);
    memset(g_crashFilePath, 0, sizeof(g_crashFilePath));
    strncpy(g_crashFilePath, path.c_str(), sizeof(g_crashFilePath) - 1);
}

// ---------------------------------------------------------------------------
// Helpers
// ---------------------------------------------------------------------------
static const char* last_error() {
    const char* e = sd_get_last_error();
    return (e && *e) ? e : "stable-diffusion.cpp returned an error";
}

static void throw_runtime(JNIEnv* env, const char* msg) {
    jclass cls = env->FindClass("java/lang/RuntimeException");
    if (cls) {
        env->ThrowNew(cls, msg ? msg : "unknown error");
        env->DeleteLocalRef(cls);
    }
}

struct ProgressSink {
    jobject listener = nullptr;
    jmethodID onProgress = nullptr;

    void init(JNIEnv* env, jobject l) {
        release(env);
        if (!l) return;
        listener = env->NewGlobalRef(l);
        jclass cls = env->GetObjectClass(l);
        onProgress = cls ? env->GetMethodID(cls, "onProgress", "(Ljava/lang/String;JJ)V") : nullptr;
        if (cls) env->DeleteLocalRef(cls);
        if (!onProgress) {
            env->ExceptionClear();
            release(env);
        }
    }

    void release(JNIEnv* env) {
        if (listener) {
            env->DeleteGlobalRef(listener);
            listener = nullptr;
        }
        onProgress = nullptr;
    }
};

static void progress_cb(const sd_generation_progress_t* progress, void* userdata) {
    auto* sink = static_cast<ProgressSink*>(userdata);
    if (!sink || !sink->listener || !sink->onProgress || !g_vm || !progress) return;

    JNIEnv* env = nullptr;
    bool attached = false;
    if (g_vm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6) != JNI_OK) {
        if (g_vm->AttachCurrentThread(&env, nullptr) != JNI_OK) return;
        attached = true;
    }
    jstring stage = env->NewStringUTF(progress->stage ? progress->stage : "");
    env->CallVoidMethod(sink->listener, sink->onProgress, stage,
                        (jlong) progress->completed, (jlong) progress->total);
    env->DeleteLocalRef(stage);
    if (env->ExceptionCheck()) env->ExceptionClear();
    if (attached) g_vm->DetachCurrentThread();
}

struct SDContext {
    sd_ctx_t* ctx = nullptr;
    ProgressSink progress;
};

// sd.cpp U8 image tensors have shape [3,W,H] but store packed interleaved RGB bytes
// (row stride W*3), so the Java byte array is passed through without channel transposition.
static sd_tensor_t* rgb_tensor_from_java(JNIEnv* env, jbyteArray arr, int w, int h) {
    if (!arr || w <= 0 || h <= 0) return nullptr;
    const size_t bytes = (size_t) 3 * (size_t) w * (size_t) h;
    if ((size_t) env->GetArrayLength(arr) != bytes) return nullptr;
    std::vector<uint8_t> data(bytes);
    env->GetByteArrayRegion(arr, 0, (jsize) bytes, reinterpret_cast<jbyte*>(data.data()));
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
        return nullptr;
    }
    const int64_t shape[3] = {3, (int64_t) w, (int64_t) h};
    return sd_tensor_create(SD_TENSOR_U8, 3, shape, data.data(), bytes);
}

// Wraps the first image of a result (U8 [3,W,H] packed RGB) into a GenResult.
static jobject result_to_java(JNIEnv* env, sd_result_t* result) {
    if (!result) return nullptr;
    if (sd_result_get_kind(result) != SD_RESULT_IMAGE) {
        throw_runtime(env, "Result did not contain an image");
        return nullptr;
    }
    if (sd_result_get_image_count(result) < 1) {
        throw_runtime(env, "No image produced");
        return nullptr;
    }
    const sd_tensor_t* img = sd_result_get_image(result, 0);
    if (!img || sd_tensor_rank(img) < 3) {
        throw_runtime(env, "Generated image tensor is malformed");
        return nullptr;
    }
    const jint w = (jint) sd_tensor_dim(img, 1);
    const jint h = (jint) sd_tensor_dim(img, 2);
    const size_t bytes = (size_t) 3 * (size_t) w * (size_t) h;
    if (sd_tensor_byte_size(img) < bytes) {
        throw_runtime(env, "Generated image tensor is too small");
        return nullptr;
    }
    jbyteArray arr = env->NewByteArray((jsize) bytes);
    if (!arr) return nullptr;
    env->SetByteArrayRegion(arr, 0, (jsize) bytes,
                            reinterpret_cast<const jbyte*>(sd_tensor_data(img)));
    jclass cls = env->FindClass("com/tensorflow/engine/GenResult");
    if (!cls) return nullptr;
    jmethodID ctor = env->GetMethodID(cls, "<init>", "(II[B)V");
    if (!ctor) return nullptr;
    jobject out = env->NewObject(cls, ctor, w, h, arr);
    env->DeleteLocalRef(arr);
    env->DeleteLocalRef(cls);
    return out;
}

static std::string jstring_to_std(JNIEnv* env, jstring s) {
    if (!s) return std::string();
    const char* utf = env->GetStringUTFChars(s, nullptr);
    if (!utf) return std::string();
    std::string out(utf);
    env->ReleaseStringUTFChars(s, utf);
    return out;
}

static sd_progress_options_t default_progress_options() {
    sd_progress_options_t opts;
    memset(&opts, 0, sizeof(opts));
    opts.console_progress = false;
    opts.preview.mode = "none";
    opts.preview.interval = 0;
    return opts;
}

// ---------------------------------------------------------------------------
// Introspection
// ---------------------------------------------------------------------------
extern "C" JNIEXPORT jstring JNICALL
Java_com_tensorflow_engine_NativeSD_nativeListDevices(JNIEnv* env, jobject /*thiz*/) {
    const size_t need = sd_list_devices(nullptr, 0);
    std::vector<char> buf(need + 1, '\0');
    if (need > 0) sd_list_devices(buf.data(), need + 1);
    return env->NewStringUTF(buf.data());
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_tensorflow_engine_NativeSD_nativeSystemInfo(JNIEnv* env, jobject /*thiz*/) {
    const char* info = sd_get_system_info();
    return env->NewStringUTF(info ? info : "");
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_tensorflow_engine_NativeSD_nativeVersion(JNIEnv* env, jobject /*thiz*/) {
    const char* v = sd_version();
    const char* c = sd_commit();
    std::string s = std::string(v ? v : "?") + " (" + std::string(c ? c : "?") + ")";
    return env->NewStringUTF(s.c_str());
}

// ---------------------------------------------------------------------------
// Context lifecycle
// ---------------------------------------------------------------------------
extern "C" JNIEXPORT jlong JNICALL
Java_com_tensorflow_engine_NativeSD_nativeCreateContext(
        JNIEnv* env, jobject /*thiz*/,
        jstring jModelPath, jstring jVaePath, jstring jBackend,
        jstring jDiffusionModelPath, jstring jClipLPath, jstring jClipGPath, jstring jT5xxlPath,
        jstring jWtype, jint jThreads, jboolean jFlashAttn, jobject jListener) {
    const std::string model_path = jstring_to_std(env, jModelPath);
    const std::string vae_path = jstring_to_std(env, jVaePath);
    const std::string backend = jstring_to_std(env, jBackend);
    const std::string diffusion_model_path = jstring_to_std(env, jDiffusionModelPath);
    const std::string clip_l_path = jstring_to_std(env, jClipLPath);
    const std::string clip_g_path = jstring_to_std(env, jClipGPath);
    const std::string t5xxl_path = jstring_to_std(env, jT5xxlPath);
    const std::string wtype = jstring_to_std(env, jWtype);

    sd_ctx_opt_t* opt = sd_ctx_opt_create();
    if (!opt) {
        throw_runtime(env, "Out of memory creating options");
        return 0;
    }

    bool ok = true;
    if (!model_path.empty()) {
        ok = sd_opt_set_string(opt, "model_path", model_path.c_str()) == SD_STATUS_OK;
    }
    if (ok && !diffusion_model_path.empty()) {
        ok = sd_opt_set_string(opt, "diffusion_model_path", diffusion_model_path.c_str()) == SD_STATUS_OK;
    }
    if (ok && !clip_l_path.empty()) {
        ok = sd_opt_set_string(opt, "clip_l_path", clip_l_path.c_str()) == SD_STATUS_OK;
    }
    if (ok && !clip_g_path.empty()) {
        ok = sd_opt_set_string(opt, "clip_g_path", clip_g_path.c_str()) == SD_STATUS_OK;
    }
    if (ok && !t5xxl_path.empty()) {
        ok = sd_opt_set_string(opt, "t5xxl_path", t5xxl_path.c_str()) == SD_STATUS_OK;
    }
    if (ok && !vae_path.empty()) {
        ok = sd_opt_set_string(opt, "vae_path", vae_path.c_str()) == SD_STATUS_OK;
    }
    // Optional runtime weight-type override (load-time in-memory conversion,
    // e.g. "q8_0"/"q4_0"). Empty = keep the file's stored types.
    if (ok && !wtype.empty()) {
        ok = sd_opt_set_string(opt, "wtype", wtype.c_str()) == SD_STATUS_OK;
    }
    if (ok) ok = sd_opt_set_string(opt, "backend", backend.c_str()) == SD_STATUS_OK;
    if (ok && jThreads > 0) ok = sd_opt_set_int(opt, "n_threads", jThreads) == SD_STATUS_OK;
    if (ok) ok = sd_opt_set_bool(opt, "flash_attn", jFlashAttn != 0) == SD_STATUS_OK;

    LOGI("Creating context: model=%s diffusion=%s clip_l=%s clip_g=%s t5xxl=%s vae=%s wtype=%s backend=%s threads=%d flash_attn=%d",
         model_path.c_str(), diffusion_model_path.c_str(), clip_l_path.c_str(), clip_g_path.c_str(),
         t5xxl_path.c_str(), vae_path.c_str(), wtype.c_str(), backend.c_str(), (int) jThreads, (int) jFlashAttn);
    sd_ctx_t* ctx = nullptr;
    sd_status_t status = ok ? SD_STATUS_OK : SD_STATUS_INVALID_ARGUMENT;
    if (ok) {
        status = sd_ctx_create(opt, &ctx);
    }
    sd_opt_free(opt);

    if (status != SD_STATUS_OK || !ctx) {
        LOGE("sd_ctx_create failed: %s", last_error());
        throw_runtime(env, last_error());
        return 0;
    }

    auto* handle = new SDContext();
    handle->ctx = ctx;
    if (jListener) {
        handle->progress.init(env, jListener);
        sd_progress_options_t popts = default_progress_options();
        sd_ctx_set_progress_callback(ctx, progress_cb, &handle->progress, &popts);
    }
    LOGI("Context created: model=%s diffusion=%s clip_l=%s clip_g=%s t5xxl=%s vae=%s wtype=%s backend=%s threads=%d flash_attn=%d",
         model_path.c_str(), diffusion_model_path.c_str(), clip_l_path.c_str(), clip_g_path.c_str(),
         t5xxl_path.c_str(), vae_path.c_str(), wtype.c_str(), backend.c_str(), (int) jThreads, (int) jFlashAttn);
    return reinterpret_cast<jlong>(handle);
}

// Reads the configured model weights into the context cache without sampling.
// sd_ctx_create() only stores the configuration; without this call (or
// eager_load), weights are read lazily at the first generation.
extern "C" JNIEXPORT void JNICALL
Java_com_tensorflow_engine_NativeSD_nativePreload(JNIEnv* env, jobject /*thiz*/, jlong jHandle) {
    auto* handle = reinterpret_cast<SDContext*>(jHandle);
    if (!handle || !handle->ctx) {
        throw_runtime(env, "No model context to preload");
        return;
    }
    LOGI("Preloading model weights (sd_ctx_preload_models)");
    const sd_status_t status = sd_ctx_preload_models(handle->ctx);
    if (status != SD_STATUS_OK) {
        LOGE("sd_ctx_preload_models failed: %s", last_error());
        throw_runtime(env, last_error());
        return;
    }
    LOGI("Model weights loaded; context is ready for generation");
}

extern "C" JNIEXPORT void JNICALL
Java_com_tensorflow_engine_NativeSD_nativeDestroyContext(
        JNIEnv* env, jobject /*thiz*/, jlong jHandle) {
    auto* handle = reinterpret_cast<SDContext*>(jHandle);
    if (!handle) return;
    if (handle->ctx) sd_ctx_free(handle->ctx);
    handle->progress.release(env);
    delete handle;
}

extern "C" JNIEXPORT void JNICALL
Java_com_tensorflow_engine_NativeSD_nativeCancel(
        JNIEnv* /*env*/, jobject /*thiz*/, jlong jHandle) {
    auto* handle = reinterpret_cast<SDContext*>(jHandle);
    if (handle && handle->ctx) sd_cancel_generation(handle->ctx, SD_CANCEL_ALL);
}

// ---------------------------------------------------------------------------
// Image generation
// ---------------------------------------------------------------------------
extern "C" JNIEXPORT jobject JNICALL
Java_com_tensorflow_engine_NativeSD_nativeGenerate(
        JNIEnv* env, jobject /*thiz*/, jlong jHandle,
        jstring jPrompt, jstring jNegative,
        jint jWidth, jint jHeight, jint jSteps, jfloat jCfg, jlong jSeed,
        jstring jSampler, jstring jScheduler, jfloat jStrength,
        jbyteArray jInitImage, jint jInitW, jint jInitH,
        jbyteArray jMaskImage,
        jobjectArray jLoraPaths, jfloatArray jLoraMults) {
    auto* handle = reinterpret_cast<SDContext*>(jHandle);
    if (!handle || !handle->ctx) {
        throw_runtime(env, "No model context loaded");
        return nullptr;
    }

    sd_img_gen_opt_t* opt = sd_img_gen_opt_create();
    if (!opt) {
        throw_runtime(env, "Out of memory creating generation options");
        return nullptr;
    }

    sd_tensor_t* init_tensor = nullptr;
    sd_tensor_t* mask_tensor = nullptr;
    sd_result_t* result = nullptr;
    bool ok = true;

    const std::string prompt = jstring_to_std(env, jPrompt);
    const std::string negative = jstring_to_std(env, jNegative);
    const std::string sampler = jstring_to_std(env, jSampler);
    const std::string scheduler = jstring_to_std(env, jScheduler);

    if (ok) ok = sd_opt_set_string(opt, "prompt", prompt.c_str()) == SD_STATUS_OK;
    if (ok) ok = sd_opt_set_string(opt, "negative_prompt", negative.c_str()) == SD_STATUS_OK;
    if (ok) ok = sd_opt_set_int(opt, "width", jWidth) == SD_STATUS_OK;
    if (ok) ok = sd_opt_set_int(opt, "height", jHeight) == SD_STATUS_OK;
    if (ok) ok = sd_opt_set_int(opt, "seed", jSeed) == SD_STATUS_OK;
    if (ok) ok = sd_opt_set_int(opt, "sample.steps", jSteps) == SD_STATUS_OK;
    if (ok) ok = sd_opt_set_float(opt, "sample.guidance.txt_cfg", jCfg) == SD_STATUS_OK;
    if (ok && !sampler.empty()) ok = sd_opt_set_string(opt, "sample.method", sampler.c_str()) == SD_STATUS_OK;
    if (ok && !scheduler.empty()) ok = sd_opt_set_string(opt, "sample.scheduler", scheduler.c_str()) == SD_STATUS_OK;

    if (ok && jInitImage) {
        init_tensor = rgb_tensor_from_java(env, jInitImage, jInitW, jInitH);
        if (!init_tensor) {
            ok = false;
            throw_runtime(env, "Invalid init image for image-to-image");
        } else {
            ok = sd_opt_set_tensor(opt, "init_image", init_tensor) == SD_STATUS_OK;
            if (ok) ok = sd_opt_set_float(opt, "strength", jStrength) == SD_STATUS_OK;
        }
    }

    // Inpainting: a mask is only meaningful together with an initial image.
    // White (255) in the mask marks the region the model repaints; black is kept.
    if (ok && jMaskImage) {
        if (!init_tensor) {
            ok = false;
            throw_runtime(env, "Inpainting mask requires an initial image");
        } else {
            mask_tensor = rgb_tensor_from_java(env, jMaskImage, jInitW, jInitH);
            if (!mask_tensor) {
                ok = false;
                throw_runtime(env, "Invalid inpainting mask");
            } else {
                ok = sd_opt_set_tensor(opt, "mask_image", mask_tensor) == SD_STATUS_OK;
            }
        }
    }

    std::vector<sd_lora_t> loras;
    std::vector<std::string> lora_paths;
    if (ok && jLoraPaths && jLoraMults) {
        const jsize n = env->GetArrayLength(jLoraPaths);
        const jsize nm = env->GetArrayLength(jLoraMults);
        if (n > 0 && nm >= n) {
            lora_paths.reserve((size_t) n);
            std::vector<float> mults((size_t) n, 1.0f);
            env->GetFloatArrayRegion(jLoraMults, 0, n, mults.data());
            for (jsize i = 0; i < n; ++i) {
                auto js = (jstring) env->GetObjectArrayElement(jLoraPaths, i);
                lora_paths.push_back(jstring_to_std(env, js));
                if (js) env->DeleteLocalRef(js);
            }
            loras.reserve((size_t) n);
            for (jsize i = 0; i < n; ++i) {
                if (lora_paths[i].empty()) continue;
                sd_lora_t l;
                memset(&l, 0, sizeof(l));
                l.is_high_noise = false;
                l.multiplier = mults[i];
                l.path = lora_paths[i].c_str();
                loras.push_back(l);
            }
            if (!loras.empty()) {
                ok = sd_opt_set_loras(opt, "loras", loras.data(), loras.size()) == SD_STATUS_OK;
            }
        }
    }

    if (ok) {
        LOGI("Generating %dx%d steps=%d cfg=%.2f seed=%lld sampler=%s",
             (int) jWidth, (int) jHeight, (int) jSteps, (double) jCfg, (long long) jSeed,
             sampler.c_str());
        ok = sd_generate_image(handle->ctx, opt, &result) == SD_STATUS_OK;
    }

    jobject out = nullptr;
    if (ok) {
        out = result_to_java(env, result);
    } else {
        LOGE("Generation failed: %s", last_error());
        if (!env->ExceptionCheck()) throw_runtime(env, last_error());
    }

    if (result) sd_result_free(result);
    if (init_tensor) sd_tensor_free(init_tensor);
    if (mask_tensor) sd_tensor_free(mask_tensor);
    sd_opt_free(opt);
    return out;
}

// ---------------------------------------------------------------------------
// Real-ESRGAN upscaling
// ---------------------------------------------------------------------------
extern "C" JNIEXPORT jobject JNICALL
Java_com_tensorflow_engine_NativeSD_nativeUpscale(
        JNIEnv* env, jobject /*thiz*/,
        jstring jModelPath, jstring jBackend, jint jThreads, jint jTileSize,
        jbyteArray jImage, jint jWidth, jint jHeight, jobject jListener) {
    const std::string model_path = jstring_to_std(env, jModelPath);
    const std::string backend = jstring_to_std(env, jBackend);

    sd_upscaler_opt_t* load_opt = sd_upscaler_opt_create();
    sd_upscale_opt_t* run_opt = nullptr;
    sd_upscaler_t* upscaler = nullptr;
    sd_result_t* result = nullptr;
    sd_tensor_t* input = nullptr;
    ProgressSink sink;
    jobject out = nullptr;

    bool ok = load_opt != nullptr;
    if (ok) ok = sd_opt_set_string(load_opt, "model_path", model_path.c_str()) == SD_STATUS_OK;
    if (ok && !backend.empty()) ok = sd_opt_set_string(load_opt, "backend", backend.c_str()) == SD_STATUS_OK;
    if (ok && jThreads > 0) ok = sd_opt_set_int(load_opt, "n_threads", jThreads) == SD_STATUS_OK;
    if (ok && jTileSize > 0) ok = sd_opt_set_int(load_opt, "tile_size", jTileSize) == SD_STATUS_OK;

    if (ok) {
        ok = sd_upscaler_create(load_opt, &upscaler) == SD_STATUS_OK;
    }
    if (ok && jListener) {
        sink.init(env, jListener);
        sd_progress_options_t popts = default_progress_options();
        sd_upscaler_set_progress_callback(upscaler, progress_cb, &sink, &popts);
    }
    if (ok) {
        input = rgb_tensor_from_java(env, jImage, jWidth, jHeight);
        ok = input != nullptr;
        if (!ok) throw_runtime(env, "Invalid input image for upscaling");
    }
    if (ok) {
        run_opt = sd_upscale_opt_create();
        ok = run_opt != nullptr;
        if (ok) ok = sd_opt_set_tensor(run_opt, "image", input) == SD_STATUS_OK;
    }
    if (ok) {
        ok = sd_upscale(upscaler, run_opt, &result) == SD_STATUS_OK;
    }
    if (ok) {
        out = result_to_java(env, result);
    } else {
        LOGE("Upscale failed: %s", last_error());
        if (!env->ExceptionCheck()) throw_runtime(env, last_error());
    }

    if (result) sd_result_free(result);
    if (input) sd_tensor_free(input);
    if (run_opt) sd_opt_free(run_opt);
    if (load_opt) sd_opt_free(load_opt);
    if (upscaler) sd_upscaler_free(upscaler);
    sink.release(env);
    return out;
}
