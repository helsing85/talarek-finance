package app.helsing85.finance.core.domain

import app.helsing85.finance.core.domain.report.DatedRate
import app.helsing85.finance.core.domain.report.RateTable
import app.helsing85.finance.core.model.Currency
import app.helsing85.finance.core.model.CurrencyCode
import com.google.common.truth.Truth.assertThat
import java.math.BigDecimal
import java.time.LocalDate
import org.junit.Test

class TotalsTest {
    private val pln = Currency(CurrencyCode("PLN"), 2)
    private val eur = Currency(CurrencyCode("EUR"), 2)
    private val usd = Currency(CurrencyCode("USD"), 2)
    private val jpy = Currency(CurrencyCode("JPY"), 0)
    private val today = LocalDate.of(2026, 11, 10)

    private val rates = RateTable(
        listOf(
            DatedRate(LocalDate.of(2026, 11, 1), eur.code, pln.code, BigDecimal("4.25")),
            DatedRate(LocalDate.of(2026, 11, 9), eur.code, pln.code, BigDecimal("4.30")),
            DatedRate(LocalDate.of(2026, 11, 20), eur.code, pln.code, BigDecimal("9.99")),
            DatedRate(LocalDate.of(2026, 11, 2), pln.code, jpy.code, BigDecimal("40")),
        ),
    )

    @Test
    fun `the chosen currency wins while an account uses it, and otherwise the most used`() {
        val used = listOf(pln.code, eur.code, pln.code, eur.code)
        assertThat(defaultCurrency(eur.code, used)).isEqualTo(eur.code)
        assertThat(defaultCurrency(usd.code, used)).isEqualTo(eur.code)
        assertThat(defaultCurrency(null, used + pln.code)).isEqualTo(pln.code)
        assertThat(defaultCurrency(null, emptyList())).isNull()
    }

    @Test
    fun `balances convert at today's newest rate, in either direction`() {
        val total = convertedTotal(listOf(pln to 10_000L, eur to 1_000L, jpy to 4_000L), pln, rates, today)
        // 10.00 EUR at 4.30, and 4000 JPY at 1/40 PLN.
        assertThat(total).isEqualTo(ConvertedTotal(pln, 10_000 + 4_300 + 10_000))
        assertThat(convertedTotal(listOf(pln to 4_300L), eur, rates, today)).isEqualTo(ConvertedTotal(eur, 1_000))
    }

    @Test
    fun `a balance with no rate is left out and named`() {
        val total = convertedTotal(listOf(pln to 100L, usd to 500L, jpy to 1L), eur, rates, today)
        assertThat(total).isEqualTo(ConvertedTotal(eur, 23, setOf(usd.code, jpy.code)))
    }
}
