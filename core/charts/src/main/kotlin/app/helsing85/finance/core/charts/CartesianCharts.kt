package app.helsing85.finance.core.charts

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.patrykandpatrick.vico.compose.cartesian.CartesianChartHost
import com.patrykandpatrick.vico.compose.cartesian.CartesianDrawingContext
import com.patrykandpatrick.vico.compose.cartesian.Zoom
import com.patrykandpatrick.vico.compose.cartesian.axis.HorizontalAxis
import com.patrykandpatrick.vico.compose.cartesian.axis.VerticalAxis
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianChartModel
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianValueFormatter
import com.patrykandpatrick.vico.compose.cartesian.data.ColumnCartesianLayerModel
import com.patrykandpatrick.vico.compose.cartesian.data.LineCartesianLayerModel
import com.patrykandpatrick.vico.compose.cartesian.decoration.HorizontalLine
import com.patrykandpatrick.vico.compose.cartesian.layer.ColumnCartesianLayer
import com.patrykandpatrick.vico.compose.cartesian.layer.LineCartesianLayer
import com.patrykandpatrick.vico.compose.cartesian.layer.rememberColumnCartesianLayer
import com.patrykandpatrick.vico.compose.cartesian.layer.rememberLine
import com.patrykandpatrick.vico.compose.cartesian.layer.rememberLineCartesianLayer
import com.patrykandpatrick.vico.compose.cartesian.marker.CartesianMarker
import com.patrykandpatrick.vico.compose.cartesian.marker.ColumnCartesianLayerMarkerTarget
import com.patrykandpatrick.vico.compose.cartesian.marker.DefaultCartesianMarker
import com.patrykandpatrick.vico.compose.cartesian.marker.LineCartesianLayerMarkerTarget
import com.patrykandpatrick.vico.compose.cartesian.marker.rememberDefaultCartesianMarker
import com.patrykandpatrick.vico.compose.cartesian.rememberCartesianChart
import com.patrykandpatrick.vico.compose.cartesian.rememberVicoScrollState
import com.patrykandpatrick.vico.compose.cartesian.rememberVicoZoomState
import com.patrykandpatrick.vico.compose.common.DashedShape
import com.patrykandpatrick.vico.compose.common.Fill
import com.patrykandpatrick.vico.compose.common.Insets
import com.patrykandpatrick.vico.compose.common.Position
import com.patrykandpatrick.vico.compose.common.ProvideVicoTheme
import com.patrykandpatrick.vico.compose.common.component.LineComponent
import com.patrykandpatrick.vico.compose.common.component.rememberLineComponent
import com.patrykandpatrick.vico.compose.common.component.rememberShapeComponent
import com.patrykandpatrick.vico.compose.common.component.rememberTextComponent
import com.patrykandpatrick.vico.compose.common.data.ExtraStore
import com.patrykandpatrick.vico.compose.m3.common.rememberM3VicoTheme
import androidx.compose.foundation.shape.RoundedCornerShape

/*
 * Bar and line charts on Vico (Apache-2.0). They take a fixed model rather than Vico's model producer, so they draw
 * at once, also in screenshot tests. A whole range fits the width at first; pinching zooms in and dragging scrolls.
 * Pressing shows a marker with the exact value, formatted by the caller.
 */

@Immutable
data class ChartBar(val value: Double, val label: String)

@Immutable
data class ChartPoint(val x: Double, val y: Double)

/** A label in a rounded box, by default above the chart, as a press shows it. */
@Composable
private fun rememberMarker(
    labelPosition: DefaultCartesianMarker.LabelPosition = DefaultCartesianMarker.LabelPosition.Top,
    format: (List<CartesianMarker.Target>) -> String,
): DefaultCartesianMarker {
    val colors = MaterialTheme.colorScheme
    val label = rememberTextComponent(
        style = MaterialTheme.typography.labelMedium.copy(color = colors.inverseOnSurface),
        padding = Insets(8.dp, 4.dp, 8.dp, 4.dp),
        background = rememberShapeComponent(Fill(colors.inverseSurface), RoundedCornerShape(6.dp)),
    )
    val guideline = rememberLineComponent(Fill(colors.outline), 1.dp)
    val formatter = remember(format) { DefaultCartesianMarker.ValueFormatter { _, targets -> format(targets) } }
    return rememberDefaultCartesianMarker(label = label, valueFormatter = formatter, labelPosition = labelPosition, guideline = guideline)
}

@Composable
private fun rememberAxisFormatter(format: (Double) -> String) = remember(format) { CartesianValueFormatter { _, value, _ -> format(value) } }

/**
 * Columns from zero, [positiveColor] up and [negativeColor] down, with an optional dashed [average] line labelled
 * [averageLabel] at its right end. Pressing a column shows [formatMarker] of its index.
 */
@Composable
fun BarChart(
    bars: List<ChartBar>,
    average: Double?,
    averageLabel: String?,
    positiveColor: Color,
    negativeColor: Color,
    formatValue: (Double) -> String,
    formatMarker: (Int) -> String,
    description: String,
    modifier: Modifier = Modifier,
) {
    if (bars.isEmpty()) return
    val positive = rememberLineComponent(Fill(positiveColor), 16.dp)
    val negative = rememberLineComponent(Fill(negativeColor), 16.dp)
    val columns = remember(positive, negative) {
        object : ColumnCartesianLayer.ColumnProvider {
            override fun getColumn(entry: ColumnCartesianLayerModel.Entry, extraStore: ExtraStore): LineComponent =
                if (entry.y < 0) negative else positive

            override fun getWidestSeriesColumn(seriesKey: Any, seriesIndex: Int, extraStore: ExtraStore): LineComponent = positive
        }
    }
    val averageLine = rememberLineComponent(Fill(MaterialTheme.colorScheme.onSurface), 1.5.dp, DashedShape())
    val averageText = rememberTextComponent(
        style = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurface),
        padding = Insets(4.dp, 2.dp, 4.dp, 2.dp),
        background = rememberShapeComponent(Fill(MaterialTheme.colorScheme.surface.copy(alpha = 0.85f)), RoundedCornerShape(4.dp)),
    )
    val decorations = remember(average, averageLabel, averageLine, averageText) {
        listOfNotNull(
            average?.let { value ->
                HorizontalLine(
                    y = { value },
                    line = averageLine,
                    labelComponent = averageLabel?.let { averageText },
                    label = { averageLabel.orEmpty() },
                    horizontalLabelPosition = Position.Horizontal.End,
                )
            },
        )
    }
    val labels = remember(bars) { bars.map { it.label } }
    val bottomFormatter = remember(labels) { CartesianValueFormatter { _, x, _ -> labels.getOrElse(x.toInt()) { "" } } }
    // About one label per 60 dp of a phone's width: twelve months fit, years of them are thinned.
    val spacing = remember(bars.size) { maxOf(1, (bars.size + 11) / 12) }
    val marker = rememberMarker { targets ->
        val index = (targets.firstOrNull() as? ColumnCartesianLayerMarkerTarget)?.columns?.firstOrNull()?.entry?.x?.toInt()
        index?.let(formatMarker).orEmpty()
    }
    val model = remember(bars) { CartesianChartModel(ColumnCartesianLayerModel.build { series(bars.map { it.value }) }) }
    // A new number of months starts the chart afresh; see StepLineChart.
    key(bars.size) {
        ProvideVicoTheme(rememberM3VicoTheme()) {
            CartesianChartHost(
                chart = rememberCartesianChart(
                    rememberColumnCartesianLayer(columnProvider = columns),
                    startAxis = VerticalAxis.rememberStart(valueFormatter = rememberAxisFormatter(formatValue)),
                    bottomAxis = HorizontalAxis.rememberBottom(
                        valueFormatter = bottomFormatter,
                        itemPlacer = remember(spacing) { HorizontalAxis.ItemPlacer.aligned(spacing = { spacing }) },
                        guideline = null,
                    ),
                    marker = marker,
                    decorations = decorations,
                ),
                model = model,
                modifier = modifier.semantics { contentDescription = description },
                scrollState = rememberVicoScrollState(),
                zoomState = rememberVicoZoomState(initialZoom = Zoom.Content, minZoom = Zoom.Content),
            )
        }
    }
}

/**
 * The points of a running total that stays at [opening] until the first point and holds its last value to [xTo]: one
 * for every whole day from [xFrom] to [xTo], each the total as that day ends, so that a press can stop on any day and
 * not only on days with entries (the user's wish, 2026-11-20). [today] and points between whole days are kept as well.
 * At a day's resolution the opening on a day that has entries could not be seen anyway.
 */
internal fun stepPoints(opening: Double, points: List<ChartPoint>, xFrom: Double, xTo: Double, today: Double?): List<ChartPoint> {
    val given = sortedMapOf(xFrom to opening)
    points.forEach { given[it.x] = it.y }
    fun totalAt(x: Double) = given.headMap(x + 0.5).values.last()
    val all = sortedMapOf<Double, Double>()
    var day = xFrom
    while (day <= xTo) {
        all[day] = totalAt(day)
        day += 1.0
    }
    given.forEach { (x, y) -> if (x in xFrom..xTo) all[x] = y }
    if (today != null && today > xFrom && today < xTo && today !in all) all[today] = totalAt(today)
    if (xTo !in all) all[xTo] = totalAt(xTo)
    return all.map { (x, y) -> ChartPoint(x, y) }
}

/** Draws each change as a step: across at the old value, then up or down to the new one. */
private object StepInterpolator : LineCartesianLayer.Interpolator {
    override fun interpolate(context: CartesianDrawingContext, path: Path, points: List<Offset>, visibleIndexRange: IntRange) {
        for (index in visibleIndexRange) {
            val point = points[index]
            if (index == visibleIndexRange.first) {
                path.moveTo(point.x, point.y)
            } else {
                path.lineTo(point.x, points[index - 1].y)
                path.lineTo(point.x, point.y)
            }
        }
    }

    override val visiblePadding: Int? get() = 1
}

/**
 * A running total as steps, from [opening] at [xFrom] to [xTo], with the area to zero tinted. [markX],
 * such as today, keeps a marker showing the total there; pressing anywhere shows [formatMarker] of that point.
 */
@Composable
fun StepLineChart(
    opening: Double,
    points: List<ChartPoint>,
    xFrom: Double,
    xTo: Double,
    lineColor: Color,
    formatValue: (Double) -> String,
    formatX: (Double) -> String,
    formatMarker: (x: Double, y: Double) -> String,
    description: String,
    modifier: Modifier = Modifier,
    markX: Double? = null,
) {
    val series = remember(opening, points, xFrom, xTo, markX) { stepPoints(opening, points, xFrom, xTo, markX) }
    val model = remember(series) {
        CartesianChartModel(LineCartesianLayerModel.build { series(x = series.map { it.x }, y = series.map { it.y }) })
    }
    val line = LineCartesianLayer.rememberLine(
        fill = remember(lineColor) { LineCartesianLayer.LineFill.single(Fill(lineColor)) },
        areaFill = remember(lineColor) { LineCartesianLayer.AreaFill.single(Fill(lineColor.copy(alpha = 0.15f))) },
        interpolator = StepInterpolator,
    )
    val format = { targets: List<CartesianMarker.Target> ->
        val entry = (targets.firstOrNull() as? LineCartesianLayerMarkerTarget)?.points?.firstOrNull()?.entry
        entry?.let { formatMarker(it.x, it.y) }.orEmpty()
    }
    val marker = rememberMarker(format = format)
    // Today's label stays below the chart, so that a press, labelled above, never covers it.
    val todayMarker = rememberMarker(DefaultCartesianMarker.LabelPosition.Bottom, format)
    val bottomFormatter = remember(formatX) { CartesianValueFormatter { _, x, _ -> formatX(x) } }
    // Vico keeps its scroll, zoom and marker state when the model changes, and after a new range that state belongs to
    // the old one: a drag then showed no marker. A new range starts the chart afresh, as opening the report does.
    key(xFrom, xTo) {
        ProvideVicoTheme(rememberM3VicoTheme()) {
            CartesianChartHost(
                chart = rememberCartesianChart(
                    rememberLineCartesianLayer(LineCartesianLayer.LineProvider.series(line)),
                    startAxis = VerticalAxis.rememberStart(valueFormatter = rememberAxisFormatter(formatValue)),
                    bottomAxis = HorizontalAxis.rememberBottom(
                        valueFormatter = bottomFormatter,
                        itemPlacer = remember { HorizontalAxis.ItemPlacer.extremes() },
                        guideline = null,
                    ),
                    marker = marker,
                    persistentMarkers = markX?.takeIf { it in series.map(ChartPoint::x) }?.let { x -> { _ -> todayMarker at x } },
                ),
                model = model,
                modifier = modifier.semantics { contentDescription = description },
                scrollState = rememberVicoScrollState(),
                zoomState = rememberVicoZoomState(initialZoom = Zoom.Content, minZoom = Zoom.Content),
            )
        }
    }
}
