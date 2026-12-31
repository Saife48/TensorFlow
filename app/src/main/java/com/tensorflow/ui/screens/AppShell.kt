package com.tensorflow.ui.screens

import java.io.File

/**
 * Shared shell dependencies passed to destination screens. Keeps pickers,
 * permissions and model-directory state owned by the shell rather than duplicated
 * inside every screen.
 */
data class AppShellState(
    val modelFiles: List<File>,
    val activeModelDir: File,
    val storageGranted: Boolean,
    val notificationsGranted: Boolean,
    val refreshKey: Int,
    val appVersion: String,
    val requestStorageAccess: () -> Unit,
    val refreshModels: () -> Unit,
    val pickImage: () -> Unit,
    val pickModelFolder: () -> Unit,
    val requestNotifications: () -> Unit,
    val scrollToTop: () -> Unit
)
