package app.helsing85.finance.core.charts

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class ChartMathTest {
    @Test
    fun `slices share the circle by absolute value`() {
        assertThat(sliceSweeps(listOf(300.0, -100.0))).containsExactly(0f to 270f, 270f to 90f).inOrder()
        assertThat(sliceSweeps(listOf(0.0, 0.0))).containsExactly(0f to 180f, 180f to 180f).inOrder()
        assertThat(sliceSweeps(emptyList())).isEmpty()
    }

    @Test
    fun `a tap finds the slice under it, only on the ring`() {
        val sweeps = sliceSweeps(listOf(1.0, 1.0, 1.0, 1.0))
        assertThat(sliceAt(10f, -90f, 80f, 100f, sweeps)).isEqualTo(0)
        assertThat(sliceAt(90f, 10f, 80f, 100f, sweeps)).isEqualTo(1)
        assertThat(sliceAt(-10f, 90f, 80f, 100f, sweeps)).isEqualTo(2)
        assertThat(sliceAt(-90f, -10f, 80f, 100f, sweeps)).isEqualTo(3)
        assertThat(sliceAt(0f, 0f, 80f, 100f, sweeps)).isNull()
        assertThat(sliceAt(0f, -120f, 80f, 100f, sweeps)).isNull()
    }

    @Test
    fun `a running total has a point for every day, starting at the opening and holding to the end`() {
        val points = stepPoints(100.0, listOf(ChartPoint(12.0, 80.0), ChartPoint(15.0, 95.0)), xFrom = 10.0, xTo = 20.0, today = 13.0)
        assertThat(points.map { it.x }).containsExactlyElementsIn((10..20).map { it.toDouble() }).inOrder()
        assertThat(points.map { it.y }).containsExactly(100.0, 100.0, 80.0, 80.0, 80.0, 95.0, 95.0, 95.0, 95.0, 95.0, 95.0).inOrder()
        assertThat(stepPoints(5.0, emptyList(), 10.0, 12.0, today = 30.0)).containsExactly(ChartPoint(10.0, 5.0), ChartPoint(11.0, 5.0), ChartPoint(12.0, 5.0)).inOrder()
        assertThat(stepPoints(5.0, listOf(ChartPoint(10.0, 6.0), ChartPoint(12.0, 7.0)), 10.0, 12.0, today = 10.0))
            .containsExactly(ChartPoint(10.0, 6.0), ChartPoint(11.0, 6.0), ChartPoint(12.0, 7.0)).inOrder()
    }
}
