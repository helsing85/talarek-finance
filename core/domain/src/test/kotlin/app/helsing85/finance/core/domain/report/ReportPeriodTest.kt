package app.helsing85.finance.core.domain.report

import com.google.common.truth.Truth.assertThat
import java.time.LocalDate
import org.junit.Test

class ReportPeriodTest {
    private val today = LocalDate.of(2024, 2, 10)

    private fun range(code: String) = ReportPeriod.fromCode(code).range(today).let { it.start.toString() to it.end.toString() }

    @Test
    fun `calendar periods follow today`() {
        assertThat(range("M0")).isEqualTo("2024-02-01" to "2024-02-29")
        assertThat(range("M-1")).isEqualTo("2024-01-01" to "2024-01-31")
        assertThat(range("Y0")).isEqualTo("2024-01-01" to "2024-12-31")
        assertThat(range("y-1")).isEqualTo("2023-01-01" to "2023-12-31")
    }

    @Test
    fun `a range of days stays relative to today`() {
        assertThat(range("D-35:35")).isEqualTo("2024-01-06" to "2024-03-16")
        assertThat(range("D0:0")).isEqualTo("2024-02-10" to "2024-02-10")
    }

    @Test
    fun `custom dates are fixed`() {
        assertThat(range("C2020-01-05:2020-03-01")).isEqualTo("2020-01-05" to "2020-03-01")
    }

    @Test
    fun `every period writes the code it was read from`() {
        listOf("M0", "M-1", "Y0", "Y-1", "D-35:35", "D3:14", "C2020-01-05:2020-03-01").forEach {
            assertThat(ReportPeriod.fromCode(it).code).isEqualTo(it)
        }
    }

    @Test
    fun `anything unreadable is this month`() {
        listOf(null, "", "X", "D5:1", "C2020-13-01:2020-01-01", "C2020-03-01:2020-01-01").forEach {
            assertThat(ReportPeriod.fromCode(it)).isEqualTo(ReportPeriod.ThisMonth)
        }
    }

    @Test
    fun `new reports start with the old app's periods`() {
        assertThat(ReportType.CASH_FLOW.defaultPeriod.code).isEqualTo("D-35:35")
        assertThat(ReportType.MONTHLY.defaultPeriod).isEqualTo(ReportPeriod.ThisYear)
        assertThat(ReportType.BY_PAYEE.defaultPeriod).isEqualTo(ReportPeriod.ThisMonth)
    }

    @Test
    fun `report types read their stored codes, unknown ones as by category`() {
        ReportType.entries.forEach { assertThat(ReportType.fromCode(it.code.lowercase())).isEqualTo(it) }
        assertThat(ReportType.fromCode("Nonsense")).isEqualTo(ReportType.BY_CATEGORY)
        assertThat(ReportType.entries.count { it.isSummary }).isEqualTo(8)
    }
}
