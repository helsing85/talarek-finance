package app.helsing85.finance.core.domain

import app.helsing85.finance.core.model.Currency
import app.helsing85.finance.core.model.CurrencyCode
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class AmountInputTest {
    private val pln = Currency(CurrencyCode("PLN"), 2)
    private val jpy = Currency(CurrencyCode("JPY"), 0)
    private val kwd = Currency(CurrencyCode("KWD"), 3)

    private fun valid(minor: Long) = AmountInput.Valid(minor)

    @Test
    fun `reads both decimal separators exactly`() {
        assertThat(parseAmount("12.34", pln)).isEqualTo(valid(1234))
        assertThat(parseAmount("12,34", pln)).isEqualTo(valid(1234))
        assertThat(parseAmount("12", pln)).isEqualTo(valid(1200))
        assertThat(parseAmount("12.", pln)).isEqualTo(valid(1200))
        assertThat(parseAmount(".5", pln)).isEqualTo(valid(50))
        assertThat(parseAmount("0.07", pln)).isEqualTo(valid(7))
        assertThat(parseAmount("10.500", pln)).isEqualTo(valid(1050))
        assertThat(parseAmount("1.234", kwd)).isEqualTo(valid(1234))
        assertThat(parseAmount("500", jpy)).isEqualTo(valid(500))
    }

    @Test
    fun `accepts grouping that cannot be misread`() {
        assertThat(parseAmount("1 234,50", pln)).isEqualTo(valid(123450))
        assertThat(parseAmount("1 234.50", pln)).isEqualTo(valid(123450))
        assertThat(parseAmount("1,234.50", pln)).isEqualTo(valid(123450))
        assertThat(parseAmount("1.234,50", pln)).isEqualTo(valid(123450))
        assertThat(parseAmount("1,234,567.00", pln)).isEqualTo(valid(123456700))
    }

    @Test
    fun `a lone separator is decimal, so a grouped amount is refused rather than misread`() {
        assertThat(parseAmount("1,234", pln)).isEqualTo(AmountInput.TooManyDecimals)
        assertThat(parseAmount("1.5", jpy)).isEqualTo(AmountInput.TooManyDecimals)
        assertThat(parseAmount("1.001", pln)).isEqualTo(AmountInput.TooManyDecimals)
    }

    @Test
    fun `refuses anything else`() {
        assertThat(parseAmount("", pln)).isEqualTo(AmountInput.Empty)
        assertThat(parseAmount("   ", pln)).isEqualTo(AmountInput.Empty)
        listOf("abc", "-5", "+5", "1e3", ".", ",", "1.2.3", "1,2,3", "1,23.45", "1.234,5,6", "١٢").forEach {
            assertThat(parseAmount(it, pln)).isEqualTo(AmountInput.NotANumber)
        }
    }

    @Test
    fun `refuses amounts near the limit of what sums can hold`() {
        assertThat(parseAmount("10000000000000", pln)).isEqualTo(valid(MAX_INPUT_MINOR))
        assertThat(parseAmount("10000000000000.01", pln)).isEqualTo(AmountInput.TooLarge)
        assertThat(parseAmount("99999999999999999999999", pln)).isEqualTo(AmountInput.TooLarge)
    }

    @Test
    fun `a typed amount uses the language's decimal separator and reads back exactly`() {
        val polish = java.util.Locale.forLanguageTag("pl-PL")
        val amount = java.math.BigDecimal("1234.50")
        assertThat(typedDecimal(amount, polish)).isEqualTo("1234,50")
        assertThat(typedDecimal(amount, java.util.Locale.US)).isEqualTo("1234.50")
        assertThat(parseAmount(typedDecimal(amount, polish), pln)).isEqualTo(valid(123_450))
        assertThat(parseRate(typedDecimal(java.math.BigDecimal("4.2861"), polish))).isEqualTo(java.math.BigDecimal("4.2861"))
    }
}
