package app.helsing85.finance.core.domain

import app.helsing85.finance.core.model.Currency
import app.helsing85.finance.core.model.CurrencyCode
import com.google.common.truth.Truth.assertThat
import java.math.BigDecimal
import java.math.RoundingMode
import org.junit.Assert.assertThrows
import org.junit.Test

class ConversionsTest {
    private val pln = Currency(CurrencyCode("PLN"), 2)
    private val eur = Currency(CurrencyCode("EUR"), 2)
    private val jpy = Currency(CurrencyCode("JPY"), 0)
    private val kwd = Currency(CurrencyCode("KWD"), 3)

    @Test
    fun `rescales legacy hundredths to each currency`() {
        assertThat(legacyHundredthsToMinor(-1234, pln)).isEqualTo(-1234)
        assertThat(legacyHundredthsToMinor(12300, jpy)).isEqualTo(123)
        assertThat(legacyHundredthsToMinor(1234, kwd)).isEqualTo(12340)
    }

    @Test
    fun `refuses a legacy amount the currency cannot hold`() {
        assertThrows(ArithmeticException::class.java) { legacyHundredthsToMinor(10050, jpy) }
        assertThrows(ArithmeticException::class.java) { legacyHundredthsToMinor(Long.MAX_VALUE, kwd) }
    }

    @Test
    fun `converts between currencies with different exponents`() {
        val rate = ExchangeRate(eur.code, jpy.code, BigDecimal("160.5"))
        assertThat(rate.convert(200, eur, jpy, RoundingMode.HALF_EVEN)).isEqualTo(321)
    }

    @Test
    fun `the caller chooses how a conversion rounds`() {
        val rate = ExchangeRate(eur.code, pln.code, BigDecimal("4.25"))
        assertThat(rate.convert(10, eur, pln, RoundingMode.HALF_EVEN)).isEqualTo(42)
        assertThat(rate.convert(10, eur, pln, RoundingMode.HALF_UP)).isEqualTo(43)
    }

    @Test
    fun `a rate only converts its own pair`() {
        val rate = ExchangeRate(eur.code, pln.code, BigDecimal("4.25"))
        assertThrows(IllegalArgumentException::class.java) { rate.convert(10, pln, eur, RoundingMode.HALF_EVEN) }
    }

    @Test
    fun `a rate must be positive`() {
        assertThrows(IllegalArgumentException::class.java) { ExchangeRate(eur.code, pln.code, BigDecimal.ZERO) }
        assertThrows(IllegalArgumentException::class.java) { ExchangeRate(eur.code, pln.code, BigDecimal("-1")) }
    }

    @Test
    fun `a typed rate takes either decimal separator and keeps every digit`() {
        assertThat(parseRate(" 4,3215 ")).isEqualTo(BigDecimal("4.3215"))
        assertThat(parseRate("4.32150")).isEqualTo(BigDecimal("4.3215"))
        assertThat(parseRate("100")).isEqualTo(BigDecimal("100"))
        assertThat(parseRate(".5")).isEqualTo(BigDecimal("0.5"))
        assertThat(parseRate("0.00000001")).isEqualTo(BigDecimal("0.00000001"))
    }

    @Test
    fun `a typed rate must be a plain positive number of sensible size`() {
        listOf("", "0", "0,000", "-1", "1,234.5", "1e3", "abc", "0.000000001", "1000000000").forEach {
            assertThat(parseRate(it)).isNull()
        }
    }

    @Test
    fun `a rate inverts to six decimals, rounded half up`() {
        assertThat(invertRate(BigDecimal("4.25"))).isEqualTo(BigDecimal("0.235294"))
        assertThat(invertRate(BigDecimal("0.25"))).isEqualTo(BigDecimal("4"))
        assertThat(invertRate(BigDecimal("3"))).isEqualTo(BigDecimal("0.333333"))
        assertThat(invertRate(BigDecimal("1.5"))).isEqualTo(BigDecimal("0.666667"))
        assertThat(invertRate(BigDecimal("10000000"))).isNull()
    }

    @Test
    fun `a cross rate divides two rates against a third currency`() {
        // One EUR is 4.25 PLN and one USD is 3.9 PLN, so one EUR is 1.089744 USD.
        assertThat(divideRates(BigDecimal("4.25"), BigDecimal("3.9"))).isEqualTo(BigDecimal("1.089744"))
    }
}
