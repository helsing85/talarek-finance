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
import app.helsing85.finance.core.domain.interchange.FileLine
import app.helsing85.finance.core.domain.interchange.FileTransaction
import app.helsing85.finance.core.domain.report.DateRange
import app.helsing85.finance.core.model.TransactionStatus
import com.google.common.truth.Truth.assertThat
import java.io.File
import java.math.BigDecimal
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class InterchangeExportTest {
    @get:Rule val folder = TemporaryFolder()

    private lateinit var holder: DatabaseHolder

    private fun d(text: String) = LocalDate.parse(text)
    private fun n(text: String) = BigDecimal(text)

    @Before
    fun setUp(): Unit = runBlocking {
        holder = DatabaseHolder(Dispatchers.IO) { Room.databaseBuilder<TalarekDatabase>(File(folder.root, "t.db").path).talarekDefaults().build() }
        holder.ensureOpen()
        holder.withDatabase { db ->
            val dao = db.ledgerDao()
            dao.upsert(CurrencyEntity("PLN", 2))
            dao.upsert(CurrencyEntity("JPY", 0))
            dao.insert(AccountEntity(1, name = "Checking", type = "Bank", currencyCode = "PLN"))
            dao.insert(AccountEntity(2, name = "Yen", type = "Cash", currencyCode = "JPY"))
            dao.insert(AccountEntity(3, name = "Archive", type = "Loan", currencyCode = "PLN"))
            dao.insert(CategoryEntity(10, null, "Food", 0))
            dao.insert(CategoryEntity(11, 10, "Fruit", 0))
            db.catalogDao().insert(ProjectEntity(19, null, "Home"))
            db.catalogDao().insert(ProjectEntity(20, 19, "Kitchen"))
            dao.insert(TxnEntity(1, d("2026-01-02"), 1, 11, 20, "Shop", -1_250, "apples", TransactionStatus.CLEARED))
            dao.insert(TxnEntity(2, d("2026-01-03"), 1, null, null, "Trip", -3_000, "note", TransactionStatus.RECONCILED))
            dao.insert(SplitEntity(5, 2, 10, null, -1_000, "lunch"))
            dao.insert(SplitEntity(6, 2, null, 20, -2_000, "cash"))
            dao.insert(TransferEntity(1, 2, 6, 2, 3_000, TransactionStatus.UNRECONCILED))
            dao.insert(TxnEntity(3, d("2026-01-01"), 2, null, null, "Back", -500, null, TransactionStatus.UNRECONCILED))
            dao.insert(TransferEntity(2, 3, null, 1, 1_000, TransactionStatus.VOID))
            dao.insert(TxnEntity(4, d("2025-12-31"), 1, null, null, "Old", -1, null, TransactionStatus.UNRECONCILED))
        }
    }

    @After
    fun tearDown() {
        holder.database.value?.close()
    }

    @Test
    fun `each account has its own transactions and the transfers it receives, by date`() = runBlocking<Unit> {
        val accounts = holder.withDatabase { it.exportAccounts(DateRange(d("2026-01-01"), d("2026-12-31"))) }
        assertThat(accounts.map { it.name to it.type }).containsExactly("Archive" to "Loan", "Checking" to "Bank", "Yen" to "Cash").inOrder()
        assertThat(accounts[0].transactions).isEmpty()
        assertThat(accounts[1].transactions).containsExactly(
            FileTransaction(
                "Checking", d("2026-01-01"), n("10.00"), "Back", status = TransactionStatus.VOID, transferAccount = "Yen",
                amountTo = n("-500"), statusTo = TransactionStatus.UNRECONCILED,
            ),
            FileTransaction("Checking", d("2026-01-02"), n("-12.50"), "Shop", "apples", TransactionStatus.CLEARED, "Food:Fruit", "Home:Kitchen"),
            FileTransaction(
                "Checking", d("2026-01-03"), n("-30.00"), "Trip", "note", TransactionStatus.RECONCILED,
                lines = listOf(
                    FileLine(n("-10.00"), "Food", memo = "lunch"),
                    FileLine(n("-20.00"), project = "Home:Kitchen", memo = "cash", transferAccount = "Yen", amountTo = n("3000"), statusTo = TransactionStatus.UNRECONCILED),
                ),
            ),
        ).inOrder()
        assertThat(accounts[2].transactions).containsExactly(
            FileTransaction(
                "Yen", d("2026-01-01"), n("-500"), "Back", transferAccount = "Checking", amountTo = n("10.00"), statusTo = TransactionStatus.VOID,
            ),
            FileTransaction(
                "Yen", d("2026-01-03"), n("3000"), "Trip", "cash", TransactionStatus.UNRECONCILED, project = "Home:Kitchen",
                transferAccount = "Checking", amountTo = n("-20.00"), statusTo = TransactionStatus.RECONCILED,
            ),
        ).inOrder()
    }

    @Test
    fun `chosen accounts only`() = runBlocking<Unit> {
        val accounts = holder.withDatabase { it.exportAccounts(DateRange(d("2025-01-01"), d("2025-12-31")), setOf(1L)) }
        assertThat(accounts.map { it.name }).containsExactly("Checking")
        assertThat(accounts.single().transactions.map { it.payee }).containsExactly("Old")
    }

    @Test
    fun `the span runs from the first transaction's day to the last's`() = runBlocking<Unit> {
        assertThat(holder.withDatabase { it.transactionSpan() }).isEqualTo(DateRange(d("2025-12-31"), d("2026-01-03")))
        holder.withDatabase { db -> listOf(1L, 2L, 3L, 4L).forEach { id -> db.ledgerDao().run { deleteTransfersOf(id); deleteSplitsOf(id); deleteTxn(id) } } }
        assertThat(holder.withDatabase { it.transactionSpan() }).isNull()
    }
}
