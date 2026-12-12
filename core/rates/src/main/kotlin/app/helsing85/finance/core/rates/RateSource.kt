package app.helsing85.finance.core.rates

import app.helsing85.finance.core.model.CurrencyCode
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth

/** What asking for a rate gave. */
sealed interface RateLookup {
    /** One unit of the first currency is worth [rate] units of the second, as published on [effectiveDate]. */
    data class Found(val rate: BigDecimal, val effectiveDate: LocalDate, val source: String) : RateLookup

    /** No source covers this pair of currencies. */
    data object Unsupported : RateLookup

    /** A source covers the pair, but had no rate on or shortly before the date. */
    data object NotPublished : RateLookup

    /** No source could be reached, or one answered with something unreadable. */
    data object Unavailable : RateLookup
}

/** What asking for many months at once gave. */
sealed interface MonthEndLookup {
    /** The last rate published in each month that had one, oldest first. A month without any is left out. */
    data class Found(val rates: List<RateLookup.Found>) : MonthEndLookup

    data object Unsupported : MonthEndLookup

    data object Unavailable : MonthEndLookup
}

/**
 * Somewhere published exchange rates come from, such as a central bank. A new source only has to implement this and
 * be added to the list given to [RateSources].
 */
interface RateSource {
    /** A short name to show, such as `NBP`. */
    val name: String

    /** Whether this source can ever give a rate between the two, before asking it. */
    fun supports(from: CurrencyCode, to: CurrencyCode): Boolean

    /**
     * The rate in force on [date]: the one published that day, or else the latest before it, since banks publish
     * none on weekends and holidays. Must not throw for network trouble; that is [RateLookup.Unavailable].
     */
    suspend fun rateOn(date: LocalDate, from: CurrencyCode, to: CurrencyCode): RateLookup

    /**
     * The last rate published in each month from [first] to [last]. This asks [rateOn] once a month, so any source
     * has it; a source that can send a long stretch in one answer should do that instead.
     */
    suspend fun monthEndRates(first: YearMonth, last: YearMonth, from: CurrencyCode, to: CurrencyCode): MonthEndLookup {
        if (!supports(from, to)) return MonthEndLookup.Unsupported
        val found = mutableListOf<RateLookup.Found>()
        var month = first
        while (month <= last) {
            when (val result = rateOn(month.atEndOfMonth(), from, to)) {
                // A rate from an earlier month belongs to that month, which has its own turn.
                is RateLookup.Found -> if (YearMonth.from(result.effectiveDate) == month) found += result
                RateLookup.Unavailable -> return MonthEndLookup.Unavailable
                RateLookup.NotPublished, RateLookup.Unsupported -> Unit
            }
            month = month.plusMonths(1)
        }
        return MonthEndLookup.Found(found)
    }
}

/** Asks [sources] in order and gives the first rate found. */
class RateSources(val sources: List<RateSource>) {
    /** Names of the sources that could give a rate between the two, in the order they are asked. */
    fun namesFor(from: CurrencyCode, to: CurrencyCode): List<String> = sources.filter { it.supports(from, to) }.map { it.name }

    suspend fun rateOn(date: LocalDate, from: CurrencyCode, to: CurrencyCode): RateLookup {
        val asked = sources.filter { it.supports(from, to) }
        if (asked.isEmpty()) return RateLookup.Unsupported
        var unavailable = false
        for (source in asked) {
            when (val result = source.rateOn(date, from, to)) {
                is RateLookup.Found -> return result
                RateLookup.Unavailable -> unavailable = true
                RateLookup.NotPublished, RateLookup.Unsupported -> Unit
            }
        }
        // A source that could not be reached might have had the rate, so say that rather than that none exists.
        return if (unavailable) RateLookup.Unavailable else RateLookup.NotPublished
    }

    /** Month-end rates from the first source that can give any; an empty list if none had a rate. */
    suspend fun monthEndRates(first: YearMonth, last: YearMonth, from: CurrencyCode, to: CurrencyCode): MonthEndLookup {
        val asked = sources.filter { it.supports(from, to) }
        if (asked.isEmpty()) return MonthEndLookup.Unsupported
        var unavailable = false
        for (source in asked) {
            when (val result = source.monthEndRates(first, last, from, to)) {
                is MonthEndLookup.Found -> if (result.rates.isNotEmpty()) return result
                MonthEndLookup.Unavailable -> unavailable = true
                MonthEndLookup.Unsupported -> Unit
            }
        }
        return if (unavailable) MonthEndLookup.Unavailable else MonthEndLookup.Found(emptyList())
    }
}
