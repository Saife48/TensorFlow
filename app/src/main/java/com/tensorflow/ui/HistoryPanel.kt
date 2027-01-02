package com.tensorflow.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.tensorflow.engine.HistoryEntry
import com.tensorflow.engine.HistoryStore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Generation history: lightweight thumbnails of past generations, tap to open
 * a detail dialog with full metadata, reuse settings, save a copy or delete.
 * Destructive actions always require explicit confirmation.
 */
@Composable
fun HistoryPanel(
    entries: List<HistoryEntry>,
    loadBitmap: suspend (HistoryEntry) -> Bitmap?,
    loadPreview: suspend (HistoryEntry) -> Bitmap?,
    onReuse: (HistoryEntry) -> Unit,
    onSave: (HistoryEntry) -> Boolean,
    onDelete: (HistoryEntry) -> Unit,
    onClearAll: () -> Unit
) {
    if (entries.isEmpty()) {
        Text(
            "No generations saved yet. Results are kept here automatically " +
                "(when auto-history is on).",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(vertical = 8.dp)
        )
        return
    }
    var selected by remember { mutableStateOf<HistoryEntry?>(null) }
    var selectedBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var selectedLoading by remember { mutableStateOf(false) }
    var counter by remember { mutableStateOf(0) }
    var pendingDelete by remember { mutableStateOf<HistoryEntry?>(null) }
    var pendingClear by remember { mutableStateOf(false) }

    LaunchedEffect(selected, counter) {
        val entry = selected
        if (entry != null) {
            selectedLoading = true
            selectedBitmap = loadPreview(entry)
            selectedLoading = false
        } else {
            selectedBitmap = null
        }
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            "${entries.size} saved generation(s)",
            style = MaterialTheme.typography.labelMedium
        )
        TextButton(onClick = { pendingClear = true }) { Text("Clear all") }
    }
    Spacer(Modifier.height(4.dp))

    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(entries, key = { it.id }) { entry ->
            var thumb by remember(entry.id) { mutableStateOf<Bitmap?>(null) }
            LaunchedEffect(entry.id) {
                thumb = loadBitmap(entry)
            }
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .size(104.dp)
                    .clickable(role = Role.Button, onClickLabel = "Open generation details") {
                        selected = entry
                        counter++
                    }
                    .padding(2.dp)
            ) {
                if (thumb != null) {
                    Image(
                        bitmap = thumb!!.asImageBitmap(),
                        contentDescription = "History thumbnail",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(88.dp)
                            .padding(2.dp)
                    )
                } else {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.size(88.dp)
                    ) {}
                }
                Text(
                    formatTime(entry.timeMs),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }

    selected?.let { entry ->
        AlertDialog(
            onDismissRequest = { selected = null },
            confirmButton = {
                Row {
                    TextButton(onClick = {
                        onReuse(entry)
                        selected = null
                    }) { Text("Reuse settings") }
                    TextButton(onClick = { pendingDelete = entry }) { Text("Delete") }
                    TextButton(onClick = { selected = null }) { Text("Close") }
                }
            },
            title = {
                Text(
                    if (entry.params.upscalerModel.isNotBlank()) "Upscaled generation"
                    else "Generation",
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column {
                    if (selectedBitmap != null) {
                        Image(
                            bitmap = selectedBitmap!!.asImageBitmap(),
                            contentDescription = "Saved generation",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(220.dp)
                        )
                        Spacer(Modifier.height(8.dp))
                    } else if (selectedLoading) {
                        Text("Loading image…", style = MaterialTheme.typography.labelSmall)
                    } else {
                        Text(
                            "Image file is missing or could not be decoded.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    Text(formatTime(entry.timeMs), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(entry.params.summaryText(), style = MaterialTheme.typography.bodySmall)
                    if (entry.params.prompt.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text("Prompt: ${entry.params.prompt}", style = MaterialTheme.typography.bodySmall)
                    }
                    if (entry.params.negative.isNotBlank()) {
                        Text("Negative: ${entry.params.negative}", style = MaterialTheme.typography.bodySmall)
                    }
                    Spacer(Modifier.height(6.dp))
                    OutlinedButton(
                        onClick = { onSave(entry) },
                        enabled = selectedBitmap != null
                    ) { Text("Save PNG copy") }
                }
            }
        )
    }

    pendingDelete?.let { entry ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("Delete this generation?") },
            text = { Text("This permanently removes the saved PNG and its metadata from app storage.") },
            confirmButton = {
                TextButton(onClick = {
                    onDelete(entry)
                    pendingDelete = null
                    selected = null
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("Cancel") } }
        )
    }

    if (pendingClear) {
        AlertDialog(
            onDismissRequest = { pendingClear = false },
            title = { Text("Clear all history?") },
            text = { Text("This permanently deletes all ${entries.size} saved generations in app history. Gallery copies are unaffected.") },
            confirmButton = {
                TextButton(onClick = {
                    onClearAll()
                    pendingClear = false
                    selected = null
                }) { Text("Clear all") }
            },
            dismissButton = { TextButton(onClick = { pendingClear = false }) { Text("Cancel") } }
        )
    }
}

private fun formatTime(ms: Long): String =
    SimpleDateFormat("MMM d HH:mm", Locale.getDefault()).format(Date(ms))

/** Loads a small thumbnail for history cells off the main thread. */
suspend fun loadHistoryThumbnail(context: android.content.Context, entry: HistoryEntry): Bitmap? =
    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        HistoryStore.loadBitmap(context, entry, maxDim = 256)
    }

/** Loads a full preview for the detail dialog off the main thread. */
suspend fun loadHistoryPreview(context: android.content.Context, entry: HistoryEntry): Bitmap? =
    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        HistoryStore.loadBitmap(context, entry, maxDim = 1024)
    }
