package app.helsing85.finance.core.designsystem

import com.google.common.truth.Truth.assertThat
import java.util.Locale
import org.junit.Test

class MoneyTest {
    @Test
    fun `shows the currency's own number of decimals`() {
        assertThat(formatMoney(123456, "USD", 2, Locale.US)).isEqualTo("$1,234.56")
        assertThat(formatMoney(-5, "USD", 2, Locale.US)).contains("0.05")
        assertThat(formatMoney(1234, "JPY", 0, Locale.US)).isEqualTo("¥1,234")
        assertThat(formatMoney(1234, "KWD", 3, Locale.US)).contains("1.234")
    }

    @Test
    fun `stays exact for amounts a double could not hold`() {
        assertThat(formatMoney(9007199254740993, "USD", 2, Locale.US)).contains("90,071,992,547,409.93")
    }

    @Test
    fun `follows the locale`() {
        val text = formatMoney(123456, "PLN", 2, Locale.forLanguageTag("pl-PL"))
        assertThat(text).contains("234,56")
        assertThat(text).contains("zł")
    }
}
