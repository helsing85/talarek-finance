package app.helsing85.finance.core.domain.report

import app.helsing85.finance.core.model.Currency
import app.helsing85.finance.core.model.CurrencyCode
import app.helsing85.finance.core.model.toDecimal
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate

/** A stored rate: on [date], one [from] was worth [rate] [to]. */
data class DatedRate(val date: LocalDate, val from: CurrencyCode, val to: CurrencyCode, val rate: BigDecimal) {
    init {
        require(rate.signum() > 0) { "An exchange rate must be positive, got $rate" }
        require(from != to) { "A rate needs two currencies, got $from twice" }
    }
}

/**
 * Converts amounts for reports with the rate in force on a day: the newest stored rate of the pair dated on or before
 * that day, in either direction, as the old app's reports do. A rate stored the other way round is divided by rather
 * than inverted first, so no precision is lost. Rates are never crossed through a third currency.
 */
class RateTable(rates: Iterable<DatedRate>) {
    private class Entry(val date: LocalDate, val rate: BigDecimal, val inverse: Boolean)

    private val byPair: Map<Pair<CurrencyCode, CurrencyCode>, List<Entry>> = buildMap<Pair<CurrencyCode, CurrencyCode>, MutableList<Entry>> {
        for (rate in rates) {
            getOrPut(rate.from to rate.to) { mutableListOf() } += Entry(rate.date, rate.rate, inverse = false)
            getOrPut(rate.to to rate.from) { mutableListOf() } += Entry(rate.date, rate.rate, inverse = true)
        }
    }.mapValues { (_, entries) -> entries.sortedBy { it.date } }

    /**
     * [minor] of [source] in [target]'s minor units on [date], rounded half away from zero. Null when the pair has no
     * rate on or before that day.
     */
    fun convert(minor: Long, source: Currency, target: Currency, date: LocalDate): Long? {
        if (source.code == target.code) return minor
        val entries = byPair[source.code to target.code] ?: return null
        val entry = latestOnOrBefore(entries, date) ?: return null
        val amount = source.toDecimal(minor)
        val converted = if (entry.inverse) {
            amount.divide(entry.rate, target.exponent, RoundingMode.HALF_UP)
        } else {
            amount.multiply(entry.rate).setScale(target.exponent, RoundingMode.HALF_UP)
        }
        return converted.movePointRight(target.exponent).longValueExact()
    }

    /**
     * The newest rate on or before [date] of [target] for one [source], with the day it is for: stored either way
     * round, and turned around when it was stored the other way. Null when the pair has none by then.
     */
    fun latest(source: CurrencyCode, target: CurrencyCode, date: LocalDate): RateOn? {
        val entry = byPair[source to target]?.let { latestOnOrBefore(it, date) } ?: return null
        val rate = if (entry.inverse) app.helsing85.finance.core.domain.invertRate(entry.rate) ?: return null else entry.rate
        return RateOn(rate, entry.date)
    }

    /** The database holds at most one rate per day and pair, in either direction, so the newest is unambiguous. */
    private fun latestOnOrBefore(entries: List<Entry>, date: LocalDate): Entry? {
        var low = 0
        var high = entries.size - 1
        var found = -1
        while (low <= high) {
            val middle = (low + high) ushr 1
            if (entries[middle].date <= date) {
                found = middle
                low = middle + 1
            } else {
                high = middle - 1
            }
        }
        return if (found < 0) null else entries[found]
    }
}

/** A rate and the day it is for. */
data class RateOn(val rate: BigDecimal, val date: LocalDate)
