package app.helsing85.finance.feature.transactions

import androidx.compose.runtime.Immutable
import app.helsing85.finance.core.domain.report.ReportPeriod
import app.helsing85.finance.core.model.TransactionStatus
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import kotlinx.coroutines.flow.MutableStateFlow

/** Where typed words are looked for. The order is the order of a hit's texts and of the sheet's chips. */
enum class SearchField { PAYEE, MEMO, CATEGORY, PROJECT }

/** What a result is: a transfer by its kind, otherwise an expense or an income by its sign. */
enum class SearchKind { EXPENSE, INCOME, TRANSFER }

/**
 * The advanced search's choices. Empty sets and blank texts mean no limit; [fields] starts with all of them, which is
 * the plain search. [accounts] applies only to a search over every account.
 */
@Immutable
data class SearchOptions(
    val fields: Set<SearchField> = SearchField.entries.toSet(),
    val amountFrom: String = "",
    val amountTo: String = "",
    val kinds: Set<SearchKind> = emptySet(),
    val period: ReportPeriod? = null,
    val accounts: Set<Long> = emptySet(),
    val statuses: Set<TransactionStatus> = emptySet(),
) {
    val limitsFields: Boolean get() = fields.size < SearchField.entries.size
    val limitsAmount: Boolean get() = amountFrom.isNotBlank() || amountTo.isNotBlank()

    /** Whether something besides the words picks results, so that results show with no words typed. */
    fun narrows(withAccounts: Boolean): Boolean =
        limitsAmount || kinds.isNotEmpty() || period != null || statuses.isNotEmpty() || (withAccounts && accounts.isNotEmpty())

    /** The number of filters on, for the badge on the search field. */
    fun activeCount(withAccounts: Boolean): Int = listOf(
        limitsFields, limitsAmount, kinds.isNotEmpty(), period != null, statuses.isNotEmpty(), withAccounts && accounts.isNotEmpty(),
    ).count { it }
}

/**
 * The search's choices, kept while the app runs so that search opens again with them, and never written to settings,
 * so they are gone once the app is closed (the user's choice, 2026-12-11).
 */
@javax.inject.Singleton
class SearchOptionsHolder @javax.inject.Inject constructor() {
    val options = MutableStateFlow(SearchOptions())
}

/** A typed bound of the amount: a number without sign, with a dot or a comma; null if it cannot be read. */
internal fun parseBound(text: String): BigDecimal? {
    val bare = text.filterNot { it.isWhitespace() || it == ' ' || it == ' ' }.replace(',', '.')
    if (bare.isEmpty()) return null
    return bare.toBigDecimalOrNull()?.abs()
}

/** Whether a typed bound is there but cannot be read, to mark its field. */
internal fun badBound(text: String): Boolean = text.isNotBlank() && parseBound(text) == null

/** The amount range in each currency's minor units, worked out once per exponent. Inclusive, exact. */
private class AmountRange(from: String, to: String) {
    private val low = parseBound(from)
    private val high = parseBound(to)
    private val lows = HashMap<Int, Long?>()
    private val highs = HashMap<Int, Long?>()

    val limits: Boolean get() = low != null || high != null

    fun contains(minor: Long, exponent: Int): Boolean {
        val size = if (minor == Long.MIN_VALUE) Long.MAX_VALUE else kotlin.math.abs(minor)
        val min = lows.getOrPut(exponent) { low?.movePointRight(exponent)?.setScale(0, RoundingMode.CEILING)?.toLongClamped() }
        val max = highs.getOrPut(exponent) { high?.movePointRight(exponent)?.setScale(0, RoundingMode.FLOOR)?.toLongClamped() }
        return (min == null || size >= min) && (max == null || size <= max)
    }

    private fun BigDecimal.toLongClamped(): Long = if (this > BigDecimal.valueOf(Long.MAX_VALUE)) Long.MAX_VALUE else toLong()
}

internal fun kindOf(hit: SearchHit): SearchKind = when {
    hit.kind is LineKind.TransferTo || hit.kind is LineKind.TransferFrom -> SearchKind.TRANSFER
    hit.amountMinor < 0 -> SearchKind.EXPENSE
    else -> SearchKind.INCOME
}

/**
 * The results for [query] and [options], or null when there is nothing to search for (no words and nothing that
 * narrows), so the screen shows its hint. With words, every word must be found in a chosen field (see [matches]);
 * with no words, every whole transaction that passes the filters is a result. [withAccounts] says whether the
 * account filter counts; the hits are already those of the chosen accounts.
 */
internal fun searchResults(hits: List<SearchHit>, query: String, options: SearchOptions, today: LocalDate, withAccounts: Boolean): List<SearchHit>? {
    val words = query.isNotBlank()
    if (!words && !options.narrows(withAccounts)) return null
    val amounts = AmountRange(options.amountFrom, options.amountTo)
    val range = options.period?.range(today)
    fun passes(hit: SearchHit) =
        (!amounts.limits || amounts.contains(hit.amountMinor, hit.exponent)) &&
            (options.kinds.isEmpty() || kindOf(hit) in options.kinds) &&
            (range == null || hit.date in range) &&
            (options.statuses.isEmpty() || hit.status in options.statuses)
    return if (words) matches(hits, query, options.fields).filter(::passes) else hits.filter { !it.splitLine && passes(it) }
}

/** One currency's sum of the results, exact. */
@Immutable
data class CurrencyTotal(val currencyCode: String, val exponent: Int, val minor: Long)

/** The results' sums, one per currency, in the order the currencies first appear. */
internal fun totalsOf(hits: List<SearchHit>): List<CurrencyTotal> {
    val sums = LinkedHashMap<String, CurrencyTotal>()
    for (hit in hits) {
        val now = sums[hit.currencyCode]
        sums[hit.currencyCode] = CurrencyTotal(hit.currencyCode, hit.exponent, Math.addExact(now?.minor ?: 0L, hit.amountMinor))
    }
    return sums.values.toList()
}
