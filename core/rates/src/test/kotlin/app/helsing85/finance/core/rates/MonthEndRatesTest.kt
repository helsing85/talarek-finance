package app.helsing85.finance.core.rates

import app.helsing85.finance.core.model.CurrencyCode
import com.google.common.truth.Truth.assertThat
import java.io.IOException
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.runBlocking
import org.junit.Test

class MonthEndRatesTest {
    private val pln = CurrencyCode("PLN")
    private val eur = CurrencyCode("EUR")
    private val usd = CurrencyCode("USD")

    /** Working days only; the mid is 4 plus the day of the month, in hundredths, so every day's rate differs. */
    private fun weekdays(start: LocalDate, end: LocalDate) = generateSequence(start) { it.plusDays(1) }
        .takeWhile { !it.isAfter(end) }
        .filter { it.dayOfWeek.value <= 5 }

    /** Answers range requests from the days the table has, as NBP does, with a 404 when none falls in the range. */
    private class RangeNbp(private val tables: Map<String, List<LocalDate>>, private val mid: (LocalDate) -> String) : HttpGet {
        val asked = mutableListOf<String>()

        override suspend fun get(url: String): HttpResponse {
            val parts = url.removePrefix("https://api.nbp.pl/api/exchangerates/rates/").split('/')
            asked += parts.take(4).joinToString("/")
            val (start, end) = LocalDate.parse(parts[2]) to LocalDate.parse(parts[3])
            val days = tables["${parts[0]}/${parts[1]}"].orEmpty().filter { !it.isBefore(start) && !it.isAfter(end) }
            if (days.isEmpty()) return HttpResponse(404, "404 NotFound")
            val rates = days.joinToString(",") { """{"no":"x","effectiveDate":"$it","mid":${mid(it)}}""" }
            return HttpResponse(200, """{"table":"A","code":"${parts[1].uppercase()}","rates":[$rates]}""")
        }
    }

    private val days = weekdays(LocalDate.of(2024, 12, 1), LocalDate.of(2026, 3, 16)).toList()
    private fun mid(day: LocalDate) = "4.${day.dayOfMonth.toString().padStart(2, '0')}"
    private fun nbp(http: HttpGet) = NbpRateSource(http, today = { LocalDate.of(2026, 3, 16) })

    @Test
    fun `NBP gives the last working day of each month, a year per request`() = runBlocking {
        val http = RangeNbp(mapOf("a/eur" to days), ::mid)
        val result = nbp(http).monthEndRates(YearMonth.of(2025, 1), YearMonth.of(2026, 2), eur, pln) as MonthEndLookup.Found
        assertThat(result.rates).hasSize(14)
        // 2025-05-31 is a Saturday and 2026-02-28 too, so their months end on the Friday.
        assertThat(result.rates.first()).isEqualTo(RateLookup.Found(BigDecimal("4.31"), LocalDate.of(2025, 1, 31), "NBP"))
        assertThat(result.rates[4].effectiveDate).isEqualTo(LocalDate.of(2025, 5, 30))
        assertThat(result.rates.last()).isEqualTo(RateLookup.Found(BigDecimal("4.27"), LocalDate.of(2026, 2, 27), "NBP"))
        assertThat(http.asked).containsExactly("a/eur/2025-01-01/2025-12-31", "a/eur/2026-01-01/2026-02-28").inOrder()
    }

    @Test
    fun `NBP month ends invert from PLN and cross between two others`() = runBlocking {
        val http = RangeNbp(mapOf("a/eur" to days, "a/usd" to days)) { if (it.dayOfMonth > 0) "4" else "0" }
        val usdRates = RangeNbp(mapOf("a/eur" to days, "a/usd" to days), ::mid)
        val inverted = nbp(http).monthEndRates(YearMonth.of(2026, 1), YearMonth.of(2026, 1), pln, eur) as MonthEndLookup.Found
        assertThat(inverted.rates.single()).isEqualTo(RateLookup.Found(BigDecimal("0.25"), LocalDate.of(2026, 1, 30), "NBP"))
        val crossed = nbp(usdRates).monthEndRates(YearMonth.of(2026, 1), YearMonth.of(2026, 1), eur, usd) as MonthEndLookup.Found
        assertThat(crossed.rates.single().rate).isEqualTo(BigDecimal("1"))
    }

    @Test
    fun `NBP falls back to table B and stops at today`() = runBlocking {
        val weekly = days.filter { it.dayOfWeek.value == 3 }
        val http = RangeNbp(mapOf("b/mga" to weekly), ::mid)
        val result = nbp(http).monthEndRates(YearMonth.of(2026, 2), YearMonth.of(2026, 5), CurrencyCode("MGA"), pln) as MonthEndLookup.Found
        assertThat(result.rates.map { it.effectiveDate })
            .containsExactly(LocalDate.of(2026, 2, 25), LocalDate.of(2026, 3, 11)).inOrder()
        assertThat(http.asked).containsExactly("a/mga/2026-02-01/2026-03-16", "b/mga/2026-02-01/2026-03-16").inOrder()
    }

    @Test
    fun `NBP unreachable midway gives nothing rather than a partial list`() = runBlocking {
        var calls = 0
        val flaky = HttpGet { url ->
            if (++calls > 1) throw IOException("offline")
            RangeNbp(mapOf("a/eur" to days), ::mid).get(url)
        }
        assertThat(nbp(flaky).monthEndRates(YearMonth.of(2025, 1), YearMonth.of(2026, 2), eur, pln)).isEqualTo(MonthEndLookup.Unavailable)
    }

    /** A source without its own month-end method, publishing on working days. */
    private class DailyOnly(private val offlineFrom: YearMonth? = null) : RateSource {
        val asked = mutableListOf<LocalDate>()
        override val name = "Daily"

        override fun supports(from: CurrencyCode, to: CurrencyCode) = true

        override suspend fun rateOn(date: LocalDate, from: CurrencyCode, to: CurrencyCode): RateLookup {
            asked += date
            if (offlineFrom != null && YearMonth.from(date) >= offlineFrom) return RateLookup.Unavailable
            // Nothing published in February 2026, to show a month without a rate is left out.
            if (YearMonth.from(date) == YearMonth.of(2026, 2)) return RateLookup.Found(BigDecimal.ONE, LocalDate.of(2026, 1, 30), name)
            var day = date
            while (day.dayOfWeek.value > 5) day = day.minusDays(1)
            return RateLookup.Found(BigDecimal.TEN, day, name)
        }
    }

    @Test
    fun `any source has month ends by asking for each month's last day`() = runBlocking {
        val source = DailyOnly()
        val result = source.monthEndRates(YearMonth.of(2026, 1), YearMonth.of(2026, 3), eur, pln) as MonthEndLookup.Found
        assertThat(source.asked).containsExactly(LocalDate.of(2026, 1, 31), LocalDate.of(2026, 2, 28), LocalDate.of(2026, 3, 31)).inOrder()
        assertThat(result.rates.map { it.effectiveDate }).containsExactly(LocalDate.of(2026, 1, 30), LocalDate.of(2026, 3, 31)).inOrder()
        assertThat(DailyOnly(offlineFrom = YearMonth.of(2026, 3)).monthEndRates(YearMonth.of(2026, 1), YearMonth.of(2026, 3), eur, pln))
            .isEqualTo(MonthEndLookup.Unavailable)
    }

    @Test
    fun `the source list moves on from a source with no month ends`() = runBlocking {
        val empty = object : RateSource {
            override val name = "Empty"
            override fun supports(from: CurrencyCode, to: CurrencyCode) = true
            override suspend fun rateOn(date: LocalDate, from: CurrencyCode, to: CurrencyCode) = RateLookup.NotPublished
        }
        val result = RateSources(listOf(empty, DailyOnly())).monthEndRates(YearMonth.of(2026, 3), YearMonth.of(2026, 3), eur, pln)
        assertThat((result as MonthEndLookup.Found).rates.single().source).isEqualTo("Daily")
    }
}
