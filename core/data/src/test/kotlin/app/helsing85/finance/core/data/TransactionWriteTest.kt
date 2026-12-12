package app.helsing85.finance.core.data

import androidx.room3.Room
import app.helsing85.finance.core.database.AccountEntity
import app.helsing85.finance.core.database.CategoryEntity
import app.helsing85.finance.core.database.CurrencyEntity
import app.helsing85.finance.core.database.TalarekDatabase
import app.helsing85.finance.core.database.talarekDefaults
import app.helsing85.finance.core.domain.TransactionViolation
import app.helsing85.finance.core.domain.accountBalance
import app.helsing85.finance.core.model.AccountId
import app.helsing85.finance.core.model.CategoryId
import app.helsing85.finance.core.model.Split
import app.helsing85.finance.core.model.SplitId
import app.helsing85.finance.core.model.Transaction
import app.helsing85.finance.core.model.TransactionId
import app.helsing85.finance.core.model.TransactionStatus.CLEARED
import app.helsing85.finance.core.model.TransactionStatus.UNRECONCILED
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

class TransactionWriteTest {
    @get:Rule val folder = TemporaryFolder()

    private val day = LocalDate.of(2026, 3, 15)
    private val a = AccountId(1)
    private val b = AccountId(2)
    private val e = AccountId(3)
    private val food = CategoryId(1)
    private val fun_ = CategoryId(2)
    private lateinit var holder: DatabaseHolder
    private lateinit var repository: LedgerRepository

    @Before
    fun setUp(): Unit = runBlocking {
        val file = File(folder.root, "test.db")
        holder = DatabaseHolder(Dispatchers.IO) { Room.databaseBuilder<TalarekDatabase>(file.path).talarekDefaults().build() }
        repository = LedgerRepository(holder)
        holder.withDatabase { db ->
            val dao = db.ledgerDao()
            dao.upsert(CurrencyEntity("PLN", 2))
            dao.upsert(CurrencyEntity("EUR", 2))
            dao.insert(AccountEntity(id = 1, name = "A", type = "Bank", currencyCode = "PLN"))
            dao.insert(AccountEntity(id = 2, name = "B", type = "Bank", currencyCode = "PLN"))
            dao.insert(AccountEntity(id = 3, name = "E", type = "Cash", currencyCode = "EUR"))
            dao.insert(CategoryEntity(id = 1, name = "Food", color = 0))
            dao.insert(CategoryEntity(id = 2, name = "Fun", color = 0))
        }
    }

    @After
    fun tearDown() {
        holder.database.value?.close()
    }

    private fun plain(amount: Long = -500, category: CategoryId? = food) = Transaction(
        TransactionId.NEW, day, a, category, null, "Shop", amount, "Note", UNRECONCILED,
    )

    private fun split(amount: Long, category: CategoryId? = food, leg: TransferLeg? = null) =
        Split(SplitId(0), category, null, amount, "Line", leg)

    private suspend fun saved(transaction: Transaction): TransactionId =
        (repository.save(transaction) as SaveResult.Saved).id

    /** What was stored, with the ids the database chose taken out. */
    private fun Transaction.withoutSplitIds() = copy(splits = splits.map { it.copy(id = SplitId(0)) })

    private suspend fun balances(vararg model: Transaction) = listOf(a, b, e).forEach { account ->
        val overview = repository.overview(day).first().accounts.first { it.id == account.value }
        assertThat(overview.balanceMinor).isEqualTo(accountBalance(account, day, model.asList()))
    }

    @Test
    fun `a plain row comes back as it was saved`() = runBlocking {
        val id = saved(plain())
        assertThat(repository.transaction(id)).isEqualTo(plain().copy(id = id))
    }

    @Test
    fun `splits and their transfers come back as they were saved, and balances agree with the domain`() = runBlocking {
        val model = plain(amount = -600, category = null).copy(
            splits = listOf(
                split(-100),
                split(-200, category = null, leg = TransferLeg(b, 200, CLEARED)),
                split(-300, category = null, leg = TransferLeg(e, 75, VOID)),
            ),
        )
        val id = saved(model)
        val stored = repository.transaction(id)!!
        assertThat(stored.withoutSplitIds()).isEqualTo(model.copy(id = id))
        balances(stored)
    }

    @Test
    fun `a cross-currency transfer keeps both amounts`() = runBlocking {
        val model = plain(amount = -4000, category = null).copy(transfer = TransferLeg(e, 900, UNRECONCILED))
        val id = saved(model)
        assertThat(repository.transaction(id)).isEqualTo(model.copy(id = id))
        balances(model)
    }

    @Test
    fun `editing replaces the splits and transfers, leaving none behind`() = runBlocking {
        val first = plain(amount = -300, category = null).copy(
            splits = listOf(split(-100), split(-200, category = null, leg = TransferLeg(b, 200, UNRECONCILED))),
        )
        val id = saved(first)
        val second = plain(amount = -700, category = fun_).copy(id = id, payee = "Other")
        assertThat(saved(second)).isEqualTo(id)

        assertThat(repository.transaction(id)).isEqualTo(second)
        holder.withDatabase { db ->
            assertThat(db.ledgerDao().splitsOf(id.value)).isEmpty()
            assertThat(db.ledgerDao().transfersOf(id.value)).isEmpty()
        }
        balances(second)
    }

    @Test
    fun `turning a split into a transfer and back works`() = runBlocking {
        val id = saved(plain(amount = -300, category = null).copy(splits = listOf(split(-300))))
        val transfer = plain(amount = -300, category = null).copy(id = id, transfer = TransferLeg(b, 300, CLEARED))
        saved(transfer)
        assertThat(repository.transaction(id)).isEqualTo(transfer)
        val splitAgain = plain(amount = -300, category = null).copy(id = id, splits = listOf(split(-300)))
        saved(splitAgain)
        assertThat(repository.transaction(id)!!.withoutSplitIds()).isEqualTo(splitAgain)
    }

    @Test
    fun `a save that breaks a rule writes nothing`() = runBlocking {
        val refused = repository.save(plain(amount = -300, category = null).copy(splits = listOf(split(-100))))
        assertThat(refused).isEqualTo(SaveResult.Refused(setOf(TransactionViolation.SPLITS_DO_NOT_ADD_UP)))
        assertThat(repository.overview(day).first().accounts.first().balanceMinor).isEqualTo(0)
        holder.withDatabase { assertThat(it.overviewDao().transactionCount()).isEqualTo(0) }
    }

    @Test
    fun `a failure partway through leaves the old row untouched`() = runBlocking {
        val id = saved(plain())
        val brokenSplit = plain(amount = -300, category = null).copy(
            id = id,
            splits = listOf(split(-300, category = CategoryId(999))),
        )
        assertThat(runCatching { repository.save(brokenSplit) }.isFailure).isTrue()
        assertThat(repository.transaction(id)).isEqualTo(plain().copy(id = id))
    }

    @Test
    fun `deleting takes both sides of a transfer with it`() = runBlocking {
        val id = saved(plain(amount = -300, category = null).copy(transfer = TransferLeg(b, 300, CLEARED)))
        assertThat(repository.ledger(2).first()).hasSize(1)
        repository.deleteTransaction(id)
        assertThat(repository.transaction(id)).isNull()
        assertThat(repository.ledger(1).first()).isEmpty()
        assertThat(repository.ledger(2).first()).isEmpty()
        balances()
    }

    @Test
    fun `deleting several takes each one's splits and transfers, and leaves the rest`() = runBlocking {
        val transfer = saved(plain(amount = -300, category = null).copy(transfer = TransferLeg(b, 300, CLEARED)))
        val splitted = saved(plain(amount = -700).copy(categoryId = null, splits = listOf(split(-500), split(-200, category = null, leg = TransferLeg(b, 200, CLEARED)))))
        val kept = plain(amount = -50)
        val keptId = saved(kept)
        repository.deleteTransactions(listOf(transfer, splitted))
        assertThat(repository.transaction(transfer)).isNull()
        assertThat(repository.transaction(splitted)).isNull()
        assertThat(repository.ledger(2).first()).isEmpty()
        assertThat(repository.ledger(1).first().map { it.txnId }).containsExactly(keptId.value)
        balances(kept.copy(id = keptId))
    }

    @Test
    fun `two splits sending to one account make two separate lines there, each with its own balance`() = runBlocking {
        saved(
            plain(amount = -300, category = null).copy(
                splits = listOf(
                    split(-100, category = null, leg = TransferLeg(b, 100, CLEARED)),
                    split(-200, category = null, leg = TransferLeg(b, 200, CLEARED)),
                ),
            ),
        )
        val lines = repository.ledger(2).first()
        assertThat(lines.map { it.transferId }.toSet()).hasSize(2)
        assertThat(lines.map { it.amountMinor }).containsExactly(200L, 100L).inOrder()
        assertThat(lines.map { it.balanceMinor }).containsExactly(300L, 100L).inOrder()
    }

    @Test
    fun `memo history covers transactions and split lines, newest first, once each`() = runBlocking {
        saved(plain().copy(memo = "Old", date = day.minusDays(2)))
        saved(plain(amount = -100, category = null).copy(memo = null, date = day.minusDays(1), splits = listOf(split(-100).copy(memo = "From a line"))))
        saved(plain().copy(memo = "New"))
        saved(plain().copy(memo = "Old", date = day.minusDays(3)))
        saved(plain().copy(memo = ""))
        assertThat(repository.editorChoices(day).first().memos).containsExactly("New", "From a line", "Old").inOrder()
    }

    @Test
    fun `the usual category needs more than three uses by that payee`() = runBlocking {
        repeat(3) { saved(plain()) }
        assertThat(repository.usualCategory("Shop")).isNull()
        saved(plain())
        assertThat(repository.usualCategory("Shop")).isEqualTo(food)
        assertThat(repository.usualCategory("Elsewhere")).isNull()
    }

    @Test
    fun `a memo's usual category counts split lines and whole transactions`() = runBlocking {
        saved(plain(amount = -300, category = null).copy(splits = listOf(split(-100, category = fun_), split(-200, category = fun_))))
        saved(plain(category = fun_).copy(memo = "Line"))
        assertThat(repository.usualCategoryForMemo("Line")).isNull()
        saved(plain(category = fun_).copy(memo = "Line"))
        assertThat(repository.usualCategoryForMemo("Line")).isEqualTo(fun_)
        // A split's own row has no category, so its memo counts for nothing.
        assertThat(repository.usualCategoryForMemo("Note")).isNull()
    }

    @Test
    fun `the choices hold children after their parents and payees newest first`() = runBlocking {
        holder.withDatabase { db ->
            db.ledgerDao().insert(CategoryEntity(id = 3, parentId = 1, name = "Apples", color = 0))
        }
        saved(plain().copy(payee = "Old", date = day.minusDays(1)))
        saved(plain().copy(payee = "New"))
        saved(plain().copy(payee = ""))
        val choices = repository.editorChoices(day).first()
        assertThat(choices.categories.map { it.parentName to it.name })
            .containsExactly(null to "Food", "Food" to "Apples", null to "Fun").inOrder()
        assertThat(choices.payees).containsExactly("New", "Old").inOrder()
    }
}
