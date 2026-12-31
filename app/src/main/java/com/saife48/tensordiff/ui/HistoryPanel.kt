package com.saife48.tensordiff.ui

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.saife48.tensordiff.engine.HistoryEntry
import com.saife48.tensordiff.engine.HistoryStore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Generation history: thumbnails of every past generation, tap to open a
 * detail dialog with the full metadata, reuse the settings or delete.
 */
@Composable
fun HistoryPanel(
    entries: List<HistoryEntry>,
    loadBitmap: suspend (HistoryEntry) -> Bitmap?,
    onReuse: (HistoryEntry) -> Unit,
    onDelete: (HistoryEntry) -> Unit,
    onClearAll: () -> Unit
) {
    if (entries.isEmpty()) {
        Text(
            "No generations saved yet. Results are kept here automatically " +
                "(when auto-history is on).",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        return
    }
    var selected by remember { mutableStateOf<HistoryEntry?>(null) }
    var selectedBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var counter by remember { mutableStateOf(0) }

    LaunchedEffect(selected, counter) {
        selected?.let { selectedBitmap = loadBitmap(it) }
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
        TextButton(onClick = onClearAll) { Text("Clear all") }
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
                    .size(110.dp)
                    .clickable { selected = entry; counter++ }
                    .padding(2.dp)
            ) {
                if (thumb != null) {
                    Image(
                        bitmap = thumb!!.asImageBitmap(),
                        contentDescription = "History thumbnail",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(96.dp)
                            .padding(2.dp)
                    )
                } else {
                    androidx.compose.material3.Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.size(96.dp)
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
                    TextButton(onClick = {
                        onDelete(entry)
                        selected = null
                    }) { Text("Delete") }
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
                    }
                    Text(entry.params.summaryText(), style = MaterialTheme.typography.bodySmall)
                    if (entry.params.prompt.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text("Prompt: ${entry.params.prompt}", style = MaterialTheme.typography.bodySmall)
                    }
                    if (entry.params.negative.isNotBlank()) {
                        Text("Negative: ${entry.params.negative}", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        )
    }
}

private fun formatTime(ms: Long): String =
    SimpleDateFormat("MMM d HH:mm", Locale.getDefault()).format(Date(ms))

/** Helper used by the app screen to load history bitmaps off the main thread. */
suspend fun loadHistoryBitmap(context: android.content.Context, entry: HistoryEntry): Bitmap? =
    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        HistoryStore.loadBitmap(context, entry, maxDim = 512)
    }
