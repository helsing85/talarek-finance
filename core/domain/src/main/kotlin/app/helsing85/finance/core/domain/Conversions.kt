package app.helsing85.finance.core.domain

import app.helsing85.finance.core.model.Currency
import app.helsing85.finance.core.model.CurrencyCode
import app.helsing85.finance.core.model.toDecimal
import java.math.BigDecimal
import java.math.RoundingMode

/**
 * Converts a legacy amount, always stored in hundredths, to [currency]'s minor units.
 * Throws [ArithmeticException] if the currency cannot hold it exactly, such as 100.50 JPY, so nothing is rounded away.
 */
fun legacyHundredthsToMinor(hundredths: Long, currency: Currency): Long =
    BigDecimal.valueOf(hundredths, 2).movePointRight(currency.exponent).longValueExact()

/** An exact exchange rate: one unit of [from] is worth [rate] units of [to]. */
data class ExchangeRate(val from: CurrencyCode, val to: CurrencyCode, val rate: BigDecimal) {
    init {
        require(rate.signum() > 0) { "An exchange rate must be positive, got $rate" }
    }

    /** The value of [minor] in [target]'s minor units. Conversion is the one place where money gets rounded. */
    fun convert(minor: Long, source: Currency, target: Currency, rounding: RoundingMode): Long {
        require(source.code == from && target.code == to) {
            "A $from/$to rate cannot convert ${source.code} to ${target.code}"
        }
        return source.toDecimal(minor)
            .multiply(rate)
            .movePointRight(target.exponent)
            .setScale(0, rounding)
            .longValueExact()
    }
}

/** The most decimals a typed rate may have. Bank tables give four to six; more is almost surely a typing mistake. */
const val MAX_RATE_DECIMALS = 8

private val RATE_TEXT = Regex("""\d+([.,]\d*)?|[.,]\d+""")

/**
 * A rate typed with a decimal point or comma, such as `4,3215`, without trailing zeros. Null if it is not a plain
 * positive number, has more than [MAX_RATE_DECIMALS] decimals, or is too large to be a rate.
 */
fun parseRate(text: String): BigDecimal? {
    val compact = text.filterNot(Char::isWhitespace)
    if (!RATE_TEXT.matches(compact)) return null
    val rate = BigDecimal(compact.replace(',', '.')).stripTrailingZeros()
    if (rate.signum() <= 0 || rate.scale() > MAX_RATE_DECIMALS || rate >= BigDecimal(1_000_000_000)) return null
    return if (rate.scale() < 0) rate.setScale(0) else rate
}

/** Decimals kept when a rate is worked out from others rather than typed or published. */
const val COMPUTED_RATE_DECIMALS = 6

/** [numerator] / [denominator], rounded half up to [COMPUTED_RATE_DECIMALS], without trailing zeros. Null if that is zero. */
fun divideRates(numerator: BigDecimal, denominator: BigDecimal): BigDecimal? {
    require(numerator.signum() > 0 && denominator.signum() > 0) { "Rates must be positive" }
    val result = numerator.divide(denominator, COMPUTED_RATE_DECIMALS, RoundingMode.HALF_UP).stripTrailingZeros()
    if (result.signum() == 0) return null
    return if (result.scale() < 0) result.setScale(0) else result
}

/** The rate in the other direction: if one EUR is 4.25 PLN, one PLN is 0.235294 EUR. Null if it rounds to zero. */
fun invertRate(rate: BigDecimal): BigDecimal? = divideRates(BigDecimal.ONE, rate)
