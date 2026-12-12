package app.helsing85.finance.core.domain

import app.helsing85.finance.core.model.Currency
import app.helsing85.finance.core.model.toMinor
import java.math.BigDecimal

sealed interface AmountInput {
    /** [minor] is never negative: whether money comes or goes is chosen separately. */
    data class Valid(val minor: Long) : AmountInput

    data object Empty : AmountInput

    data object NotANumber : AmountInput

    /** More decimals than the currency has, such as 1.5 JPY. Nothing gets rounded away. */
    data object TooManyDecimals : AmountInput

    data object TooLarge : AmountInput
}

/**
 * The largest amount accepted from a person, in minor units. SQLite raises an error when a sum overflows, which would
 * break every screen showing the account, so a typing mistake must stay far away from that limit.
 */
const val MAX_INPUT_MINOR = 1_000_000_000_000_000L

private val PLAIN = Regex("""\d*[.,]?\d*""")
private val GROUPED_COMMAS = Regex("""\d{1,3}(,\d{3})+(\.\d*)?""")
private val GROUPED_POINTS = Regex("""\d{1,3}(\.\d{3})+(,\d*)?""")

/**
 * Reads an amount typed in either number style. One separator is always the decimal one, so `1,234` is 1.234 and a
 * two-decimal currency refuses it instead of reading 1234. Grouping is accepted only next to a decimal separator or
 * with spaces, as in `1,234.50` and `1 234,50`.
 */
fun parseAmount(text: String, currency: Currency): AmountInput {
    val compact = text.filterNot { it.isWhitespace() || it == ' ' || it == ' ' }
    if (compact.isEmpty()) return AmountInput.Empty
    if (compact.none(Char::isDigit) || compact.any { it !in "0123456789.," }) return AmountInput.NotANumber
    val plain = when {
        '.' in compact && ',' in compact -> when {
            GROUPED_COMMAS.matches(compact) -> compact.replace(",", "")
            GROUPED_POINTS.matches(compact) -> compact.replace(".", "").replace(',', '.')
            else -> return AmountInput.NotANumber
        }
        PLAIN.matches(compact) -> compact.replace(',', '.')
        else -> return AmountInput.NotANumber
    }
    val minor = try {
        currency.toMinor(BigDecimal(plain))
    } catch (_: ArithmeticException) {
        val tooLarge = BigDecimal(plain).movePointRight(currency.exponent) > BigDecimal.valueOf(Long.MAX_VALUE)
        return if (tooLarge) AmountInput.TooLarge else AmountInput.TooManyDecimals
    }
    return if (minor > MAX_INPUT_MINOR) AmountInput.TooLarge else AmountInput.Valid(minor)
}

/**
 * [value] as a person would type it in [locale]: every digit, no grouping, and the locale's decimal separator, such as
 * 12,50 in Polish. [parseAmount] and [parseRate] read it back in either style.
 */
fun typedDecimal(value: BigDecimal, locale: java.util.Locale = java.util.Locale.getDefault()): String =
    value.toPlainString().replace('.', java.text.DecimalFormatSymbols.getInstance(locale).decimalSeparator)
