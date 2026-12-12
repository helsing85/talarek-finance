package app.helsing85.finance.core.charts

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import kotlin.math.max
import kotlin.math.min

/*
 * Talarek's charts. Screens use only these functions, so the drawing can change without touching them. The donut is
 * drawn here on a Canvas; the bar and line charts use Vico (CartesianCharts.kt). Values come in as numbers already
 * chosen by the caller; text comes in formatted.
 */

@Immutable
data class ChartSlice(val value: Double, val color: Color)

/**
 * A ring of slices sized by their absolute values, the first starting at the top and going clockwise. [hole] is
 * drawn in the hole, such as a total. [description] is read out by accessibility services in place of the picture.
 */
@Composable
fun DonutChart(
    slices: List<ChartSlice>,
    description: String,
    modifier: Modifier = Modifier,
    onSliceClick: ((Int) -> Unit)? = null,
    hole: @Composable BoxScope.() -> Unit = {},
) {
    val sweeps = remember(slices) { sliceSweeps(slices.map { it.value }) }
    val empty = MaterialTheme.colorScheme.surfaceVariant
    val ringFraction = 0.22f
    Box(modifier.aspectRatio(1f).semantics { contentDescription = description }, contentAlignment = Alignment.Center) {
        Canvas(
            Modifier.matchParentSize().pointerInput(sweeps, onSliceClick) {
                if (onSliceClick != null) {
                    detectTapGestures { tap ->
                        val radius = min(size.width, size.height) / 2f
                        val ring = radius * ringFraction
                        sliceAt(tap.x - size.width / 2f, tap.y - size.height / 2f, radius - ring, radius, sweeps)?.let(onSliceClick)
                    }
                }
            },
        ) {
            val radius = min(size.width, size.height) / 2f
            val ring = radius * ringFraction
            val arcSize = Size(2 * radius - ring, 2 * radius - ring)
            val topLeft = Offset(center.x - arcSize.width / 2, center.y - arcSize.height / 2)
            val stroke = Stroke(width = ring)
            if (slices.isEmpty()) {
                drawArc(empty, 0f, 360f, false, topLeft, arcSize, style = stroke)
                return@Canvas
            }
            // A thin gap keeps neighbors of a similar color apart, except where it would swallow a slice.
            val gap = if (slices.size > 1) 0.8f else 0f
            sweeps.forEachIndexed { index, (start, sweep) ->
                val visibleGap = if (sweep > gap * 3) gap else 0f
                drawArc(slices[index].color, start - 90f + visibleGap / 2, max(sweep - visibleGap, 0.01f), false, topLeft, arcSize, style = stroke)
            }
        }
        hole()
    }
}
