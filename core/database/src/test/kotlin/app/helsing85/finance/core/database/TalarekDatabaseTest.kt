package app.helsing85.finance.core.database

import androidx.room3.Room
import androidx.room3.useReaderConnection
import androidx.room3.useWriterConnection
import androidx.room3.withWriteTransaction
import androidx.sqlite.SQLiteException
import app.helsing85.finance.core.domain.accountBalance
import app.helsing85.finance.core.model.AccountId
import app.helsing85.finance.core.model.Transaction
import app.helsing85.finance.core.model.TransactionId
import app.helsing85.finance.core.model.TransactionStatus
import app.helsing85.finance.core.model.TransactionStatus.CLEARED
import app.helsing85.finance.core.model.TransactionStatus.VOID
import app.helsing85.finance.core.model.TransferLeg
import com.google.common.truth.Truth.assertThat
import java.io.File
import java.math.BigDecimal
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TalarekDatabaseTest {
    @get:Rule val folder = TemporaryFolder()

    private lateinit var file: File
    private lateinit var db: TalarekDatabase
    private val day = LocalDate.of(2026, 3, 15)
    private val FULL = "2"

    private fun open(): TalarekDatabase =
        Room.databaseBuilder<TalarekDatabase>(file.path).talarekDefaults().build()

    @Before
    fun setUp() {
        file = File(folder.root, "test.db")
        db = open()
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun pragma(name: String): String = runBlocking {
        db.useReaderConnection { connection ->
            connection.usePrepared("PRAGMA $name") { statement ->
                if (statement.step()) statement.getText(0) else ""
            }
        }
    }

    private fun write(sql: String) = runBlocking {
        db.withWriteTransaction {
            usePrepared(sql) { it.step() }
        }
    }

    private fun account(name: String, currency: String = "PLN"): Long = runBlocking {
        db.ledgerDao().upsert(CurrencyEntity(currency, 2))
        db.ledgerDao().insert(AccountEntity(name = name, type = "Bank", currencyCode = currency))
    }

    private fun txn(account: Long, amount: Long, date: LocalDate = day, status: TransactionStatus = CLEARED): Long = runBlocking {
        db.ledgerDao().insert(TxnEntity(date = date, accountId = account, amountMinor = amount, status = status))
    }

    @Test
    fun `every table is STRICT and every index survives`() = runBlocking {
        account("force the database open")
        val tables = mutableListOf<Pair<String, Boolean>>()
        db.useReaderConnection { connection ->
            connection.usePrepared(
                "SELECT name, strict FROM pragma_table_list WHERE schema = 'main' AND type = 'table' " +
                    "AND name NOT LIKE 'sqlite_%' AND name <> 'room_master_table'",
            ) { statement ->
                while (statement.step()) tables += statement.getText(0) to (statement.getInt(1) == 1)
            }
        }
        assertThat(tables.map { it.first }).containsAtLeast("currency", "account", "txn", "split", "transfer", "schedule")
        assertThat(tables.filterNot { it.second }).isEmpty()
        assertThat(pragma("index_list('txn')")).isNotEmpty()
    }

    @Test
    fun `a money column refuses anything but an integer`() {
        val account = account("Checking")
        listOf("1.5", "'abc'", "NULL").forEach { value ->
            assertThrows(SQLiteException::class.java) {
                write("INSERT INTO txn (date, account_id, amount_minor, status) VALUES ('2026-03-15', $account, $value, 'C')")
            }
        }
    }

    @Test
    fun `foreign keys are enforced`() {
        assertThrows(SQLiteException::class.java) {
            write("INSERT INTO txn (date, account_id, amount_minor, status) VALUES ('2026-03-15', 999, 1, 'C')")
        }
        val account = account("Checking")
        txn(account, 100)
        assertThrows(SQLiteException::class.java) { runBlocking { db.ledgerDao().deleteAccount(account) } }
    }

    @Test
    fun `deleting a transaction removes its splits and transfers`() = runBlocking {
        val from = account("Checking")
        val to = account("Savings")
        val id = txn(from, -300)
        db.ledgerDao().insert(SplitEntity(txnId = id, amountMinor = -300))
        db.ledgerDao().insert(TransferEntity(txnId = id, targetAccountId = to, targetAmountMinor = 300, status = CLEARED))
        db.ledgerDao().deleteTxn(id)
        assertThat(pragma("foreign_key_check")).isEmpty()
        assertThat(db.balanceDao().balance(to, day)).isEqualTo(0)
    }

    @Test
    fun `connections use WAL, full sync and foreign keys`() {
        account("force the database open")
        assertThat(pragma("journal_mode")).isEqualTo("wal")
        assertThat(pragma("synchronous")).isEqualTo(FULL)
        val onWriter = runBlocking {
            db.useWriterConnection { connection ->
                connection.usePrepared("PRAGMA synchronous") { statement ->
                    statement.step()
                    statement.getText(0)
                }
            }
        }
        assertThat(onWriter).isEqualTo(FULL)
        assertThat(pragma("foreign_keys")).isEqualTo("1")
    }

    @Test
    fun `the database reopens and keeps its data`() = runBlocking {
        val id = account("Checking")
        txn(id, 1234)
        db.close()
        db = open()
        assertThat(db.balanceDao().balance(id, day)).isEqualTo(1234)
    }

    @Test
    fun `a template never counts in a balance`() = runBlocking {
        val id = account("Checking")
        txn(id, 100)
        db.ledgerDao().insert(
            ScheduleEntity(date = day.minusDays(1), accountId = id, amountMinor = 5000, status = CLEARED, pattern = "M1"),
        )
        assertThat(db.balanceDao().balance(id, day)).isEqualTo(100)
    }

    @Test
    fun `an exchange rate keeps its exact digits`() = runBlocking {
        val rate = BigDecimal("4.2500")
        assertThat(Converters.textToDecimal(Converters.decimalToText(rate))).isEqualTo(rate)
    }

    @Test
    fun `SQL balances match the domain definition`() = runBlocking {
        val a = account("A")
        val b = account("B")
        val c = account("C", "EUR")
        val model = mutableListOf<Transaction>()
        fun record(account: Long, amount: Long, date: LocalDate, status: TransactionStatus, target: Long?, targetAmount: Long, targetStatus: TransactionStatus) {
            val id = txn(account, amount, date, status)
            val leg = target?.let {
                runBlocking {
                    db.ledgerDao().insert(TransferEntity(txnId = id, targetAccountId = it, targetAmountMinor = targetAmount, status = targetStatus))
                }
                TransferLeg(AccountId(it), targetAmount, targetStatus)
            }
            model += Transaction(TransactionId(id), date, AccountId(account), null, null, null, amount, null, status, transfer = leg)
        }
        record(a, 10_000, day.minusDays(9), CLEARED, null, 0, CLEARED)
        record(a, -2_500, day.minusDays(5), CLEARED, b, 2_500, CLEARED)
        record(a, -4_000, day.minusDays(4), CLEARED, c, 900, CLEARED)
        record(a, -111, day.minusDays(3), VOID, null, 0, CLEARED)
        record(a, -222, day.minusDays(2), VOID, b, 222, CLEARED)
        record(a, -333, day.minusDays(2), CLEARED, b, 333, VOID)
        record(b, 777, day, CLEARED, null, 0, CLEARED)
        record(a, -999, day.plusDays(1), CLEARED, b, 999, CLEARED)

        for (account in listOf(a, b, c)) {
            for (asOf in listOf(day.minusDays(6), day.minusDays(3), day, day.plusDays(1))) {
                assertThat(db.balanceDao().balance(account, asOf))
                    .isEqualTo(accountBalance(AccountId(account), asOf, model))
            }
            val running = db.balanceDao().runningBalance(account)
            assertThat(running.last().balanceMinor)
                .isEqualTo(accountBalance(AccountId(account), day.plusDays(1), model))
        }
    }

    @Test
    fun `the running balance follows date order`() = runBlocking {
        val id = account("Checking")
        txn(id, 300, day.plusDays(2))
        txn(id, 100, day)
        txn(id, 50, day.plusDays(1), VOID)
        txn(id, 200, day.plusDays(1))
        assertThat(db.balanceDao().runningBalance(id).map { it.balanceMinor }).containsExactly(100L, 300L, 600L).inOrder()
    }
}
