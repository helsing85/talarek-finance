package app.helsing85.finance.core.data

import androidx.room3.Room
import app.helsing85.finance.core.database.AccountEntity
import app.helsing85.finance.core.database.CategoryEntity
import app.helsing85.finance.core.database.CurrencyEntity
import app.helsing85.finance.core.database.ProjectEntity
import app.helsing85.finance.core.database.SplitEntity
import app.helsing85.finance.core.database.TalarekDatabase
import app.helsing85.finance.core.database.TransferEntity
import app.helsing85.finance.core.database.TxnEntity
import app.helsing85.finance.core.database.talarekDefaults
import app.helsing85.finance.core.domain.interchange.CsvFormat
import app.helsing85.finance.core.domain.interchange.FileContents
import app.helsing85.finance.core.domain.interchange.QifAccount
import app.helsing85.finance.core.domain.interchange.QifFormat
import app.helsing85.finance.core.domain.interchange.QifOptions
import app.helsing85.finance.core.domain.interchange.ReadResult
import app.helsing85.finance.core.domain.report.DateRange
import app.helsing85.finance.core.model.CurrencyCode
import app.helsing85.finance.core.model.TransactionStatus
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * What Talarek exports, Talarek imports back the same: made-up data with Polish letters, a closed account, a category
 * under another, a project, a transfer, a split with a transfer line, every status, a currency without decimals and a
 * transaction dated ahead. Into a database holding only the same accounts, both formats give back every transaction
 * field by field; into the database it came from, they add nothing. `RealDataExportTest` does the same with the real
 * data, by counts and totals, where `fixtures/private/` has it.
 */
class InterchangeRoundTripTest {
    @get:Rule val folder = TemporaryFolder()

    private lateinit var holder: DatabaseHolder
    private val whole = DateRange(LocalDate.of(1900, 1, 1), LocalDate.of(2999, 12, 31))
    private val today = LocalDate.of(2026, 12, 5)
    private val pln = FileImportOptions(newAccountCurrency = CurrencyCode("PLN"))

    private fun d(text: String) = LocalDate.parse(text)

    private val currencies = listOf(CurrencyEntity("PLN", 2), CurrencyEntity("EUR", 2), CurrencyEntity("JPY", 0))
    private val accounts = listOf(
        AccountEntity(1, position = 0, name = "Konto główne", type = "Bank", currencyCode = "PLN"),
        AccountEntity(2, position = 1, name = "Oszczędności", type = "Bank", currencyCode = "PLN"),
        AccountEntity(3, position = 2, name = "Euro", type = "Cash", currencyCode = "EUR"),
        AccountEntity(4, position = 3, closed = true, name = "Stare konto", type = "CCard", currencyCode = "PLN"),
        AccountEntity(5, position = 4, name = "Jeny", type = "Cash", currencyCode = "JPY"),
    )

    private suspend fun newDatabase(name: String): DatabaseHolder =
        DatabaseHolder(Dispatchers.IO) { Room.databaseBuilder<TalarekDatabase>(File(folder.root, name).path).talarekDefaults().build() }
            .also { holder ->
                holder.ensureOpen()
                holder.withDatabase { db ->
                    currencies.forEach { db.ledgerDao().upsert(it) }
                    accounts.forEach { db.ledgerDao().insert(it) }
                }
            }

    @Before
    fun setUp(): Unit = runBlocking {
        holder = newDatabase("source.db")
        holder.withDatabase { db ->
            val dao = db.ledgerDao()
            dao.insert(CategoryEntity(10, null, "Jedzenie", 0))
            dao.insert(CategoryEntity(11, 10, "Owoce", 0))
            dao.insert(CategoryEntity(12, null, "Pensja", 0))
            db.catalogDao().insert(ProjectEntity(20, null, "Dom"))
            db.catalogDao().insert(ProjectEntity(21, 20, "Kuchnia"))
            dao.insert(TxnEntity(1, d("2026-01-05"), 1, 12, null, "Pracodawca Sp. z o.o.", 500_000, "Styczeń", TransactionStatus.RECONCILED))
            dao.insert(TxnEntity(2, d("2026-01-06"), 1, 11, 21, "Żabka", -1_299, "jabłka, gruszki i \"śliwki\"", TransactionStatus.CLEARED))
            dao.insert(TxnEntity(3, d("2026-01-07"), 1, null, null, "Przelew", -100_000, null, TransactionStatus.UNRECONCILED))
            dao.insert(TransferEntity(1, 3, null, 2, 100_000, TransactionStatus.CLEARED))
            dao.insert(TxnEntity(4, d("2026-01-08"), 1, null, null, "Market", -5_000, null, TransactionStatus.CLEARED))
            dao.insert(SplitEntity(1, 4, 10, null, -3_000, "obiad"))
            dao.insert(SplitEntity(2, 4, null, 20, -2_000, "na później"))
            dao.insert(TransferEntity(2, 4, 2, 2, 2_000, TransactionStatus.UNRECONCILED))
            dao.insert(TxnEntity(5, d("2026-02-01"), 4, null, null, "Opłata", -100, null, TransactionStatus.VOID))
            dao.insert(TxnEntity(6, d("2027-01-01"), 1, 10, null, "Abonament", -2_500, null, TransactionStatus.UNRECONCILED))
            dao.insert(TxnEntity(7, d("2026-01-10"), 5, 10, null, "Ramen", -1_500, null, TransactionStatus.UNRECONCILED))
            dao.insert(TxnEntity(8, d("2026-01-11"), 3, null, null, null, -1_050, "bez odbiorcy", TransactionStatus.UNRECONCILED))
        }
    }

    @After
    fun tearDown() {
        holder.database.value?.close()
    }

    private suspend fun export(holder: DatabaseHolder): List<QifAccount> = holder.withDatabase { it.exportAccounts(whole) }

    private fun qif(accounts: List<QifAccount>): FileContents = (QifFormat.read(QifFormat.write(accounts), false, today) as ReadResult.Read).contents

    private fun csv(accounts: List<QifAccount>): FileContents =
        (CsvFormat.read(CsvFormat.write(accounts.flatMap { it.transactions }), false, today) as ReadResult.Read).contents

    /** Imports [contents] into a database holding only the accounts, and exports that again. */
    private suspend fun throughEmpty(name: String, contents: FileContents): Pair<FileImportResult, List<QifAccount>> {
        val fresh = newDatabase(name)
        try {
            val result = fresh.withDatabase { it.importFileSafely(contents, pln) }
            return result to export(fresh)
        } finally {
            fresh.database.value?.close()
        }
    }

    @Test
    fun `QIF gives back every transaction into an empty database and adds nothing to its own`() = runBlocking<Unit> {
        val before = export(holder)
        val (result, after) = throughEmpty("qif.db", qif(before))
        assertThat(result).isInstanceOf(FileImportResult.Imported::class.java)
        assertThat((result as FileImportResult.Imported).newAccounts).isEqualTo(0)
        // QIF has no field for the status of the side that receives a transfer; it is that side's own, in the file.
        assertThat(after).isEqualTo(before)
        assertThat(holder.withDatabase { it.importFileSafely(qif(before), pln) }).isEqualTo(FileImportResult.Imported(0, 10, 0, 0, 0, 0))
    }

    @Test
    fun `CSV gives back every transaction into an empty database and adds nothing to its own`() = runBlocking<Unit> {
        val before = export(holder)
        val (result, after) = throughEmpty("csv.db", csv(before))
        assertThat(result).isInstanceOf(FileImportResult.Imported::class.java)
        assertThat(after).isEqualTo(before)
        assertThat(holder.withDatabase { it.importFileSafely(csv(before), pln) }).isEqualTo(FileImportResult.Imported(0, 10, 0, 0, 0, 0))
    }

    @Test
    fun `a transfer between currencies comes back by CSV, and by QIF from its other side in the file`() = runBlocking<Unit> {
        holder.withDatabase { db ->
            db.ledgerDao().insert(TxnEntity(9, d("2026-01-12"), 1, null, null, "Kantor", -43_000, null, TransactionStatus.CLEARED))
            db.ledgerDao().insert(TransferEntity(3, 9, null, 3, 10_000, TransactionStatus.CLEARED))
            // One from a split line, the other way.
            db.ledgerDao().insert(TxnEntity(10, d("2026-01-13"), 3, null, null, "Kantor", -3_000, null, TransactionStatus.UNRECONCILED))
            db.ledgerDao().insert(SplitEntity(10, 10, 10, null, -1_000, "opłata"))
            db.ledgerDao().insert(SplitEntity(11, 10, null, null, -2_000, "wymiana"))
            db.ledgerDao().insert(TransferEntity(4, 10, 11, 1, 8_600, TransactionStatus.UNRECONCILED))
        }
        val before = export(holder)
        val (byCsv, afterCsv) = throughEmpty("csv.db", csv(before))
        assertThat(byCsv).isInstanceOf(FileImportResult.Imported::class.java)
        assertThat(afterCsv).isEqualTo(before)
        val (byQif, afterQif) = throughEmpty("qif.db", qif(before))
        assertThat(byQif).isInstanceOf(FileImportResult.Imported::class.java)
        assertThat(afterQif).isEqualTo(before)
        assertThat((holder.withDatabase { it.importFileSafely(qif(before), pln) } as FileImportResult.Imported).added).isEqualTo(0)
    }

    @Test
    fun `a QIF transfer between currencies without its other side in the file is refused`() = runBlocking<Unit> {
        holder.withDatabase { db ->
            db.ledgerDao().insert(TxnEntity(9, d("2026-01-12"), 1, null, null, "Kantor", -43_000, null, TransactionStatus.CLEARED))
            db.ledgerDao().insert(TransferEntity(3, 9, null, 3, 10_000, TransactionStatus.CLEARED))
        }
        // Each transfer once leaves out the side that receives.
        val once = (QifFormat.read(QifFormat.write(export(holder), QifOptions(transfersOnce = true)), false, today) as ReadResult.Read).contents
        val (result, after) = throughEmpty("once.db", once)
        assertThat((result as FileImportResult.Refused).problem).isEqualTo(FileImportProblem.NO_RECEIVED_AMOUNT)
        assertThat(after.flatMap { it.transactions }).isEmpty()
    }

    /** Per account: how many transactions and transfers received, and their total in minor units. */
    private suspend fun totals(holder: DatabaseHolder): Map<Long, Long> = holder.withDatabase { db ->
        val dao = db.interchangeDao()
        val sums = mutableMapOf<Long, Long>()
        dao.txnsIn(whole.start, whole.end).forEach { sums[it.accountId] = (sums[it.accountId] ?: 0) + it.amountMinor }
        dao.transfersIn(whole.start, whole.end).forEach { sums[it.targetAccountId] = (sums[it.targetAccountId] ?: 0) + it.targetAmountMinor }
        sums
    }

    @Test
    fun `what CSV cannot give back in the same shape is still found already here`() = runBlocking<Unit> {
        holder.withDatabase { db ->
            val dao = db.ledgerDao()
            // Two on one day at one payee, which CSV joins into one split.
            dao.insert(TxnEntity(20, d("2026-03-02"), 1, 10, null, "Biedronka", -1_000, "chleb", TransactionStatus.CLEARED))
            dao.insert(TxnEntity(21, d("2026-03-02"), 1, 11, null, "Biedronka", -450, null, TransactionStatus.CLEARED))
            // A split with its own memo, which CSV does not write.
            dao.insert(TxnEntity(22, d("2026-03-03"), 1, null, null, "Rossmann", -3_000, "zakupy tygodniowe", TransactionStatus.UNRECONCILED))
            dao.insert(SplitEntity(20, 22, 10, null, -1_000, null))
            dao.insert(SplitEntity(21, 22, 11, null, -2_000, "owoce"))
            // A split with a transfer line whose receiving side CSV joins with a neighbor there into a split too.
            dao.insert(TxnEntity(23, d("2026-03-04"), 2, null, null, "Wspólne", -7_000, null, TransactionStatus.UNRECONCILED))
            dao.insert(SplitEntity(22, 23, 10, null, -2_000, "kolacja"))
            dao.insert(SplitEntity(23, 23, null, null, -5_000, "na wspólne konto"))
            dao.insert(TransferEntity(20, 23, 23, 1, 5_000, TransactionStatus.UNRECONCILED))
            dao.insert(TxnEntity(24, d("2026-03-04"), 1, 12, null, "Wspólne", 1_500, "zwrot", TransactionStatus.UNRECONCILED))
        }
        val before = export(holder)
        val expected = totals(holder)
        for ((format, contents) in listOf("QIF" to qif(before), "CSV" to csv(before))) {
            val result = holder.withDatabase { it.importFileSafely(contents, pln) }
            assertWithMessage("$format added").that((result as FileImportResult.Imported).added).isEqualTo(0)
            val fresh = newDatabase("$format-totals.db")
            fresh.withDatabase { it.importFileSafely(contents, pln) }
            assertWithMessage("$format totals").that(totals(fresh)).isEqualTo(expected)
            fresh.database.value?.close()
        }
        assertThat(export(holder)).isEqualTo(before)
    }
}
