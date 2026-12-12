package app.helsing85.finance.core.domain

import app.helsing85.finance.core.domain.report.RateTable
import app.helsing85.finance.core.model.Currency
import app.helsing85.finance.core.model.CurrencyCode
import java.time.LocalDate

/**
 * The currency totals are shown in: the one chosen, while an account still uses it, or else the one most accounts use,
 * the first code winning a tie. Null without accounts.
 */
fun defaultCurrency(chosen: CurrencyCode?, accountCurrencies: List<CurrencyCode>): CurrencyCode? {
    if (chosen != null && chosen in accountCurrencies) return chosen
    return accountCurrencies.groupingBy { it }.eachCount().entries
        .sortedWith(compareByDescending<Map.Entry<CurrencyCode, Int>> { it.value }.thenBy { it.key.value })
        .firstOrNull()?.key
}

/** A sum in one currency. [missing] lists currencies left out because they have no rate into it on that day. */
data class ConvertedTotal(val currency: Currency, val minor: Long, val missing: Set<CurrencyCode> = emptySet())

/**
 * Adds up [balances], each in its own currency, in [target] at the rates in force on [date], with the same rules as
 * reports: the newest rate on or before the day, in either direction, never crossed through a third currency. A balance
 * without a rate is left out and named in [ConvertedTotal.missing], rather than counted one to one.
 */
fun convertedTotal(balances: List<Pair<Currency, Long>>, target: Currency, rates: RateTable, date: LocalDate): ConvertedTotal {
    var sum = 0L
    val missing = sortedSetOf<CurrencyCode>(compareBy { it.value })
    for ((currency, minor) in balances) {
        val converted = rates.convert(minor, currency, target, date)
        if (converted == null) missing += currency.code else sum = Math.addExact(sum, converted)
    }
    return ConvertedTotal(target, sum, missing)
}
