package com.tensorflow.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.tensorflow.engine.GenParams
import com.tensorflow.ui.screens.ModelFile
import com.tensorflow.ui.theme.LocalMotionEnabled
import com.tensorflow.ui.theme.LocalSurfaces
import kotlin.math.roundToInt

/** Standard section card with optional external expansion control. */
@Composable
fun SectionCard(
    title: String,
    info: String? = null,
    collapsible: Boolean = true,
    initiallyExpanded: Boolean = true,
    expanded: Boolean? = null,
    onExpandedChange: ((Boolean) -> Unit)? = null,
    badge: String? = null,
    content: @Composable () -> Unit
) {
    var internalExpanded by rememberSaveable(title) { mutableStateOf(initiallyExpanded) }
    val isExpanded = expanded ?: internalExpanded
    fun toggle() {
        val next = !isExpanded
        if (onExpandedChange != null) onExpandedChange(next) else internalExpanded = next
    }
    Card(
        modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = LocalSurfaces.current.card)
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (collapsible) Modifier.clickable(
                            role = Role.Button,
                            onClickLabel = if (isExpanded) "Collapse $title" else "Expand $title"
                        ) { toggle() } else Modifier
                    )
            ) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                if (badge != null) {
                    Text(
                        badge,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(end = 4.dp)
                    )
                }
                if (info != null) InfoIcon(info)
                if (collapsible) {
                    Icon(
                        imageVector = if (isExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                        contentDescription = if (isExpanded) "Collapse $title" else "Expand $title",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            val body: @Composable () -> Unit = {
                Column {
                    Spacer(Modifier.height(6.dp))
                    content()
                }
            }
            if (!LocalMotionEnabled.current) {
                if (!collapsible || isExpanded) body()
            } else {
                AnimatedVisibility(visible = !collapsible || isExpanded) { body() }
            }
        }
    }
}

/** Small "?" icon that opens an explanation dialog. */
@Composable
fun InfoIcon(text: String) {
    var open by remember { mutableStateOf(false) }
    IconButton(onClick = { open = true }, modifier = Modifier.size(28.dp)) {
        Icon(
            imageVector = Icons.Filled.Info,
            contentDescription = "What is this?",
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp)
        )
    }
    if (open) {
        AlertDialog(
            onDismissRequest = { open = false },
            confirmButton = { TextButton(onClick = { open = false }) { Text("OK") } },
            title = { Text("About this setting") },
            text = { Text(text) }
        )
    }
}

/** Row label + trailing info icon + slider with stepped integer snapping. */
@Composable
fun InfoSliderRow(
    label: String,
    info: String,
    value: Int,
    min: Int,
    max: Int,
    step: Int,
    unit: String,
    showInfo: Boolean,
    onChange: (Int) -> Unit
) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("$label: $value$unit", style = MaterialTheme.typography.labelMedium)
            if (showInfo) InfoIcon(info)
        }
        val steps = ((max - min) / step - 1).coerceAtLeast(0)
        androidx.compose.material3.Slider(
            value = value.toFloat(),
            onValueChange = { raw ->
                val snapped = (min + ((raw - min) / step).roundToInt() * step).coerceIn(min, max)
                if (snapped != value) onChange(snapped)
            },
            valueRange = min.toFloat()..max.toFloat(),
            steps = steps
        )
    }
}

/** Row label + trailing info icon + continuous float slider. */
@Composable
fun InfoFloatSliderRow(
    label: String,
    info: String,
    value: Float,
    min: Float,
    max: Float,
    format: String,
    showInfo: Boolean,
    onChange: (Float) -> Unit
) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("$label: ${String.format(format, value)}", style = MaterialTheme.typography.labelMedium)
            if (showInfo) InfoIcon(info)
        }
        androidx.compose.material3.Slider(
            value = value.coerceIn(min, max),
            onValueChange = { onChange(it) },
            valueRange = min..max
        )
    }
}

/** Compact scrollable file list; sizes come from the precomputed scan snapshot. */
@Composable
fun FileList(
    files: List<ModelFile>,
    selected: String,
    onSelect: (String) -> Unit,
    maxHeight: Dp = 160.dp
) {
    if (files.isEmpty()) {
        Text(
            "No model files found. Grant storage access and tap refresh.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        return
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = maxHeight)
            .verticalScroll(rememberScrollState())
    ) {
        files.forEach { f ->
            val isSel = f.absolutePath == selected
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(role = Role.Button) { onSelect(f.absolutePath) }
                    .padding(vertical = 6.dp, horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = CircleShape,
                    color = if (isSel) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.size(10.dp)
                ) {}
                Spacer(Modifier.width(8.dp))
                Column {
                    Text(
                        f.name,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = if (isSel) FontWeight.Bold else FontWeight.Normal
                    )
                    Text(
                        formatSize(f.sizeBytes),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

private fun formatSize(bytes: Long): String = when {
    bytes <= 0L -> "size unavailable"
    bytes < 1_000_000L -> "%.0f KB".format(bytes / 1_000.0)
    bytes < 1_000_000_000L -> "%.0f MB".format(bytes / 1_000_000.0)
    else -> "%.2f GB".format(bytes / 1_000_000_000.0)
}

/** Human-readable summary of a generation metadata entry. */
fun GenParams.summaryText(): String =
    buildString {
        append("${width}x$height · $steps steps · CFG $cfg")
        append("\nSampler $sampler · scheduler $scheduler")
        if (seed >= 0) append("\nSeed $seed")
        if (initImageUsed) {
            append("\nImg2Img strength $strength")
            if (maskUsed) append(" · inpainted")
        }
        if (loras.isNotEmpty()) append("\nLoRA: ${loras.joinToString { it.path.substringAfterLast('/') }}")
        if (backend.isNotBlank()) append("\nBackend $backend")
    }
