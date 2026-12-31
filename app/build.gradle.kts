plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val sdRoot = rootProject.file("third_party/stable-diffusion.cpp")
val openclHeaders = rootProject.file("third_party/opencl/headers")
val openclLib = rootProject.file("third_party/opencl/lib/libOpenCL.so")
val vulkanHeaders = rootProject.file("third_party/vulkan/headers/include")

// Sequential semantic versioning: 1.0.0 -> 1.1.0 -> 1.1.1 -> 1.1.2 ... The APK filename and
// the internal versionName/versionCode are kept in sync from these values.
val appVersion = "2.0.0"
val appVersionCode = 6

android {
    namespace = "com.tensorflow"
    compileSdk = 35
    ndkVersion = "27.2.12479018"

    defaultConfig {
        applicationId = "com.tensorflow"
        minSdk = 28
        targetSdk = 35
        versionCode = appVersionCode
        versionName = appVersion

        ndk {
            // Pixel 7 Pro (Tensor G2) is arm64-v8a only.
            abiFilters += listOf("arm64-v8a")
        }

        externalNativeBuild {
            cmake {
                // Tensor G2 (Pixel 7 Pro) uses Cortex-A78/A55 cores: ARMv8.2-A with
                // dotprod + fp16. armv8.4-A lets clang emit instructions these cores
                // do not implement, causing SIGILL (signal 4) on every backend.
                cppFlags += listOf(
                    "-O3",
                    "-march=armv8.2-a+dotprod+fp16",
                    "-fexceptions",
                    "-frtti",
                    "-Wno-deprecated-declarations"
                )
                cFlags += listOf(
                    "-O3",
                    "-march=armv8.2-a+dotprod+fp16"
                )
                arguments += listOf(
                    "-DSD_ROOT=${sdRoot.absolutePath}",
                    "-DVULKAN_HEADERS_DIR=${vulkanHeaders.absolutePath}",
                    "-DOpenCL_INCLUDE_DIR=${openclHeaders.absolutePath}",
                    "-DOpenCL_LIBRARY=${openclLib.absolutePath}",
                    "-DSD_VULKAN=ON",
                    "-DSD_OPENCL=ON",
                    "-DSD_BUILD_EXAMPLES=OFF",
                    "-DSD_BUILD_PCH=OFF",
                    "-DSD_OPENSSL=OFF",
                    "-DSD_WEBP=OFF",
                    "-DSD_WEBM=OFF",
                    "-DSD_OPUS=OFF",
                    "-DGGML_OPENCL_USE_ADRENO_KERNELS=OFF",
                    "-DGGML_OPENCL_USE_ADRENO_BIN_KERNELS=OFF",
                    "-DGGML_VULKAN=ON",
                    "-DGGML_OPENCL=ON",
                    "-DGGML_CCACHE=OFF"
                )
            }
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    // Stable signing key shared by CI and local builds for future in-place
    // updates within the com.tensorflow identity. Note: moving from
    // com.saife48.tensordiff to com.tensorflow is a new app identity, so
    // v2.0.0 requires a fresh install; existing app data must be migrated
    // manually via Settings -> Backup and restore.
    val keystoreFile = rootProject.file("app/keystore/tensordiff.keystore")
    signingConfigs {
        create("stable") {
            if (keystoreFile.exists()) {
                storeFile = keystoreFile
                storePassword = "tensordiff123"
                keyAlias = "tensordiff"
                keyPassword = "tensordiff123"
                storeType = "PKCS12"
            }
        }
    }

    buildTypes {
        debug {
            if (keystoreFile.exists()) {
                signingConfig = signingConfigs.getByName("stable")
            }
        }
        release {
            isMinifyEnabled = false
            if (keystoreFile.exists()) {
                signingConfig = signingConfigs.getByName("stable")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
    }

    packaging {
        jniLibs {
            useLegacyPackaging = false
        }
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }

    // Keep the APK filename synchronized with the version: TensorFlow-v2.0.0.apk
    applicationVariants.all {
        outputs.all {
            (this as? com.android.build.gradle.internal.api.BaseVariantOutputImpl)?.let {
                it.outputFileName = "TensorFlow-v${appVersion}.apk"
            }
        }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.navigation:navigation-compose:2.8.5")
    implementation("androidx.datastore:datastore-preferences:1.1.1")
    debugImplementation("androidx.compose.ui:ui-tooling")
}
