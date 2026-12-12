package app.helsing85.finance.core.rates

import app.helsing85.finance.core.domain.divideRates
import app.helsing85.finance.core.domain.invertRate
import app.helsing85.finance.core.model.CurrencyCode
import java.io.IOException
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Mid rates of the Polish central bank, Narodowy Bank Polski, from its public API at api.nbp.pl. Every NBP rate is a
 * price in PLN, so a rate from PLN is the inverse and a rate between two other currencies is the cross of two rates,
 * both rounded to six decimals. Table A is published each working day; table B, with rarer currencies, once a week.
 */
class NbpRateSource(
    private val http: HttpGet,
    private val today: () -> LocalDate = LocalDate::now,
    private val baseUrl: String = "https://api.nbp.pl/api/exchangerates/rates",
) : RateSource {
    override val name = "NBP"

    override fun supports(from: CurrencyCode, to: CurrencyCode) = from != to

    override suspend fun rateOn(date: LocalDate, from: CurrencyCode, to: CurrencyCode): RateLookup {
        if (from == to) return RateLookup.Unsupported
        if (date.isAfter(today()) || date.isBefore(FIRST_DAY)) return RateLookup.NotPublished
        return try {
            when {
                to == PLN -> mid(date, from)?.let { RateLookup.Found(it.mid, it.date, name) }
                from == PLN -> mid(date, to)?.let { quote -> invertRate(quote.mid)?.let { RateLookup.Found(it, quote.date, name) } }
                else -> {
                    val a = mid(date, from)
                    val b = mid(date, to)
                    if (a == null || b == null) {
                        null
                    } else {
                        // Two dates can differ when the tables do; the older one says how fresh the pair is.
                        divideRates(a.mid, b.mid)?.let { RateLookup.Found(it, minOf(a.date, b.date), name) }
                    }
                }
            } ?: RateLookup.NotPublished
        } catch (e: CancellationException) {
            throw e
        } catch (_: IOException) {
            RateLookup.Unavailable
        } catch (_: UnreadableAnswer) {
            RateLookup.Unavailable
        }
    }

    override suspend fun monthEndRates(first: YearMonth, last: YearMonth, from: CurrencyCode, to: CurrencyCode): MonthEndLookup {
        if (from == to) return MonthEndLookup.Unsupported
        return try {
            val rates = when {
                to == PLN -> monthEnds(first, last, from).values.map { RateLookup.Found(it.mid, it.date, name) }
                from == PLN -> monthEnds(first, last, to).values.mapNotNull { quote ->
                    invertRate(quote.mid)?.let { RateLookup.Found(it, quote.date, name) }
                }
                else -> {
                    val a = monthEnds(first, last, from)
                    val b = monthEnds(first, last, to)
                    a.mapNotNull { (month, quote) ->
                        val other = b[month] ?: return@mapNotNull null
                        divideRates(quote.mid, other.mid)?.let { RateLookup.Found(it, minOf(quote.date, other.date), name) }
                    }
                }
            }
            MonthEndLookup.Found(rates.sortedBy { it.effectiveDate })
        } catch (e: CancellationException) {
            throw e
        } catch (_: IOException) {
            MonthEndLookup.Unavailable
        } catch (_: UnreadableAnswer) {
            MonthEndLookup.Unavailable
        }
    }

    /** The last quote of each month from [first] to [last], from table A, or else from table B. */
    private suspend fun monthEnds(first: YearMonth, last: YearMonth, code: CurrencyCode): Map<YearMonth, Quote> {
        val start = maxOf(first.atDay(1), FIRST_DAY)
        val end = minOf(last.atEndOfMonth(), today())
        if (start.isAfter(end)) return emptyMap()
        for (table in TABLES) {
            val quotes = mutableListOf<Quote>()
            var from = start
            // The API gives at most 367 days in one answer.
            while (!from.isAfter(end)) {
                val until = minOf(from.plusYears(1).minusDays(1), end)
                quotes += quotes(table, code, from, until)
                from = until.plusDays(1)
            }
            if (quotes.isNotEmpty()) {
                return quotes.groupBy { YearMonth.from(it.date) }.mapValues { (_, inMonth) -> inMonth.maxBy { it.date } }.toSortedMap()
            }
        }
        return emptyMap()
    }

    private data class Quote(val date: LocalDate, val mid: BigDecimal)

    /** PLN for one [code] in force on [date], from table A, or else from table B. Null if neither has it. */
    private suspend fun mid(date: LocalDate, code: CurrencyCode): Quote? =
        TABLES.firstNotNullOfOrNull { table -> latest(table, date, code) }

    private suspend fun latest(table: String, date: LocalDate, code: CurrencyCode): Quote? =
        quotes(table, code, maxOf(date.minusDays(LOOK_BACK_DAYS), FIRST_DAY), date).maxByOrNull { it.date }

    /** Every quote of [code] in [table] from [start] to [end], which must be at most 367 days apart. */
    private suspend fun quotes(table: String, code: CurrencyCode, start: LocalDate, end: LocalDate): List<Quote> {
        val response = http.get("$baseUrl/$table/${code.value.lowercase()}/$start/$end/?format=json")
        // NBP answers 404 when the table has no such currency or no rate in the range.
        if (response.status == 404) return emptyList()
        if (response.status != 200) throw UnreadableAnswer()
        return try {
            Json.parseToJsonElement(response.body).jsonObject.getValue("rates").jsonArray
                .map { rate ->
                    val fields = rate.jsonObject
                    // Read as text, so the published digits stay exact.
                    Quote(LocalDate.parse(fields.getValue("effectiveDate").jsonPrimitive.content), BigDecimal(fields.getValue("mid").jsonPrimitive.content))
                }
                .filter { !it.date.isBefore(start) && !it.date.isAfter(end) && it.mid.signum() > 0 }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            throw UnreadableAnswer()
        }
    }

    private class UnreadableAnswer : Exception()

    private companion object {
        val PLN = CurrencyCode("PLN")
        val TABLES = listOf("a", "b")

        /** Table B is weekly, so two weeks always reach a rate unless the currency had none. */
        const val LOOK_BACK_DAYS = 14L

        /** The API holds no rates before this day. */
        val FIRST_DAY: LocalDate = LocalDate.of(2002, 1, 2)
    }
}
