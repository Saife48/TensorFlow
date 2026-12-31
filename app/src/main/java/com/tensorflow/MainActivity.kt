package com.tensorflow

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.tensorflow.engine.LogStore
import com.tensorflow.engine.NativeSD
import com.tensorflow.ui.TensorDiffApp
import com.tensorflow.ui.theme.TensorFlowTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        LogStore.init(applicationContext)
        try { NativeSD.installCrashFile(applicationContext) } catch (_: Throwable) {}
        val ver = try { packageManager.getPackageInfo(packageName, 0).versionName ?: "?" } catch (_: Throwable) { "?" }
        LogStore.i("app", "TensorFlow started (version $ver)")
        LogStore.i("device", "Device: ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL} SDK ${android.os.Build.VERSION.SDK_INT} ABIs=${android.os.Build.SUPPORTED_ABIS.joinToString()}")
        setContent {
            TensorFlowTheme {
                TensorDiffApp()
            }
        }
    }
}
