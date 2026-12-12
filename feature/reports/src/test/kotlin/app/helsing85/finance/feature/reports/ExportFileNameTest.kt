package app.helsing85.finance.feature.reports

import app.helsing85.finance.core.domain.report.DateRange
import com.google.common.truth.Truth.assertThat
import java.time.LocalDate
import java.time.LocalDateTime
import org.junit.Test

class ExportFileNameTest {
    private val range = DateRange(LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 31))
    private val now = LocalDateTime.of(2026, 10, 27, 14, 30, 45)

    @Test
    fun `the name takes the dates and the moment only when asked`() {
        assertThat(exportFileName("Budget", range, withRange = true, now = now)).isEqualTo("Budget 2026-10-01_2026-10-31 2026-10-27_14-30-45.csv")
        assertThat(exportFileName("Budget", range, withRange = true, now = null)).isEqualTo("Budget 2026-10-01_2026-10-31.csv")
        assertThat(exportFileName("Budget", range, withRange = false, now = now)).isEqualTo("Budget 2026-10-27_14-30-45.csv")
        assertThat(exportFileName(" Budget ", null, withRange = true, now = null)).isEqualTo("Budget.csv")
    }

    @Test
    fun `characters folders refuse become underscores`() {
        assertThat(exportFileName("A/B: C?", null, withRange = false, now = null)).isEqualTo("A_B_ C_.csv")
    }
}
