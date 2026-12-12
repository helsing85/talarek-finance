package app.helsing85.finance.core.data

import app.helsing85.finance.core.model.Currency
import app.helsing85.finance.core.rates.MonthEndLookup
import app.helsing85.finance.core.rates.RateLookup
import app.helsing85.finance.core.rates.RateSources
import java.time.LocalDate
import java.time.YearMonth

/** Which published rate a download fetches. */
enum class RateDownloadMode {
    /** Today's rate, or the last working day's if today has none yet. */
    LATEST,

    /** The rate of the last working day of the previous month. */
    MONTH_END,
}

/** What one download did, counted in pairs of currencies. */
data class RateDownloadResult(
    val pairs: Int = 0,
    val added: Int = 0,
    /** The date the source gave already had a rate for the pair, which stays as it was. */
    val alreadyThere: Int = 0,
    /** The source had no rate on or shortly before the day. */
    val notPublished: Int = 0,
    /** No source could be reached, so trying again later may help. */
    val unavailable: Int = 0,
)

/** One pair to download, in the direction it is stored. */
data class RatePairToFetch(val from: Currency, val to: Currency)

/** The day whose rate [mode] asks for. A source gives the latest rate on or before it. */
fun downloadDay(mode: RateDownloadMode, today: LocalDate): LocalDate = when (mode) {
    RateDownloadMode.LATEST -> today
    RateDownloadMode.MONTH_END -> today.withDayOfMonth(1).minusDays(1)
}

/**
 * The pairs worth keeping rates for: every pair already stored, in its stored direction, and each currency an open
 * account uses against [main], unless that pair is stored the other way round. Codes Talarek does not know are left out.
 */
fun pairsToFetch(main: String?, accountCurrencies: Collection<String>, storedPairs: Collection<Pair<String, String>>): List<RatePairToFetch> {
    val known = knownCurrencies().associateBy { it.code.value }
    val pairs = LinkedHashSet<Pair<String, String>>()
    storedPairs.sortedWith(compareBy({ it.first }, { it.second })).forEach { pairs += it }
    if (main != null) {
        accountCurrencies.filter { it != main }.distinct().sorted().forEach { code ->
            if ((code to main) !in pairs && (main to code) !in pairs) pairs += code to main
        }
    }
    return pairs.mapNotNull { (from, to) ->
        val a = known[from] ?: return@mapNotNull null
        val b = known[to] ?: return@mapNotNull null
        RatePairToFetch(a, b).takeIf { from != to }
    }
}

/**
 * Downloads the rates of every pair in use. Each rate is stored under the date its source published it, so a weekend
 * or holiday never gets one of its own, and a date that already has a rate for the pair keeps it.
 */
class RateDownloader(private val holder: DatabaseHolder, private val catalog: CatalogRepository, private val sources: RateSources) {
    suspend fun download(mode: RateDownloadMode, today: LocalDate): RateDownloadResult {
        val pairs = holder.withDatabase { db ->
            val dao = db.catalogDao()
            val open = dao.allAccounts().filter { !it.closed }
            val main = open.groupingBy { it.currencyCode }.eachCount().maxByOrNull { it.value }?.key
            pairsToFetch(main, open.map { it.currencyCode }, dao.allRates().map { it.fromCode to it.toCode })
        }
        val day = downloadDay(mode, today)
        var result = RateDownloadResult(pairs = pairs.size)
        for (pair in pairs) {
            result = when (val found = sources.rateOn(day, pair.from.code, pair.to.code)) {
                is RateLookup.Found -> when (catalog.saveRate(null, found.effectiveDate, pair.from, pair.to, found.rate)) {
                    is CatalogResult.Done -> result.copy(added = result.added + 1)
                    is CatalogResult.Refused -> result.copy(alreadyThere = result.alreadyThere + 1)
                }
                RateLookup.Unavailable -> result.copy(unavailable = result.unavailable + 1)
                RateLookup.NotPublished, RateLookup.Unsupported -> result.copy(notPublished = result.notPublished + 1)
            }
        }
        return result
    }

    /**
     * Downloads month-end rates for every pair in use, closed accounts included, from the month before the first
     * transaction in the pair's currency up to the last finished month. Only month ends, since daily history would be
     * a great many rows. [RateDownloadResult.notPublished] counts pairs the source had nothing for.
     */
    suspend fun downloadHistory(today: LocalDate): RateDownloadResult {
        val last = YearMonth.from(today).minusMonths(1)
        val plan = holder.withDatabase { db ->
            val dao = db.catalogDao()
            val accounts = dao.allAccounts()
            val main = accounts.filter { !it.closed }.ifEmpty { accounts }.groupingBy { it.currencyCode }.eachCount().maxByOrNull { it.value }?.key
            val firstUse = dao.firstUseOfCurrencies().associate { it.code to it.firstDate }
            pairsToFetch(main, accounts.map { it.currencyCode }, dao.allRates().map { it.fromCode to it.toCode }).mapNotNull { pair ->
                historyStart(pair, main, firstUse)?.let { pair to it }
            }
        }.filter { (_, first) -> first <= last }
        var result = RateDownloadResult(pairs = plan.size)
        for ((pair, first) in plan) {
            when (val found = sources.monthEndRates(first, last, pair.from.code, pair.to.code)) {
                is MonthEndLookup.Found -> {
                    if (found.rates.isEmpty()) result = result.copy(notPublished = result.notPublished + 1)
                    for (rate in found.rates) {
                        result = when (catalog.saveRate(null, rate.effectiveDate, pair.from, pair.to, rate.rate)) {
                            is CatalogResult.Done -> result.copy(added = result.added + 1)
                            is CatalogResult.Refused -> result.copy(alreadyThere = result.alreadyThere + 1)
                        }
                    }
                }
                MonthEndLookup.Unavailable -> result = result.copy(unavailable = result.unavailable + 1)
                MonthEndLookup.Unsupported -> result = result.copy(notPublished = result.notPublished + 1)
            }
        }
        return result
    }
}

/**
 * The first month whose end needs a rate for [pair]: the month before the first transaction in its currency other than
 * [main], or in either when it has two such. Null when neither has any transaction.
 */
internal fun historyStart(pair: RatePairToFetch, main: String?, firstUse: Map<String, LocalDate>): YearMonth? {
    val codes = listOf(pair.from.code.value, pair.to.code.value)
    val foreign = codes.filter { it != main }.ifEmpty { codes }
    val first = foreign.mapNotNull { firstUse[it] }.minOrNull() ?: return null
    return YearMonth.from(first).minusMonths(1)
}

