package com.tensorflow.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.tensorflow.MainViewModel
import com.tensorflow.engine.HistoryEntry
import com.tensorflow.ui.HistoryPanel
import com.tensorflow.ui.loadHistoryPreview
import com.tensorflow.ui.loadHistoryThumbnail
import java.text.SimpleDateFormat
import java.util.Locale

/** History workspace embedded inside Generate; no separate navigation tab. */
@Composable
fun HistorySection(vm: MainViewModel) {
    val context = LocalContext.current
    val entries = vm.state.history
    var query by remember { mutableStateOf("") }
    val q = query.trim().lowercase()
    val filtered = remember(entries, q) {
        if (q.isBlank()) entries else entries.filter { e ->
            e.params.prompt.lowercase().contains(q) ||
                e.params.negative.lowercase().contains(q) ||
                e.params.sampler.lowercase().contains(q) ||
                e.fileName.lowercase().contains(q) ||
                SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(e.timeMs).contains(q)
        }
    }
    Column {
        Text(
            "Stored in app-private storage with full generation metadata. " +
                "Auto-save to history and auto-save to Gallery are independent settings.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text("Search prompts, sampler or date") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(6.dp))
        if (q.isNotBlank()) {
            Text(
                "${filtered.size} of ${entries.size} images",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        HistoryPanel(
            entries = filtered,
            loadBitmap = { entry: HistoryEntry -> loadHistoryThumbnail(context, entry) },
            loadPreview = { entry: HistoryEntry -> loadHistoryPreview(context, entry) },
            onReuse = { vm.reuseHistoryParams(it) },
            onSave = { vm.saveHistoryImage(it) },
            onDelete = { vm.deleteHistoryEntry(it) },
            onClearAll = { vm.clearHistory() }
        )
    }
}
