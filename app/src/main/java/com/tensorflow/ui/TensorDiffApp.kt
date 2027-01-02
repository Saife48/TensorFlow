package com.tensorflow.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.tensorflow.MainViewModel
import com.tensorflow.engine.ImageUtils
import com.tensorflow.engine.LogStore
import com.tensorflow.engine.Prefs
import com.tensorflow.ui.navigation.AppRoute
import com.tensorflow.ui.screens.AppShellState
import com.tensorflow.ui.screens.GenerateScreen
import com.tensorflow.ui.screens.ModelFile
import com.tensorflow.ui.screens.ModelsScreen
import com.tensorflow.ui.screens.SettingsScreen
import com.tensorflow.ui.screens.SetupWizardDialog
import com.tensorflow.ui.theme.TensorFlowTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private fun hasStorageAccess(context: Context): Boolean =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        Environment.isExternalStorageManager()
    } else {
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_EXTERNAL_STORAGE) ==
            PackageManager.PERMISSION_GRANTED
    }

private fun hasNotificationAccess(context: Context): Boolean =
    Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TensorDiffApp(vm: MainViewModel = viewModel()) {
    TensorFlowTheme(config = vm.themeConfig) {
        AppShell(vm)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppShell(vm: MainViewModel) {
    val context = LocalContext.current

    val downloadsDir = remember {
        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
    }
    var modelFiles by remember { mutableStateOf<List<ModelFile>>(emptyList()) }
    var activeModelDir by remember { mutableStateOf(downloadsDir) }
    var storageGranted by remember { mutableStateOf(false) }
    var notificationsGranted by remember { mutableStateOf(false) }
    val refreshKey = remember { mutableIntStateOf(0) }
    val historyJump = remember { mutableIntStateOf(0) }

    // Model directory scan + file sizes on IO so Compose/resume never blocks on disk I/O.
    LaunchedEffect(refreshKey.intValue) {
        val saved = Prefs.getString(context, Prefs.MODEL_DIR)
        val dir = File(saved).takeIf { it.isDirectory } ?: downloadsDir
        val files = withContext(Dispatchers.IO) {
            ImageUtils.listModelFiles(dir).map { f ->
                ModelFile(f, try { f.length() } catch (_: Throwable) { 0L })
            }
        }
        activeModelDir = dir
        modelFiles = files
        storageGranted = hasStorageAccess(context)
        notificationsGranted = hasNotificationAccess(context)
    }

    val notifLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { notificationsGranted = it }

    LaunchedEffect(storageGranted) {
        if (Build.VERSION.SDK_INT >= 33 && !notificationsGranted) {
            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refreshKey.intValue++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val requestReadPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { refreshKey.intValue++ }

    val pickImage = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) vm.setInitImage(uri)
        refreshKey.intValue++
    }

    val pickModelFolder = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            } catch (_: Throwable) {
            }
            val path = ImageUtils.treeUriToPath(context, uri)
            if (path != null) {
                Prefs.setString(context, Prefs.MODEL_DIR, path)
                LogStore.i("model", "Model folder selected: $path")
                Toast.makeText(context, "Model folder: $path", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(
                    context,
                    "Could not resolve folder path. Grant storage access and pick a folder on internal storage.",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
        refreshKey.intValue++
    }

    fun requestStorageAccess() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                context.startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                        Uri.parse("package:${context.packageName}")
                    )
                )
            } catch (_: Throwable) {
                context.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
            }
        } else {
            requestReadPermission.launch(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
    }

    val appVersion = remember { appVersionName(context) }
    val scrollState = androidx.compose.foundation.rememberScrollState()
    val scope = rememberCoroutineScope()
    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route ?: AppRoute.Generate.route
    val destinations = listOf(AppRoute.Generate, AppRoute.Models, AppRoute.Settings)

    val shell = AppShellState(
        modelFiles = modelFiles,
        activeModelDir = activeModelDir,
        storageGranted = storageGranted,
        notificationsGranted = notificationsGranted,
        refreshKey = refreshKey.intValue,
        historyJump = historyJump.intValue,
        appVersion = appVersion,
        requestStorageAccess = { requestStorageAccess() },
        refreshModels = { refreshKey.intValue++ },
        pickImage = { pickImage.launch("image/*") },
        pickModelFolder = { pickModelFolder.launch(null) },
        requestNotifications = { notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) },
        scrollToTop = { scope.launch { scrollState.animateScrollTo(0) } }
    )

    var showLogs by remember { mutableStateOf(false) }
    var showWizard by remember { mutableStateOf(false) }
    LaunchedEffect(vm.setupCompleted) {
        if (!vm.setupCompleted) showWizard = true
    }
    if (showWizard) {
        SetupWizardDialog(vm, shell, onDismiss = { showWizard = false })
    }
    if (showLogs) {
        LogViewerDialog(
            onDismiss = { showLogs = false },
            settingsSummary = { vm.logSettingsSummary() }
        )
    }
    // RAM-fit confirmation before a risky model load (shown from any screen).
    vm.runtime.pendingLoadWarning?.let { w ->
        AlertDialog(
            onDismissRequest = { vm.dismissLoadWarning() },
            title = { Text("Model may not fit in RAM") },
            text = {
                Text(
                    "The selected model files total about ${ImageUtils.formatBytes(w.estimatedBytes)} " +
                        "but only ${ImageUtils.formatBytes(w.availBytes)} of RAM is free. " +
                        "Loading may fail or the app may crash mid-run. Load anyway?"
                )
            },
            confirmButton = {
                TextButton(onClick = { vm.confirmLoad() }) { Text("Load anyway") }
            },
            dismissButton = {
                TextButton(onClick = { vm.dismissLoadWarning() }) { Text("Cancel") }
            }
        )
    }

    fun navigateTo(route: AppRoute) {
        navController.navigate(route.route) {
            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    fun iconFor(dest: AppRoute) = when (dest) {
        AppRoute.Generate -> Icons.Filled.AutoAwesome
        AppRoute.Models -> Icons.Filled.Folder
        AppRoute.Settings -> Icons.Filled.Settings
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 600.dp
        Row(Modifier.fillMaxSize()) {
            if (wide) {
                NavigationRail {
                    destinations.forEach { dest ->
                        NavigationRailItem(
                            selected = currentRoute == dest.route,
                            onClick = { navigateTo(dest) },
                            icon = { Icon(iconFor(dest), contentDescription = dest.label) },
                            label = { Text(dest.label) }
                        )
                    }
                }
            }
            Scaffold(
                modifier = Modifier.weight(1f),
                topBar = {
                    TopAppBar(
                        title = {
                            Column {
                                Text("TENSORFLOW", fontWeight = FontWeight.Bold)
                                Text(
                                    "Pixel Edition · 100% offline · v$appVersion",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        },
                        actions = {
                            if (currentRoute == AppRoute.Generate.route) {
                                TextButton(onClick = {
                                    historyJump.intValue++
                                    scope.launch { scrollState.animateScrollTo(0) }
                                }) { Text("History") }
                                TextButton(onClick = shell.scrollToTop) { Text("Top") }
                            }
                            IconButton(onClick = { showLogs = true }) {
                                Icon(Icons.Filled.BugReport, contentDescription = "Debug logs")
                            }
                        }
                    )
                },
                bottomBar = {
                    if (!wide) {
                        NavigationBar {
                            destinations.forEach { dest ->
                                NavigationBarItem(
                                    selected = currentRoute == dest.route,
                                    onClick = { navigateTo(dest) },
                                    icon = { Icon(iconFor(dest), contentDescription = dest.label) },
                                    label = { Text(dest.label) }
                                )
                            }
                        }
                    }
                }
            ) { padding ->
                NavHost(
                    navController = navController,
                    startDestination = AppRoute.Generate.route,
                    modifier = Modifier.fillMaxSize().padding(padding)
                ) {
                    composable(AppRoute.Generate.route) {
                        GenerateScreen(vm, shell, scrollState)
                    }
                    composable(AppRoute.Models.route) { ModelsScreen(vm, shell) }
                    composable(AppRoute.Settings.route) { SettingsScreen(vm, shell) }
                }
            }
        }
    }
}

private fun appVersionName(context: Context): String =
    try {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "?"
    } catch (_: Throwable) {
        "?"
    }
