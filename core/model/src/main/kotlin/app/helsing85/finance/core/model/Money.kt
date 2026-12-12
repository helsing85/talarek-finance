package app.helsing85.finance.core.model

import java.math.BigDecimal

/**
 * An exact amount in a currency's minor units. Arithmetic refuses to mix currencies and throws
 * [ArithmeticException] on overflow rather than wrapping around.
 */
data class Money(val minor: Long, val currency: CurrencyCode) : Comparable<Money> {
    operator fun plus(other: Money): Money = Money(Math.addExact(minor, sameCurrency(other).minor), currency)

    operator fun minus(other: Money): Money = Money(Math.subtractExact(minor, sameCurrency(other).minor), currency)

    operator fun unaryMinus(): Money = Money(Math.negateExact(minor), currency)

    override fun compareTo(other: Money): Int = minor.compareTo(sameCurrency(other).minor)

    private fun sameCurrency(other: Money): Money {
        require(other.currency == currency) { "Cannot combine $currency with ${other.currency}" }
        return other
    }
}

/** The major-unit value of [minor]: 1234 with exponent 2 is 12.34. */
fun Currency.toDecimal(minor: Long): BigDecimal = BigDecimal.valueOf(minor, exponent)

/** Minor units of [amount]. Throws [ArithmeticException] if it has more decimals than this currency or overflows. */
fun Currency.toMinor(amount: BigDecimal): Long = amount.movePointRight(exponent).longValueExact()
