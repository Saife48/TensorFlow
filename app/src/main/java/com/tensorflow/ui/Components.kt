package com.tensorflow.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.tensorflow.engine.GenParams
import java.io.File
import kotlin.math.roundToInt

/** Standard section card used across the generation screen. */
@Composable
fun SectionCard(
    title: String,
    info: String? = null,
    collapsible: Boolean = true,
    initiallyExpanded: Boolean = true,
    content: @Composable () -> Unit
) {
    var expanded by rememberSaveable(title) { mutableStateOf(initiallyExpanded) }
    Card(
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth().then(if (collapsible) Modifier.clickable { expanded = !expanded } else Modifier)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleMedium)
                    if (info != null) {
                        Spacer(Modifier.width(4.dp))
                        InfoIcon(info)
                    }
                }
                if (collapsible) {
                    Icon(
                        imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                        contentDescription = if (expanded) "Collapse $title" else "Expand $title",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            if (!com.tensorflow.ui.theme.LocalMotionEnabled.current) {
                if (!collapsible || expanded) {
                    Column {
                        Spacer(Modifier.padding(4.dp))
                        content()
                    }
                }
            } else {
                AnimatedVisibility(visible = !collapsible || expanded) {
                    Column {
                        Spacer(Modifier.padding(4.dp))
                        content()
                    }
                }
            }
        }
    }
}

/**
 * Small "?" icon that opens an explanation dialog. Lets the user read what a
 * setting does without leaving the generation screen.
 */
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
            confirmButton = {
                TextButton(onClick = { open = false }) { Text("OK") }
            },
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
        SliderStepped(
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

@Composable
private fun SliderStepped(
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int
) {
    androidx.compose.material3.Slider(
        value = value,
        onValueChange = onValueChange,
        valueRange = valueRange,
        steps = steps
    )
}

/** Compact scrollable file list for models / upscalers. */
@Composable
fun FileList(
    files: List<File>,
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
                    .clickable { onSelect(f.absolutePath) }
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
                        "%.2f GB".format(f.length() / 1_000_000_000.0),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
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
