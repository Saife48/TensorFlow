package com.saife48.tensordiff

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.saife48.tensordiff.engine.LogStore
import com.saife48.tensordiff.engine.NativeSD
import com.saife48.tensordiff.ui.TensorDiffApp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        LogStore.init(applicationContext)
        try { NativeSD.installCrashFile(applicationContext) } catch (_: Throwable) {}
        val ver = try { packageManager.getPackageInfo(packageName, 0).versionName ?: "?" } catch (_: Throwable) { "?" }
        LogStore.i("app", "TensorFlow started (version $ver)")
        LogStore.i("device", "Device: ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL} SDK ${android.os.Build.VERSION.SDK_INT} ABIs=${android.os.Build.SUPPORTED_ABIS.joinToString()}")
        setContent {
            TensorDiffTheme {
                TensorDiffApp()
            }
        }
    }
}

private val DarkColors = darkColorScheme(
    primary = Color(0xFF80CBC4),
    primaryContainer = Color(0xFF004D40),
    secondary = Color(0xFF90CAF9),
    background = Color(0xFF101418),
    surface = Color(0xFF161B20),
    surfaceVariant = Color(0xFF1F262D),
    error = Color(0xFFFF8A80)
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF00695C),
    secondary = Color(0xFF1565C0)
)

@Composable
fun TensorDiffTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) DarkColors else LightColors,
        content = content
    )
}
