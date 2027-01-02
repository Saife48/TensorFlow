package com.tensorflow.ui.screens

import java.io.File

/**
 * A model file with its size resolved off the UI thread. Keeping the size in
 * the snapshot avoids disk stat() calls during Compose recomposition.
 */
data class ModelFile(val file: File, val sizeBytes: Long) {
    val name: String get() = file.name
    val absolutePath: String get() = file.absolutePath
    val lastModified: Long get() = file.lastModified()
}

/**
 * Shared shell dependencies passed to destination screens. Keeps pickers,
 * permissions and model-directory state owned by the shell rather than duplicated
 * inside every screen.
 */
data class AppShellState(
    val modelFiles: List<ModelFile>,
    val activeModelDir: File,
    val storageGranted: Boolean,
    val notificationsGranted: Boolean,
    val refreshKey: Int,
    val historyJump: Int,
    val appVersion: String,
    val requestStorageAccess: () -> Unit,
    val refreshModels: () -> Unit,
    val pickImage: () -> Unit,
    val pickModelFolder: () -> Unit,
    val requestNotifications: () -> Unit,
    val scrollToTop: () -> Unit
)
