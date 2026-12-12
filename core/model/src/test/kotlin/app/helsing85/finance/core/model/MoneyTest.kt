package app.helsing85.finance.core.model

import com.google.common.truth.Truth.assertThat
import java.math.BigDecimal
import org.junit.Assert.assertThrows
import org.junit.Test

class MoneyTest {
    private val pln = CurrencyCode("PLN")
    private val eur = CurrencyCode("EUR")

    @Test
    fun `adds and subtracts in one currency`() {
        assertThat(Money(150, pln) + Money(-30, pln)).isEqualTo(Money(120, pln))
        assertThat(Money(150, pln) - Money(30, pln)).isEqualTo(Money(120, pln))
        assertThat(-Money(150, pln)).isEqualTo(Money(-150, pln))
    }

    @Test
    fun `refuses to mix currencies`() {
        assertThrows(IllegalArgumentException::class.java) { Money(1, pln) + Money(1, eur) }
        assertThrows(IllegalArgumentException::class.java) { Money(1, pln) - Money(1, eur) }
        assertThrows(IllegalArgumentException::class.java) { Money(1, pln) < Money(1, eur) }
    }

    @Test
    fun `refuses to overflow`() {
        assertThrows(ArithmeticException::class.java) { Money(Long.MAX_VALUE, pln) + Money(1, pln) }
        assertThrows(ArithmeticException::class.java) { Money(Long.MIN_VALUE, pln) - Money(1, pln) }
        assertThrows(ArithmeticException::class.java) { -Money(Long.MIN_VALUE, pln) }
    }

    @Test
    fun `converts by the currency's exponent`() {
        assertThat(Currency(pln, 2).toDecimal(1234)).isEqualTo(BigDecimal("12.34"))
        assertThat(Currency(CurrencyCode("JPY"), 0).toDecimal(1234)).isEqualTo(BigDecimal("1234"))
        assertThat(Currency(CurrencyCode("KWD"), 3).toDecimal(-1234)).isEqualTo(BigDecimal("-1.234"))
        assertThat(Currency(pln, 2).toMinor(BigDecimal("12.34"))).isEqualTo(1234)
        assertThat(Currency(pln, 2).toMinor(BigDecimal("12.3"))).isEqualTo(1230)
        assertThat(Currency(pln, 2).toMinor(BigDecimal("12.340"))).isEqualTo(1234)
    }

    @Test
    fun `refuses an amount it cannot hold exactly`() {
        assertThrows(ArithmeticException::class.java) { Currency(pln, 2).toMinor(BigDecimal("12.345")) }
        assertThrows(ArithmeticException::class.java) { Currency(pln, 2).toMinor(BigDecimal("1e30")) }
    }

    @Test
    fun `refuses an unsupported exponent`() {
        assertThrows(IllegalArgumentException::class.java) { Currency(pln, 5) }
        assertThrows(IllegalArgumentException::class.java) { Currency(pln, -1) }
    }
}
