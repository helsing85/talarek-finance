package app.helsing85.finance.core.data

import androidx.room3.Room
import app.helsing85.finance.core.database.AccountEntity
import app.helsing85.finance.core.database.CategoryEntity
import app.helsing85.finance.core.database.CurrencyEntity
import app.helsing85.finance.core.database.TalarekDatabase
import app.helsing85.finance.core.database.talarekDefaults
import app.helsing85.finance.core.domain.TransactionViolation
import app.helsing85.finance.core.domain.interchange.CsvFormat
import app.helsing85.finance.core.domain.interchange.FileContents
import app.helsing85.finance.core.domain.interchange.ReadResult
import app.helsing85.finance.core.model.CurrencyCode
import com.google.common.truth.Truth.assertThat
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class InterchangeImportTest {
    @get:Rule val folder = TemporaryFolder()

    private lateinit var holder: DatabaseHolder
    private val pln = FileImportOptions(newAccountCurrency = CurrencyCode("PLN"))

    @Before
    fun setUp(): Unit = runBlocking {
        holder = DatabaseHolder(Dispatchers.IO) { Room.databaseBuilder<TalarekDatabase>(File(folder.root, "t.db").path).talarekDefaults().build() }
        holder.ensureOpen()
        holder.withDatabase { db ->
            db.ledgerDao().upsert(CurrencyEntity("PLN", 2))
            db.ledgerDao().upsert(CurrencyEntity("JPY", 0))
            db.ledgerDao().insert(AccountEntity(1, name = "Checking", type = "Bank", currencyCode = "PLN"))
            db.ledgerDao().insert(AccountEntity(2, name = "Yen", type = "Cash", currencyCode = "JPY"))
            db.ledgerDao().insert(CategoryEntity(10, null, "Food", 0))
        }
    }

    @After
    fun tearDown() {
        holder.database.value?.close()
    }

    private fun csv(vararg lines: String): FileContents =
        (CsvFormat.read((listOf("Account,Date,Amount,AmountTo,Status,StatusTo,Payee,Category,Project,Memo") + lines).joinToString("\n"), false, LocalDate.of(2026, 11, 19)) as ReadResult.Read).contents

    private suspend fun import(contents: FileContents, options: FileImportOptions = pln) = holder.withDatabase { it.importFileSafely(contents, options) }

    private suspend fun counts() = holder.withDatabase { db ->
        val dao = db.interchangeDao()
        val from = LocalDate.of(1, 1, 1)
        val to = LocalDate.of(9999, 1, 1)
        listOf(dao.accounts().size, dao.categories().size, dao.projects().size, dao.txnsIn(from, to).size, dao.splitsIn(from, to).size, dao.transfersIn(from, to).size)
    }

    private val sample = arrayOf(
        "Checking,2026-01-02,-12.50,,C,,Shop,food:Fruit,Home,apples",
        "Checking,2026-01-03,-10.00,,,,Trip,Food,,lunch",
        "Checking,2026-01-03,-20.00,20.00,,,Trip,[Savings],,cash",
        "Savings,2026-01-03,20.00,-20.00,,,Trip,[Checking],,cash",
        "Savings,2026-01-04,5.00,-5.00,R,C,Back,[Checking],,",
        "Checking,2026-01-04,-5.00,5.00,C,R,Back,[Savings],,",
    )

    @Test
    fun `names are found or made, and both sides of a transfer become one`() = runBlocking<Unit> {
        val result = import(csv(*sample))
        assertThat(result).isEqualTo(FileImportResult.Imported(added = 3, skipped = 0, joined = 2, newAccounts = 1, newCategories = 1, newProjects = 1))
        // Accounts, categories (Food reused by case, Fruit new), projects, transactions, split lines, transfers.
        assertThat(counts()).containsExactly(3, 2, 1, 3, 2, 2).inOrder()
    }

    @Test
    fun `importing again adds nothing`() = runBlocking<Unit> {
        import(csv(*sample))
        // Both sides of each transfer are already here, so all five lines are skipped and none is joined.
        assertThat(import(csv(*sample))).isEqualTo(FileImportResult.Imported(0, 5, 0, 0, 0, 0))
        // From the other side's file alone, the transfers are known too.
        assertThat(import(csv(sample[3], sample[4]))).isEqualTo(FileImportResult.Imported(0, 2, 0, 0, 0, 0))
        assertThat(counts()).containsExactly(3, 2, 1, 3, 2, 2).inOrder()
    }

    @Test
    fun `two alike in the file, one in the database, add one`() = runBlocking<Unit> {
        import(csv("Checking,2026-01-02,-1.00,,,,Shop,,,"))
        assertThat(import(csv("Checking,2026-01-02,-1.00,,,,Shop,,,", "Checking,2026-01-02,-1.00,,,,,,,", "Checking,2026-01-02,-1.00,,,,Shop,,,")))
            .isEqualTo(FileImportResult.Imported(2, 1, 0, 0, 0, 0))
    }

    @Test
    fun `a new account in a currency no account used gets the currency with its decimals`() = runBlocking<Unit> {
        val usd = FileImportOptions(newAccountCurrency = CurrencyCode("USD"))
        assertThat(import(csv("Dollars,2026-01-02,-1.50,,,,Shop,,,"), usd)).isEqualTo(FileImportResult.Imported(1, 0, 0, 1, 0, 0))
        assertThat(holder.withDatabase { it.interchangeDao().currencies() }).contains(CurrencyEntity("USD", 2))
        // Kuwaiti dinars have three decimals: an amount with three is fine, and the currency row says so.
        val kwd = FileImportOptions(newAccountCurrency = CurrencyCode("KWD"))
        assertThat(import(csv("Dinars,2026-01-02,-1.5,,,,Shop,,,"), kwd)).isEqualTo(FileImportResult.Imported(1, 0, 0, 1, 0, 0))
        assertThat(holder.withDatabase { it.interchangeDao().currencies() }).contains(CurrencyEntity("KWD", 3))
    }

    @Test
    fun `a file without accounts goes into the chosen one`() = runBlocking<Unit> {
        val contents = (CsvFormat.read("Date,Amount,Payee\n2026-01-02,-1.50,Shop", false, LocalDate.of(2026, 11, 19)) as ReadResult.Read).contents
        assertThat(import(contents)).isEqualTo(FileImportResult.Refused(FileImportProblem.NEEDS_ACCOUNT))
        assertThat(import(contents, pln.copy(fallbackAccount = 2)).let { it as FileImportResult.Refused }.problem).isEqualTo(FileImportProblem.TOO_MANY_DECIMALS)
        assertThat(import(contents, pln.copy(fallbackAccount = 1))).isEqualTo(FileImportResult.Imported(1, 0, 0, 0, 0, 0))
    }

    @Test
    fun `a refusal leaves nothing behind, not even new names`() = runBlocking<Unit> {
        val before = counts()
        assertThat(import(csv("New,2026-01-02,-1.00,,,,Shop,New category,,", "Yen,2026-01-02,-1.50,,,,Shop,,,")))
            .isEqualTo(FileImportResult.Refused(FileImportProblem.TOO_MANY_DECIMALS, 3))
        assertThat(import(csv("Checking,2026-01-02,-100.00,,,,Shop,[Yen],,")))
            .isEqualTo(FileImportResult.Refused(FileImportProblem.NO_RECEIVED_AMOUNT, 2))
        val notAdding = (CsvFormat.read("Account,Date,Amount,Payee,Category\nChecking,2026-01-02,-1.00,Shop,[Checking]", false, LocalDate.of(2026, 11, 19)) as ReadResult.Read).contents
        assertThat(import(notAdding)).isEqualTo(FileImportResult.Refused(FileImportProblem.BREAKS_RULES, 2, setOf(TransactionViolation.TRANSFER_TO_SAME_ACCOUNT)))
        assertThat(counts()).isEqualTo(before)
    }

    @Test
    fun `a cross-currency transfer takes what the file says the other account receives`() = runBlocking<Unit> {
        assertThat(import(csv("Checking,2026-01-02,-100.00,2500,,,Shop,[Yen],,"))).isEqualTo(FileImportResult.Imported(1, 0, 0, 0, 0, 0))
        val leg = holder.withDatabase { it.interchangeDao().transfersIn(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31)).single() }
        assertThat(leg.targetAmountMinor).isEqualTo(2500L)
    }

    @Test
    fun `a transfer that CSV made a split line on both sides is written once`() = runBlocking<Unit> {
        val contents = csv(
            "Checking,2026-01-05,-5.00,5.00,,,Pay,[Savings],,",
            "Checking,2026-01-05,-1.00,,,,Pay,Food,,",
            "Savings,2026-01-05,5.00,-5.00,,,Pay,[Checking],,",
            "Savings,2026-01-05,2.00,,,,Pay,Food,,",
        )
        assertThat(contents.transactions.map { it.lines.size }).containsExactly(2, 2).inOrder()
        assertThat(import(contents)).isEqualTo(FileImportResult.Imported(2, 0, 1, 1, 0, 0))
        val balances = holder.withDatabase { db ->
            val dao = db.interchangeDao()
            val from = LocalDate.of(2026, 1, 1)
            val to = LocalDate.of(2026, 12, 31)
            val names = dao.accounts().associate { it.id to it.name }
            val sums = mutableMapOf<String, Long>()
            dao.txnsIn(from, to).forEach { sums.merge(names.getValue(it.accountId), it.amountMinor, Long::plus) }
            dao.transfersIn(from, to).forEach { sums.merge(names.getValue(it.targetAccountId), it.targetAmountMinor, Long::plus) }
            sums
        }
        assertThat(balances).containsExactly("Checking", -600L, "Savings", 700L)
    }
}
