package app.helsing85.finance

import androidx.room3.Room
import androidx.room3.useReaderConnection
import androidx.room3.withWriteTransaction
import androidx.sqlite.SQLiteException
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.helsing85.finance.core.database.AccountEntity
import app.helsing85.finance.core.database.CurrencyEntity
import app.helsing85.finance.core.database.TalarekDatabase
import app.helsing85.finance.core.database.TxnEntity
import app.helsing85.finance.core.database.talarekDefaults
import app.helsing85.finance.core.model.TransactionStatus
import com.google.common.truth.Truth.assertThat
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** core:database is a JVM module with fast tests of its own. This proves it also works inside the Android app. */
@RunWith(AndroidJUnit4::class)
class DatabaseOnDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val name = "on-device-test.db"
    private lateinit var db: TalarekDatabase

    private fun query(sql: String): String = runBlocking {
        db.useReaderConnection { connection ->
            connection.usePrepared(sql) { statement ->
                statement.step()
                statement.getText(0)
            }
        }
    }

    @Before
    fun setUp() {
        context.deleteDatabase(name)
        db = Room.databaseBuilder<TalarekDatabase>(context, name).talarekDefaults().build()
    }

    @After
    fun tearDown() {
        db.close()
        context.deleteDatabase(name)
    }

    @Test
    fun storesAndAddsUpMoney() = runBlocking {
        val day = LocalDate.of(2026, 3, 15)
        db.ledgerDao().upsert(CurrencyEntity("PLN", 2))
        val account = db.ledgerDao().insert(AccountEntity(name = "Checking", type = "Bank", currencyCode = "PLN"))
        db.ledgerDao().insert(TxnEntity(date = day, accountId = account, amountMinor = 1234, status = TransactionStatus.CLEARED))
        db.ledgerDao().insert(TxnEntity(date = day, accountId = account, amountMinor = -234, status = TransactionStatus.CLEARED))
        assertThat(db.balanceDao().balance(account, day)).isEqualTo(1000)
        assertThat(db.balanceDao().runningBalance(account).map { it.balanceMinor }).containsExactly(1234L, 1000L).inOrder()
    }

    @Test
    fun usesTheBundledSqliteWithStrictAndSafeSettings() {
        runBlocking { db.ledgerDao().upsert(CurrencyEntity("PLN", 2)) }
        val version = query("SELECT sqlite_version()").split('.').map { it.toInt() }
        assertThat(version[0] * 1000 + version[1]).isAtLeast(3037)
        assertThat(query("PRAGMA journal_mode")).isEqualTo("wal")
        assertThat(query("PRAGMA synchronous")).isEqualTo("2")
        assertThat(query("PRAGMA foreign_keys")).isEqualTo("1")
        assertThat(query("SELECT strict FROM pragma_table_list WHERE name = 'txn'")).isEqualTo("1")
        assertThrows(SQLiteException::class.java) {
            runBlocking {
                db.withWriteTransaction {
                    usePrepared("INSERT INTO currency (code, exponent) VALUES ('EUR', 1.5)") { it.step() }
                }
            }
        }
    }
}
