package app.helsing85.finance.core.data

import androidx.room3.Room
import app.helsing85.finance.core.database.TalarekDatabase
import app.helsing85.finance.core.database.TransferEntity
import app.helsing85.finance.core.database.TxnEntity
import app.helsing85.finance.core.model.TransactionStatus
import app.helsing85.finance.core.database.talarekDefaults
import app.helsing85.finance.core.model.Currency
import app.helsing85.finance.core.model.CurrencyCode
import app.helsing85.finance.core.rates.RateLookup
import app.helsing85.finance.core.rates.RateSource
import app.helsing85.finance.core.rates.RateSources
import com.google.common.truth.Truth.assertThat
import java.io.File
import java.math.BigDecimal
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RateDownloaderTest {
    @get:Rule val folder = TemporaryFolder()

    private val pln = Currency(CurrencyCode("PLN"), 2)
    private val eur = Currency(CurrencyCode("EUR"), 2)
    private val usd = Currency(CurrencyCode("USD"), 2)
    private val chf = Currency(CurrencyCode("CHF"), 2)

    /** Saturday; the Friday before it is the 13th. */
    private val saturday = LocalDate.of(2026, 3, 14)
    private val friday = LocalDate.of(2026, 3, 13)

    private lateinit var holder: DatabaseHolder
    private lateinit var catalog: CatalogRepository

    /** Publishes on working days only, and answers with the latest working day on or before the one asked for. */
    private class FakeBank(private val missing: Set<String> = emptySet(), private val offline: Set<String> = emptySet()) : RateSource {
        val asked = mutableListOf<String>()
        override val name = "Fake"

        override fun supports(from: CurrencyCode, to: CurrencyCode) = true

        override suspend fun rateOn(date: LocalDate, from: CurrencyCode, to: CurrencyCode): RateLookup {
            asked += "$date ${from.value}/${to.value}"
            if (from.value in offline) return RateLookup.Unavailable
            if (from.value in missing) return RateLookup.NotPublished
            var day = date
            while (day.dayOfWeek.value > 5) day = day.minusDays(1)
            return RateLookup.Found(BigDecimal("4.${day.dayOfMonth}"), day, name)
        }
    }

    @Before
    fun setUp(): Unit = runBlocking {
        val file = File(folder.root, "test.db")
        holder = DatabaseHolder(Dispatchers.IO) { Room.databaseBuilder<TalarekDatabase>(file.path).talarekDefaults().build() }
        holder.ensureOpen()
        catalog = CatalogRepository(holder)
    }

    @After
    fun tearDown() {
        holder.database.value?.close()
    }

    private suspend fun account(name: String, currency: Currency, closed: Boolean = false) =
        (catalog.saveAccount(AccountInput(null, name, "Bank", currency, null, closed, 0, emptySet())) as CatalogResult.Done).id

    private suspend fun txn(account: Long, date: LocalDate) = holder.withDatabase {
        it.ledgerDao().insert(TxnEntity(date = date, accountId = account, amountMinor = -100, status = TransactionStatus.CLEARED))
    }

    private suspend fun stored() = catalog.rates().first().map { "${it.date} ${it.fromCode}/${it.toCode} ${it.rate}" }

    @Test
    fun `pairs are the stored ones, then each open account currency against the main one`() {
        val pairs = pairsToFetch("PLN", listOf("PLN", "USD", "EUR", "PLN", "XYZ"), listOf("PLN" to "EUR", "CHF" to "USD"))
        assertThat(pairs.map { "${it.from.code.value}/${it.to.code.value}" }).containsExactly("CHF/USD", "PLN/EUR", "USD/PLN").inOrder()
        assertThat(pairsToFetch(null, emptyList(), emptyList())).isEmpty()
    }

    @Test
    fun `the month-end day is the last day of the previous month`() {
        assertThat(downloadDay(RateDownloadMode.MONTH_END, LocalDate.of(2026, 3, 1))).isEqualTo(LocalDate.of(2026, 2, 28))
        assertThat(downloadDay(RateDownloadMode.MONTH_END, LocalDate.of(2026, 1, 20))).isEqualTo(LocalDate.of(2025, 12, 31))
        assertThat(downloadDay(RateDownloadMode.LATEST, saturday)).isEqualTo(saturday)
    }

    @Test
    fun `a weekend download stores the last working day's rate under its own date, once`(): Unit = runBlocking {
        account("Main", pln)
        account("Second", pln)
        account("Euro", eur)
        account("Old dollars", usd, closed = true)
        val bank = FakeBank()
        val downloader = RateDownloader(holder, catalog, RateSources(listOf(bank)))

        assertThat(downloader.download(RateDownloadMode.LATEST, saturday)).isEqualTo(RateDownloadResult(pairs = 1, added = 1))
        assertThat(bank.asked).containsExactly("2026-03-14 EUR/PLN")
        assertThat(stored()).containsExactly("2026-03-13 EUR/PLN 4.13")

        // Sunday gives Friday again, which is already there and stays as it was.
        assertThat(downloader.download(RateDownloadMode.LATEST, saturday.plusDays(1))).isEqualTo(RateDownloadResult(pairs = 1, alreadyThere = 1))
        assertThat(stored()).containsExactly("2026-03-13 EUR/PLN 4.13")
    }

    @Test
    fun `month-end downloads take the last working day of the previous month`(): Unit = runBlocking {
        account("Main", pln)
        account("Euro", eur)
        // 2026-02-28 is a Saturday, so the month's last working day is the 27th.
        RateDownloader(holder, catalog, RateSources(listOf(FakeBank()))).download(RateDownloadMode.MONTH_END, LocalDate.of(2026, 3, 10))
        assertThat(stored()).containsExactly("2026-02-27 EUR/PLN 4.27")
    }

    @Test
    fun `missing and unreachable rates are counted, and the rest still arrive`(): Unit = runBlocking {
        account("Main", pln)
        account("Euro", eur)
        account("Dollars", usd)
        account("Francs", chf)
        val downloader = RateDownloader(holder, catalog, RateSources(listOf(FakeBank(missing = setOf("CHF"), offline = setOf("USD")))))
        assertThat(downloader.download(RateDownloadMode.LATEST, friday))
            .isEqualTo(RateDownloadResult(pairs = 3, added = 1, notPublished = 1, unavailable = 1))
        assertThat(stored()).containsExactly("2026-03-13 EUR/PLN 4.13")
    }

    @Test
    fun `with every account in one currency there is nothing to download`(): Unit = runBlocking {
        account("Main", pln)
        val bank = FakeBank()
        assertThat(RateDownloader(holder, catalog, RateSources(listOf(bank))).download(RateDownloadMode.LATEST, friday)).isEqualTo(RateDownloadResult())
        assertThat(bank.asked).isEmpty()
    }

    @Test
    fun `history starts the month before a currency's first transaction and ends with the last finished month`(): Unit = runBlocking {
        val main = account("Main", pln)
        val euro = account("Euro", eur)
        val dollars = account("Old dollars", usd, closed = true)
        txn(main, LocalDate.of(2020, 1, 5))
        txn(euro, LocalDate.of(2025, 12, 10))
        txn(euro, LocalDate.of(2026, 2, 1))
        txn(dollars, LocalDate.of(2026, 2, 20))
        // Money first reached francs by a transfer, in January.
        val francs = account("Francs", chf)
        val sent = txn(main, LocalDate.of(2026, 1, 15))
        holder.withDatabase {
            it.ledgerDao().insert(TransferEntity(txnId = sent, targetAccountId = francs, targetAmountMinor = 20, status = TransactionStatus.CLEARED))
        }
        val downloader = RateDownloader(holder, catalog, RateSources(listOf(FakeBank())))

        // In March, the last finished month is February. 2025-11-30 and 2026-02-28 fall on weekends.
        assertThat(downloader.downloadHistory(LocalDate.of(2026, 3, 16))).isEqualTo(RateDownloadResult(pairs = 3, added = 9))
        assertThat(stored()).containsExactly(
            "2025-11-28 EUR/PLN 4.28", "2025-12-31 EUR/PLN 4.31", "2026-01-30 EUR/PLN 4.30", "2026-02-27 EUR/PLN 4.27",
            "2025-12-31 CHF/PLN 4.31", "2026-01-30 CHF/PLN 4.30", "2026-02-27 CHF/PLN 4.27",
            "2026-01-30 USD/PLN 4.30", "2026-02-27 USD/PLN 4.27",
        )

        // Running it again adds nothing and changes nothing.
        assertThat(downloader.downloadHistory(LocalDate.of(2026, 3, 16))).isEqualTo(RateDownloadResult(pairs = 3, alreadyThere = 9))
    }

    @Test
    fun `a currency without transactions, or first used this month, has no history yet`(): Unit = runBlocking {
        account("Main", pln)
        val euro = account("Euro", eur)
        account("Dollars", usd)
        txn(euro, LocalDate.of(2026, 3, 2))
        val bank = FakeBank()
        // EUR starts in March, so its first month end is February's, which is finished.
        assertThat(RateDownloader(holder, catalog, RateSources(listOf(bank))).downloadHistory(LocalDate.of(2026, 3, 16)))
            .isEqualTo(RateDownloadResult(pairs = 1, added = 1))
        assertThat(stored()).containsExactly("2026-02-27 EUR/PLN 4.27")
    }

    @Test
    fun `an unreachable source counts the pair, and other pairs still arrive`(): Unit = runBlocking {
        val main = account("Main", pln)
        txn(main, LocalDate.of(2026, 1, 5))
        txn(account("Euro", eur), LocalDate.of(2026, 2, 3))
        txn(account("Dollars", usd), LocalDate.of(2026, 2, 3))
        txn(account("Francs", chf), LocalDate.of(2026, 2, 3))
        val bank = FakeBank(missing = setOf("CHF"), offline = setOf("USD"))
        assertThat(RateDownloader(holder, catalog, RateSources(listOf(bank))).downloadHistory(LocalDate.of(2026, 3, 16)))
            .isEqualTo(RateDownloadResult(pairs = 3, added = 2, notPublished = 1, unavailable = 1))
    }
}
