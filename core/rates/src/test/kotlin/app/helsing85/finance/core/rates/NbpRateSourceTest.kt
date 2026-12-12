package app.helsing85.finance.core.rates

import app.helsing85.finance.core.model.CurrencyCode
import com.google.common.truth.Truth.assertThat
import java.io.IOException
import java.math.BigDecimal
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.Test

class NbpRateSourceTest {
    private val pln = CurrencyCode("PLN")
    private val eur = CurrencyCode("EUR")
    private val usd = CurrencyCode("USD")
    private val mga = CurrencyCode("MGA")

    /** Friday 2026-03-13, then a weekend. */
    private val friday = LocalDate.of(2026, 3, 13)
    private val sunday = LocalDate.of(2026, 3, 15)

    private fun answer(code: String, vararg rates: Pair<String, String>) = HttpResponse(
        200,
        """{"table":"A","currency":"x","code":"$code","rates":[""" +
            rates.joinToString(",") { (date, mid) -> """{"no":"1/A/NBP/2026","effectiveDate":"$date","mid":$mid}""" } + "]}",
    )

    /** Answers by table and currency; anything else is a 404, as NBP gives for an unknown currency. */
    private class FakeNbp(private val answers: Map<String, HttpResponse>) : HttpGet {
        val asked = mutableListOf<String>()

        override suspend fun get(url: String): HttpResponse {
            asked += url
            val key = url.removePrefix("https://api.nbp.pl/api/exchangerates/rates/").split('/').take(2).joinToString("/")
            return answers[key] ?: HttpResponse(404, "404 NotFound - Not Found - Brak danych")
        }
    }

    private fun source(http: HttpGet) = NbpRateSource(http, today = { LocalDate.of(2026, 3, 16) })

    @Test
    fun `a rate into PLN is the mid rate as published, and asks for the two weeks before the day`() = runBlocking {
        val http = FakeNbp(mapOf("a/eur" to answer("EUR", "2026-03-12" to "4.2810", "2026-03-13" to "4.2861")))
        assertThat(source(http).rateOn(friday, eur, pln)).isEqualTo(RateLookup.Found(BigDecimal("4.2861"), friday, "NBP"))
        assertThat(http.asked.single()).isEqualTo("https://api.nbp.pl/api/exchangerates/rates/a/eur/2026-02-27/2026-03-13/?format=json")
    }

    @Test
    fun `a day without a rate takes the latest before it`() = runBlocking {
        val http = FakeNbp(mapOf("a/eur" to answer("EUR", "2026-03-12" to "4.2810", "2026-03-13" to "4.2861")))
        assertThat(source(http).rateOn(sunday, eur, pln)).isEqualTo(RateLookup.Found(BigDecimal("4.2861"), friday, "NBP"))
    }

    @Test
    fun `a rate from PLN is the inverse, and between two others the cross`() = runBlocking {
        val http = FakeNbp(mapOf("a/eur" to answer("EUR", "2026-03-13" to "4.25"), "a/usd" to answer("USD", "2026-03-12" to "3.9")))
        assertThat(source(http).rateOn(friday, pln, eur)).isEqualTo(RateLookup.Found(BigDecimal("0.235294"), friday, "NBP"))
        assertThat(source(http).rateOn(friday, eur, usd))
            .isEqualTo(RateLookup.Found(BigDecimal("1.089744"), LocalDate.of(2026, 3, 12), "NBP"))
    }

    @Test
    fun `a currency missing from table A comes from table B`() = runBlocking {
        val http = FakeNbp(mapOf("b/mga" to answer("MGA", "2026-03-11" to "0.000912")))
        assertThat(source(http).rateOn(friday, mga, pln)).isEqualTo(RateLookup.Found(BigDecimal("0.000912"), LocalDate.of(2026, 3, 11), "NBP"))
    }

    @Test
    fun `an unknown currency, a future day or a day before the archive has no rate, without asking for the last two`() = runBlocking {
        val http = FakeNbp(emptyMap())
        assertThat(source(http).rateOn(friday, CurrencyCode("XYZ"), pln)).isEqualTo(RateLookup.NotPublished)
        val asked = http.asked.size
        assertThat(source(http).rateOn(LocalDate.of(2026, 3, 17), eur, pln)).isEqualTo(RateLookup.NotPublished)
        assertThat(source(http).rateOn(LocalDate.of(2001, 12, 31), eur, pln)).isEqualTo(RateLookup.NotPublished)
        assertThat(http.asked).hasSize(asked)
        assertThat(source(http).rateOn(friday, pln, pln)).isEqualTo(RateLookup.Unsupported)
    }

    @Test
    fun `no connection, a server error or an unreadable answer is unavailable`() = runBlocking {
        val offline = HttpGet { throw IOException("offline") }
        assertThat(source(offline).rateOn(friday, eur, pln)).isEqualTo(RateLookup.Unavailable)
        val broken = FakeNbp(mapOf("a/eur" to HttpResponse(500, "")))
        assertThat(source(broken).rateOn(friday, eur, pln)).isEqualTo(RateLookup.Unavailable)
        val garbled = FakeNbp(mapOf("a/eur" to HttpResponse(200, "<html>")))
        assertThat(source(garbled).rateOn(friday, eur, pln)).isEqualTo(RateLookup.Unavailable)
    }

    private class Fixed(override val name: String, private val result: RateLookup, private val pairs: Boolean = true) : RateSource {
        var asked = 0

        override fun supports(from: CurrencyCode, to: CurrencyCode) = pairs

        override suspend fun rateOn(date: LocalDate, from: CurrencyCode, to: CurrencyCode): RateLookup {
            asked++
            return result
        }
    }

    @Test
    fun `sources are asked in order until one has the rate`() = runBlocking {
        val found = RateLookup.Found(BigDecimal.ONE, friday, "Second")
        val first = Fixed("First", RateLookup.NotPublished)
        val skipped = Fixed("Skipped", RateLookup.Unavailable, pairs = false)
        val second = Fixed("Second", found)
        val third = Fixed("Third", RateLookup.Unavailable)
        val sources = RateSources(listOf(first, skipped, second, third))
        assertThat(sources.namesFor(eur, pln)).containsExactly("First", "Second", "Third").inOrder()
        assertThat(sources.rateOn(friday, eur, pln)).isEqualTo(found)
        assertThat(listOf(first.asked, skipped.asked, second.asked, third.asked)).containsExactly(1, 0, 1, 0).inOrder()
    }

    @Test
    fun `without a rate, an unreachable source is reported over a missing rate`() = runBlocking {
        assertThat(RateSources(listOf(Fixed("A", RateLookup.NotPublished), Fixed("B", RateLookup.Unavailable))).rateOn(friday, eur, pln))
            .isEqualTo(RateLookup.Unavailable)
        assertThat(RateSources(listOf(Fixed("A", RateLookup.NotPublished))).rateOn(friday, eur, pln)).isEqualTo(RateLookup.NotPublished)
        assertThat(RateSources(listOf(Fixed("A", RateLookup.NotPublished, pairs = false))).rateOn(friday, eur, pln))
            .isEqualTo(RateLookup.Unsupported)
    }
}
