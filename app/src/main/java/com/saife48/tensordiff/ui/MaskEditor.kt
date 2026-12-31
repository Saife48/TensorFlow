package com.saife48.tensordiff.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.saife48.tensordiff.engine.MaskStroke
import kotlin.math.max

/**
 * Paint-over-the-image mask editor for inpainting. The user paints directly
 * on the initial image; painted areas (shown red) are the regions the model
 * regenerates. Strokes are stored normalized to the image so they survive
 * recomposition and are rasterized at generation time.
 */
@Composable
fun MaskEditor(
    image: android.graphics.Bitmap?,
    imageWidth: Int,
    imageHeight: Int,
    strokes: List<MaskStroke>,
    brushRadius: Float,
    inverted: Boolean,
    showInfo: Boolean,
    onStroke: (MaskStroke) -> Unit,
    onUndo: () -> Unit,
    onClear: () -> Unit,
    onInvertedChange: (Boolean) -> Unit,
    onBrushSizeChange: (Float) -> Unit
) {
    if (imageWidth <= 0 || imageHeight <= 0) return

    var canvasW by remember { mutableStateOf(1f) }
    var canvasH by remember { mutableStateOf(1f) }
    var currentPoints by remember { mutableStateOf(listOf<Offset>()) }

    Column {
        Text(
            if (inverted) "Inpainting: painted area is PRESERVED, rest is regenerated"
            else "Inpainting: painted area will be REGENERATED",
            style = MaterialTheme.typography.labelMedium
        )
        Spacer(Modifier.height(6.dp))

        androidx.compose.foundation.layout.Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(imageWidth.toFloat() / imageHeight.toFloat())
        ) {
            if (image != null) {
                Image(
                    bitmap = image.asImageBitmap(),
                    contentDescription = "Initial image to inpaint",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(imageWidth.toFloat() / imageHeight.toFloat())
                )
            }
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(imageWidth.toFloat() / imageHeight.toFloat())
                    .pointerInput(strokes, inverted) {
                        detectDragGestures(
                            onDragStart = { pos ->
                                canvasW = size.width.toFloat()
                                canvasH = size.height.toFloat()
                                currentPoints = listOf(
                                    Offset(
                                        if (canvasW > 0) pos.x / canvasW else 0f,
                                        if (canvasH > 0) pos.y / canvasH else 0f
                                    )
                                )
                            },
                            onDrag = { change, _ ->
                                canvasW = max(size.width.toFloat(), 1f)
                                canvasH = max(size.height.toFloat(), 1f)
                                change.consume()
                                currentPoints = currentPoints +
                                    Offset(change.position.x / canvasW, change.position.y / canvasH)
                            },
                            onDragEnd = {
                                if (currentPoints.isNotEmpty()) {
                                    onStroke(MaskStroke(currentPoints.toList(), brushRadius))
                                    currentPoints = emptyList()
                                }
                            }
                        )
                    }
            ) {
                val w = size.width
                val h = size.height
                // Live stroke under the finger.
                drawCurrentStroke(currentPoints, brushRadius, w, h)
                // Committed strokes.
                strokes.forEach { s -> drawCurrentStroke(s.points, s.radius, w, h) }
            }
        }

        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text("Brush", style = MaterialTheme.typography.labelMedium)
            Spacer(Modifier.width(8.dp))
            androidx.compose.material3.Slider(
                value = brushRadius,
                onValueChange = onBrushSizeChange,
                valueRange = 0.005f..0.15f,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            OutlinedButton(onClick = onUndo, enabled = strokes.isNotEmpty()) { Text("Undo") }
            OutlinedButton(onClick = onClear, enabled = strokes.isNotEmpty()) { Text("Clear") }
        }
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text("Invert mask", style = MaterialTheme.typography.labelMedium)
            if (showInfo) InfoIcon(
                "Swap what the painted region means: by default the painted area is regenerated. " +
                    "With invert ON, the painted area is kept and everything else is regenerated."
            )
            Spacer(Modifier.weight(1f))
            Switch(checked = inverted, onCheckedChange = onInvertedChange)
        }
        if (strokes.isEmpty()) {
            Text(
                "Draw over the image with your finger to mark the inpainting area.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            Text(
                "${strokes.size} stroke(s) — inpainting will be used for generation.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawCurrentStroke(
    points: List<Offset>,
    radius: Float,
    w: Float,
    h: Float
) {
    if (points.isEmpty()) return
    val r = radius * w
    points.forEach { p ->
        drawCircle(
            color = Color.Red.copy(alpha = 0.45f),
            radius = r,
            center = Offset(p.x * w, p.y * h)
        )
        drawCircle(
            color = Color.Red,
            radius = r,
            center = Offset(p.x * w, p.y * h),
            style = Stroke(width = 2f)
        )
    }
}
