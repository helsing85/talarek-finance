package app.helsing85.finance.core.charts

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.sqrt

/**
 * Where each slice starts and how far it sweeps, in degrees clockwise from the top. Slices are sized by the absolute
 * value, so incomes and expenses share one donut. All zero means equal slices, since none is bigger.
 */
internal fun sliceSweeps(values: List<Double>): List<Pair<Float, Float>> {
    if (values.isEmpty()) return emptyList()
    val total = values.sumOf { abs(it) }
    var start = 0f
    return values.map { value ->
        val sweep = if (total == 0.0) 360f / values.size else (abs(value) / total * 360).toFloat()
        (start to sweep).also { start += sweep }
    }
}

/**
 * The slice under a tap at ([x], [y]) from the center, or null outside the ring between [inner] and [outer].
 * Angles count clockwise from the top, as in [sliceSweeps].
 */
internal fun sliceAt(x: Float, y: Float, inner: Float, outer: Float, sweeps: List<Pair<Float, Float>>): Int? {
    val distance = sqrt(x * x + y * y)
    if (distance < inner || distance > outer) return null
    var angle = Math.toDegrees(atan2(x.toDouble(), -y.toDouble())).toFloat()
    if (angle < 0) angle += 360f
    return sweeps.indexOfFirst { (start, sweep) -> angle >= start && angle < start + sweep }.takeIf { it >= 0 }
}
