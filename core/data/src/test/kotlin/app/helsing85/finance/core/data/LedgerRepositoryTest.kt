package app.helsing85.finance.core.data

import androidx.room3.Room
import app.helsing85.finance.core.database.AccountEntity
import app.helsing85.finance.core.database.CurrencyEntity
import app.helsing85.finance.core.database.SplitEntity
import app.helsing85.finance.core.database.TalarekDatabase
import app.helsing85.finance.core.database.TransferEntity
import app.helsing85.finance.core.database.TxnEntity
import app.helsing85.finance.core.database.talarekDefaults
import app.helsing85.finance.core.domain.accountBalance
import app.helsing85.finance.core.model.AccountId
import app.helsing85.finance.core.model.Transaction
import app.helsing85.finance.core.model.TransactionId
import app.helsing85.finance.core.model.TransactionStatus.CLEARED
import app.helsing85.finance.core.model.TransactionStatus.VOID
import app.helsing85.finance.core.model.TransferLeg
import com.google.common.truth.Truth.assertThat
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LedgerRepositoryTest {
    @get:Rule val folder = TemporaryFolder()

    private val day = LocalDate.of(2026, 3, 15)
    private lateinit var file: File
    private lateinit var holder: DatabaseHolder
    private lateinit var repository: LedgerRepository

    private fun open() = Room.databaseBuilder<TalarekDatabase>(file.path).talarekDefaults().build()

    private val db get() = holder.database.value!!

    @Before
    fun setUp(): Unit = runBlocking {
        file = File(folder.root, "test.db")
        holder = DatabaseHolder(Dispatchers.IO, ::open)
        holder.ensureOpen()
        repository = LedgerRepository(holder)
        db.ledgerDao().upsert(CurrencyEntity("PLN", 2))
        db.ledgerDao().upsert(CurrencyEntity("EUR", 2))
        db.ledgerDao().insert(AccountEntity(id = 1, name = "A", type = "Bank", currencyCode = "PLN"))
        db.ledgerDao().insert(AccountEntity(id = 2, name = "B", type = "Bank", currencyCode = "PLN"))
        db.ledgerDao().insert(AccountEntity(id = 3, name = "E", type = "Cash", currencyCode = "EUR"))
    }

    @After
    fun tearDown() {
        holder.database.value?.close()
    }

    private suspend fun txn(id: Long, date: LocalDate, amount: Long, voided: Boolean = false, target: Long? = null, targetAmount: Long = 0, targetVoid: Boolean = false): Transaction {
        db.ledgerDao().insert(TxnEntity(id = id, date = date, accountId = 1, amountMinor = amount, status = if (voided) VOID else CLEARED))
        val leg = target?.let {
            db.ledgerDao().insert(TransferEntity(txnId = id, targetAccountId = it, targetAmountMinor = targetAmount, status = if (targetVoid) VOID else CLEARED))
            TransferLeg(AccountId(it), targetAmount, if (targetVoid) VOID else CLEARED)
        }
        return Transaction(TransactionId(id), date, AccountId(1), null, null, null, amount, null, if (voided) VOID else CLEARED, transfer = leg)
    }

    @Test
    fun `the overview and the last ledger line agree with the domain's balance`() = runBlocking {
        val model = listOf(
            txn(1, day.minusDays(9), 10_000),
            txn(2, day.minusDays(8), -2_500, target = 2, targetAmount = 2_500),
            txn(3, day.minusDays(7), -4_000, target = 3, targetAmount = 900),
            txn(4, day.minusDays(6), -111, voided = true),
            txn(5, day.minusDays(5), -222, voided = true, target = 2, targetAmount = 222),
            txn(6, day.minusDays(4), -333, target = 2, targetAmount = 333, targetVoid = true),
            txn(7, day.plusDays(1), -999),
        )
        val overview = repository.overview(day).first()
        overview.accounts.forEach { account ->
            assertThat(account.balanceMinor).isEqualTo(accountBalance(AccountId(account.id), day, model))
            val allTime = accountBalance(AccountId(account.id), day.plusDays(1), model)
            assertThat(repository.ledger(account.id).first().first().balanceMinor).isEqualTo(allTime)
        }
    }

    @Test
    fun `the ledger is newest first, shows void lines without counting them, and marks incoming transfers`() = runBlocking {
        txn(1, day.minusDays(2), 1000)
        txn(2, day.minusDays(1), -100, voided = true)
        txn(3, day, -200, target = 2, targetAmount = 200)
        val lines = repository.ledger(1).first()
        assertThat(lines.map { it.txnId }).containsExactly(3L, 2L, 1L).inOrder()
        assertThat(lines.map { it.balanceMinor }).containsExactly(800L, 1000L, 1000L).inOrder()
        assertThat(lines.first().otherAccountName).isEqualTo("B")
        assertThat(lines.first().isIncoming).isFalse()

        val incoming = repository.ledger(2).first().single()
        assertThat(incoming.isIncoming).isTrue()
        assertThat(incoming.amountMinor).isEqualTo(200)
        assertThat(incoming.otherAccountName).isEqualTo("A")
    }

    @Test
    fun `a split counts once and says how many parts it has`() = runBlocking {
        txn(1, day, -300)
        db.ledgerDao().insert(SplitEntity(txnId = 1, amountMinor = -100))
        db.ledgerDao().insert(SplitEntity(txnId = 1, amountMinor = -200))
        val line = repository.ledger(1).first().single()
        assertThat(line.splitCount).isEqualTo(2)
        assertThat(line.balanceMinor).isEqualTo(-300)
    }

    @Test
    fun `a flow follows the database across a replacement`() = runBlocking {
        txn(1, day, 111)
        assertThat(repository.overview(day).first().accounts.first().balanceMinor).isEqualTo(111)
        holder.whileClosed {
            file.delete()
            File(file.path + "-wal").delete()
            File(file.path + "-shm").delete()
        }
        assertThat(repository.overview(day).first().accounts).isEmpty()
    }

    @Test
    fun `the database reopens even if the work with it closed fails`() = runBlocking {
        val failure = runCatching { holder.whileClosed { error("boom") } }
        assertThat(failure.isFailure).isTrue()
        assertThat(holder.database.value).isNotNull()
    }
}
