package app.helsing85.finance.core.domain.report

import app.helsing85.finance.core.model.CurrencyCode
import com.google.common.truth.Truth.assertThat
import java.math.BigDecimal
import java.time.LocalDate
import org.junit.Test

class RateTableLatestTest {
    private val eur = CurrencyCode("EUR")
    private val pln = CurrencyCode("PLN")
    private val day = LocalDate.of(2026, 11, 19)
    private val table = RateTable(
        listOf(
            DatedRate(day.minusDays(10), eur, pln, BigDecimal("4.20")),
            DatedRate(day, eur, pln, BigDecimal("4.25")),
        ),
    )

    @Test
    fun `the newest rate by the day is found as stored`() {
        assertThat(table.latest(eur, pln, day)).isEqualTo(RateOn(BigDecimal("4.25"), day))
        assertThat(table.latest(eur, pln, day.minusDays(1))).isEqualTo(RateOn(BigDecimal("4.20"), day.minusDays(10)))
    }

    @Test
    fun `a rate stored the other way round is turned around`() {
        val found = table.latest(pln, eur, day)!!
        assertThat(found.date).isEqualTo(day)
        assertThat(found.rate.multiply(BigDecimal("4.25")).setScale(6, java.math.RoundingMode.HALF_UP)).isEqualTo(BigDecimal("1.000000"))
    }

    @Test
    fun `no rate before the first one`() {
        assertThat(table.latest(eur, pln, day.minusDays(30))).isNull()
    }
}
