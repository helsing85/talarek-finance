package app.helsing85.finance.feature.datatools

import app.helsing85.finance.core.domain.report.DateRange
import com.google.common.truth.Truth.assertThat
import java.time.LocalDate
import org.junit.Test

class ExportPeriodTest {
    private fun d(text: String) = LocalDate.parse(text)
    private val today = d("2028-02-29")
    private val span = DateRange(d("2012-04-23"), d("2028-03-15"))

    @Test
    fun `each period's dates`() {
        assertThat(ExportPeriod.TODAY.range(today, span)).isEqualTo(DateRange(today, today))
        assertThat(ExportPeriod.YESTERDAY.range(today, span)).isEqualTo(DateRange(d("2028-02-28"), d("2028-02-28")))
        assertThat(ExportPeriod.LAST_7_DAYS.range(today, span)).isEqualTo(DateRange(d("2028-02-23"), today))
        assertThat(ExportPeriod.LAST_30_DAYS.range(today, span)).isEqualTo(DateRange(d("2028-01-31"), today))
        assertThat(ExportPeriod.EVERYTHING.range(today, span)).isEqualTo(span)
    }

    @Test
    fun `everything without transactions is today alone`() {
        assertThat(ExportPeriod.EVERYTHING.range(today, null)).isEqualTo(DateRange(today, today))
    }

    @Test
    fun `a preset fills in both dates, which stay editable`() {
        val filled = ExportForm.initial(today).withPeriod(ExportPeriod.LAST_7_DAYS, today, null)
        assertThat(filled.from to filled.to).isEqualTo(d("2028-02-23") to today)
        assertThat(filled.copy(from = d("2028-02-10")).from).isEqualTo(d("2028-02-10"))
    }
}
