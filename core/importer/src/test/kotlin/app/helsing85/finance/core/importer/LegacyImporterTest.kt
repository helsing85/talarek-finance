package app.helsing85.finance.core.importer

import app.helsing85.finance.core.database.sql.*
import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import app.helsing85.finance.core.backup.extractBackupDatabase
import app.helsing85.finance.core.database.TalarekDatabase
import app.helsing85.finance.core.database.createFileAndClose
import app.helsing85.finance.core.database.talarekDefaults
import com.google.common.truth.Truth.assertThat
import java.io.File
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LegacyImporterTest {
    @get:Rule val folder = TemporaryFolder()

    private val now: Instant = Instant.parse("2026-06-30T12:00:00Z")
    private val live get() = File(folder.root, "app/talarek.db")
    private val snapshots get() = File(folder.root, "snapshots")
    private val work get() = File(folder.root, "work")
    private val source get() = File(folder.root, "CashDroidKaC.db")

    private fun createEmpty(file: File) = runBlocking {
        file.absoluteFile.parentFile?.mkdirs()
        Room.databaseBuilder<TalarekDatabase>(file.path).talarekDefaults().build().createFileAndClose()
    }

    private fun request(file: File = source, unfinished: Boolean = false) = LegacyImportRequest(
        source = file.inputStream(),
        sourceName = file.name,
        hasUnfinishedWrite = unfinished,
        workDir = work,
        liveDatabase = live,
        snapshotDir = snapshots,
        createEmptyDatabase = { createEmpty(it) },
        now = now,
    )

    private fun import(file: File = source, afterCopy: (File) -> Unit = {}): ImportResult = runBlocking {
        runImport(request(file), afterCopy)
    }

    private fun imported(result: ImportResult): ImportResult.Imported {
        if (result !is ImportResult.Imported) {
            fail("Expected an import, got $result")
        }
        return result as ImportResult.Imported
    }

    private fun assertRefused(extraSql: List<String>, reason: RefusalReason) {
        writeMadeUpLegacyDatabase(source, extraSql = extraSql)
        val result = import()
        assertThat(result).isInstanceOf(ImportResult.Refused::class.java)
        assertThat((result as ImportResult.Refused).reason).isEqualTo(reason)
        assertNothingChanged()
    }

    private fun assertNothingChanged() {
        assertThat(live.exists()).isFalse()
        assertThat(snapshots.exists()).isFalse()
        assertThat(work.listFiles().orEmpty().toList()).isEmpty()
    }

    private fun <T> onLive(block: (androidx.sqlite.SQLiteConnection) -> T): T = live.withConnection(::openReadOnly, block)

    private fun long(sql: String): Long = onLive { it.queryLong(sql) }

    private fun text(sql: String): String? = onLive { it.queryText(sql) }

    private fun sha256(file: File) = MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it) }

    private fun balance(account: Long, date: String) = onLive {
        it.queryLong(
            """
            SELECT IFNULL((SELECT SUM(amount_minor) FROM txn WHERE account_id = ?1 AND date <= ?2 AND status <> 'V'), 0)
              + IFNULL((SELECT SUM(x.target_amount_minor) FROM transfer x JOIN txn t ON t.id = x.txn_id
                WHERE x.target_account_id = ?1 AND t.date <= ?2 AND x.status <> 'V'), 0)
            """,
            listOf(account, date),
        )
    }

    @Test
    fun `imports and matches every balance`() {
        writeMadeUpLegacyDatabase(source)
        val result = imported(import())
        assertThat(result.report.matches).isTrue()
        assertThat(result.report.accountsChecked).isEqualTo(5)
        assertThat(result.snapshot).isNull()
        assertThat(balance(1, "2026-06-30")).isEqualTo(989300)
        assertThat(balance(1, "2026-12-31")).isEqualTo(989300 - 999900)
        // 25.00 + 10.00 from Checking; the transfer from the void sender still arrives, and templates do not.
        assertThat(balance(2, "2026-06-30")).isEqualTo(2500 + 1000 + 600)
        assertThat(balance(3, "2026-06-30")).isEqualTo(900)
    }

    @Test
    fun `the source file is not changed`() {
        writeMadeUpLegacyDatabase(source)
        val before = sha256(source)
        imported(import())
        assertThat(sha256(source)).isEqualTo(before)
        assertThat(File(source.path + "-wal").exists()).isFalse()
        assertThat(File(source.path + "-journal").exists()).isFalse()
    }

    @Test
    fun `rescales to each currency's minor units`() {
        writeMadeUpLegacyDatabase(source)
        imported(import())
        assertThat(balance(4, "2026-06-30")).isEqualTo(-123)
        assertThat(balance(5, "2026-06-30")).isEqualTo(-12340)
        assertThat(long("SELECT amount_minor FROM budget WHERE id = 2")).isEqualTo(1000)
        assertThat(long("SELECT exponent FROM currency WHERE code = 'JPY'")).isEqualTo(0)
        assertThat(long("SELECT exponent FROM currency WHERE code = 'KWD'")).isEqualTo(3)
    }

    @Test
    fun `schedule templates and their children leave the real tables`() {
        writeMadeUpLegacyDatabase(source)
        imported(import())
        assertThat(long("SELECT COUNT(*) FROM txn WHERE id IN (30, 31, 32)")).isEqualTo(0)
        assertThat(long("SELECT COUNT(*) FROM split WHERE id IN (102, 103)")).isEqualTo(0)
        assertThat(long("SELECT COUNT(*) FROM transfer WHERE id IN (204, 205)")).isEqualTo(0)
        assertThat(long("SELECT COUNT(*) FROM schedule")).isEqualTo(3)
        assertThat(long("SELECT target_amount_minor FROM schedule WHERE id = 42")).isEqualTo(8000)
        assertThat(long("SELECT target_amount_minor FROM schedule_split WHERE id = 103")).isEqualTo(3000)
        assertThat(text("SELECT pattern FROM schedule WHERE id = 41")).isEqualTo("W2:Mo,Fr")
        assertThat(text("SELECT skipped FROM schedule WHERE id = 41")).isEqualTo("2,3")
        assertThat(text("SELECT ends FROM schedule WHERE id = 42")).isEqualTo("D2030-01-31")
    }

    @Test
    fun `reads every old status the way the old app does`() {
        writeMadeUpLegacyDatabase(source)
        imported(import())
        val expected = mapOf(10 to "R", 11 to "C", 14 to "V", 16 to "R", 17 to "C", 18 to "U", 19 to "U")
        expected.forEach { (id, status) ->
            assertThat(text("SELECT status FROM txn WHERE id = $id")).isEqualTo(status)
        }
    }

    @Test
    fun `keeps ids, empty strings and NULLs apart`() {
        writeMadeUpLegacyDatabase(source)
        imported(import())
        assertThat(onLive { it.queryText("SELECT quote(payee) FROM txn WHERE id = 11") }).isEqualTo("''")
        assertThat(onLive { it.queryText("SELECT quote(payee) FROM txn WHERE id = 12") }).isEqualTo("NULL")
        assertThat(text("SELECT payee FROM txn WHERE id = 10")).isEqualTo("Employer")
        assertThat(long("SELECT color FROM category WHERE id = 1")).isEqualTo(-65536)
        assertThat(long("SELECT closed FROM account WHERE id = 5")).isEqualTo(1)
        assertThat(onLive { it.queryText("SELECT quote(currency_code) FROM report WHERE id = 2") }).isEqualTo("NULL")
        assertThat(long("SELECT element_id FROM report_id_element WHERE id = 1")).isEqualTo(-1)
    }

    @Test
    fun `keeps the exact digits of an exchange rate`() {
        writeMadeUpLegacyDatabase(source)
        imported(import())
        assertThat(text("SELECT rate FROM exchange_rate WHERE id = 2")).isEqualTo("4.2789")
        assertThat(text("SELECT rate FROM exchange_rate WHERE id = 3")).isEqualTo("0.0269")
    }

    @Test
    fun `treats a zero reference as none`() {
        writeMadeUpLegacyDatabase(source, extraSql = listOf("UPDATE Transactions SET IDCategory = 0, IDProject = 0 WHERE ID = 10"))
        imported(import())
        assertThat(onLive { it.queryText("SELECT quote(category_id) || quote(project_id) FROM txn WHERE id = 10") }).isEqualTo("NULLNULL")
    }

    @Test
    fun `records the import`() {
        writeMadeUpLegacyDatabase(source)
        val result = imported(import())
        assertThat(result.sourceSha256).isEqualTo(sha256(source))
        assertThat(result.sourceSize).isEqualTo(source.length())
        assertThat(text("SELECT source_sha256 FROM import_log")).isEqualTo(sha256(source))
        assertThat(text("SELECT source_name FROM import_log")).isEqualTo("CashDroidKaC.db")
    }

    @Test
    fun `leaves no temporary files`() {
        writeMadeUpLegacyDatabase(source)
        imported(import())
        assertThat(work.listFiles().orEmpty().toList()).isEmpty()
    }

    @Test
    fun `the imported database opens in the app, keeps its data and stays STRICT`() = runBlocking {
        writeMadeUpLegacyDatabase(source)
        imported(import())
        val db = Room.databaseBuilder<TalarekDatabase>(live.path).talarekDefaults().build()
        try {
            assertThat(db.balanceDao().balance(1, LocalDate.parse("2026-06-30"))).isEqualTo(989300)
            assertThat(db.balanceDao().runningBalance(1).last().balanceMinor).isEqualTo(989300 - 999900)
        } finally {
            db.close()
        }
        assertThat(long("SELECT strict FROM pragma_table_list WHERE name = 'txn'")).isEqualTo(1)
    }

    @Test
    fun `flags rows that break the new rules without refusing them`() {
        writeMadeUpLegacyDatabase(source, extraSql = listOf("UPDATE Transactions SET Amount = -3100 WHERE ID = 13"))
        val result = imported(import())
        assertThat(result.report.ruleWarnings.values.sum()).isEqualTo(1)
    }

    @Test
    fun `replacing a database snapshots the old one first`() {
        writeMadeUpLegacyDatabase(source)
        imported(import())
        val firstLive = sha256(live)
        val balanceBefore = balance(1, "2026-06-30")

        val second = File(folder.root, "second.db")
        writeMadeUpLegacyDatabase(second, extraSql = listOf("UPDATE Transactions SET Amount = 1000100 WHERE ID = 10"))
        val result = imported(import(second))

        assertThat(balance(1, "2026-06-30")).isEqualTo(balanceBefore + 100)
        val snapshot = result.snapshot!!
        assertThat(snapshot.parentFile).isEqualTo(snapshots)
        assertThat(snapshot.name).endsWith(" before import.talarek")
        val extracted = File(folder.root, "extracted.db").also { extractBackupDatabase(snapshot, it) }
        val inSnapshot = extracted.withConnection(::openImmutable) { it.queryLong("SELECT amount_minor FROM txn WHERE id = 10") }
        assertThat(inSnapshot).isEqualTo(1000000)
        assertThat(sha256(live)).isNotEqualTo(firstLive)
        assertThat(snapshots.listFiles()!!.map { it.name }).containsExactly(snapshot.name)
    }

    @Test
    fun `snapshots never overwrite each other`() {
        writeMadeUpLegacyDatabase(source)
        imported(import())
        imported(import())
        imported(import())
        assertThat(snapshots.listFiles()!!.map { it.name }.toSet()).hasSize(2)
    }

    private fun damage(sql: String): (File) -> Unit = { file ->
        val connection = BundledSQLiteDriver().open(file.path)
        try {
            connection.execSQL(sql)
        } finally {
            connection.close()
        }
    }

    private fun assertVerificationStops(sql: String, expectedMismatch: String) {
        writeMadeUpLegacyDatabase(source)
        val result = import(afterCopy = damage(sql))
        assertThat(result).isInstanceOf(ImportResult.Refused::class.java)
        result as ImportResult.Refused
        assertThat(result.reason).isEqualTo(RefusalReason.VERIFICATION_FAILED)
        assertThat(result.report!!.mismatches.joinToString("\n")).contains(expectedMismatch)
        assertNothingChanged()
    }

    @Test
    fun `verification stops the swap when an amount changes`() {
        assertVerificationStops("UPDATE txn SET amount_minor = amount_minor + 1 WHERE id = 10", "Balance of account 1")
    }

    @Test
    fun `verification stops the swap when a row goes missing`() {
        assertVerificationStops("DELETE FROM txn WHERE id = 19", "Row count of txn")
    }

    @Test
    fun `verification stops the swap when a transfer changes`() {
        assertVerificationStops("UPDATE transfer SET target_amount_minor = 1 WHERE id = 200", "Balance of account 2")
    }

    @Test
    fun `verification stops the swap when only text changes`() {
        assertVerificationStops("UPDATE txn SET memo = 'changed' WHERE id = 10", "Row contents of txn")
    }

    @Test
    fun `verification stops the swap when a status changes`() {
        assertVerificationStops("UPDATE txn SET status = 'C' WHERE id = 14", "Balance of account 1")
    }

    @Test
    fun `a failed verification leaves the current database alone`() {
        writeMadeUpLegacyDatabase(source)
        imported(import())
        val before = sha256(live)
        val result = import(afterCopy = damage("DELETE FROM txn WHERE id = 19"))
        assertThat((result as ImportResult.Refused).reason).isEqualTo(RefusalReason.VERIFICATION_FAILED)
        assertThat(sha256(live)).isEqualTo(before)
        assertThat(snapshots.exists()).isFalse()
    }

    @Test
    fun `mismatch messages reveal no personal data`() {
        writeMadeUpLegacyDatabase(source, extraSql = listOf("UPDATE Accounts SET Name = 'SECRET-NAME' WHERE ID = 1", "UPDATE Transactions SET Payee = 'SECRET-PAYEE' WHERE ID = 10"))
        val result = import(afterCopy = damage("UPDATE txn SET payee = 'x', amount_minor = 1 WHERE id = 10")) as ImportResult.Refused
        assertThat(result.toString()).doesNotContain("SECRET")
    }

    @Test
    fun `refuses a file that is not a database`() {
        source.writeText("this is not a database, it just has a long enough text to be read as a header of a file")
        assertThat((import() as ImportResult.Refused).reason).isEqualTo(RefusalReason.NOT_A_DATABASE)
        assertNothingChanged()
    }

    @Test
    fun `refuses a damaged database`() {
        writeMadeUpLegacyDatabase(source)
        val bytes = source.readBytes()
        bytes.fill(0x55, bytes.size / 2, bytes.size)
        source.writeBytes(bytes)
        val reason = (import() as ImportResult.Refused).reason
        assertThat(reason).isAnyOf(RefusalReason.DATABASE_DAMAGED, RefusalReason.NOT_A_DATABASE, RefusalReason.INVALID_DATA)
        assertNothingChanged()
    }

    @Test
    fun `refuses an unfinished write`() {
        writeMadeUpLegacyDatabase(source)
        val result = runBlocking { runImport(request(unfinished = true)) {} }
        assertThat((result as ImportResult.Refused).reason).isEqualTo(RefusalReason.UNFINISHED_WRITE)
        assertNothingChanged()
    }

    @Test
    fun `refuses another schema version`() {
        writeMadeUpLegacyDatabase(source, version = 42)
        assertThat((import() as ImportResult.Refused).reason).isEqualTo(RefusalReason.UNSUPPORTED_VERSION)
        assertNothingChanged()
    }

    @Test
    fun `refuses an unexpected structure`() = assertRefused(listOf("DROP TABLE Splits"), RefusalReason.UNEXPECTED_STRUCTURE)

    @Test
    fun `refuses a fractional amount`() =
        assertRefused(listOf("UPDATE Transactions SET Amount = 1.5 WHERE ID = 10"), RefusalReason.INVALID_DATA)

    @Test
    fun `refuses an amount a currency cannot hold`() =
        assertRefused(listOf("UPDATE Transactions SET Amount = 10050 WHERE ID = 22"), RefusalReason.AMOUNT_NOT_REPRESENTABLE)

    @Test
    fun `refuses a transaction without an account`() =
        assertRefused(listOf("UPDATE Transactions SET IDAccount = 999 WHERE ID = 10"), RefusalReason.INVALID_DATA)

    @Test
    fun `refuses a broken category reference`() =
        assertRefused(listOf("UPDATE Transactions SET IDCategory = 999 WHERE ID = 10"), RefusalReason.BROKEN_REFERENCES)

    @Test
    fun `refuses an unknown currency`() =
        assertRefused(listOf("UPDATE Accounts SET Currency = 'QQQ' WHERE ID = 5"), RefusalReason.UNKNOWN_CURRENCY)

    @Test
    fun `refuses a bad date`() =
        assertRefused(listOf("UPDATE Transactions SET Date = '2026-13-45' WHERE ID = 10"), RefusalReason.BAD_DATE)

    @Test
    fun `refuses a duplicate transfer`() = assertRefused(
        listOf("INSERT INTO Transfers (IDTransaction, IDSplit, IDAccount, Amount, Status) VALUES (11, NULL, 3, 1, 'C')"),
        RefusalReason.INVALID_DATA,
    )

    @Test
    fun `refuses a non-positive exchange rate`() =
        assertRefused(listOf("UPDATE Exchanges SET Exchange = 0 WHERE ID = 1"), RefusalReason.INVALID_DATA)

    @Test
    fun `refuses an infinite exchange rate instead of crashing`() =
        assertRefused(listOf("UPDATE Exchanges SET Exchange = 9e999 WHERE ID = 1"), RefusalReason.INVALID_DATA)

    /** The user's real data, kept out of git. It runs only where the copy exists, and prints only counts. */
    @Test
    fun `imports the real database with every check passing`() {
        val real = File("../../fixtures/private/emulator-CashDroidKaC.db")
        assumeTrue("No private fixture here", real.isFile)
        val before = sha256(real)
        val result = imported(import(real))
        println("Real import: ${result.report.rowCounts}, accounts checked: ${result.report.accountsChecked}")
        assertThat(result.report.mismatches).isEmpty()
        assertThat(result.report.ruleWarnings).isEmpty()
        assertThat(result.report.accountsChecked).isGreaterThan(0)
        assertThat(sha256(real)).isEqualTo(before)
        writeBalancesForTheUser()
    }

    /** A second real database, from an earlier time. It runs only where the copy exists, and prints only counts. */
    @Test
    fun `imports the older real database with every check passing`() {
        val real = File("../../fixtures/private/CashDroid - K53.db")
        assumeTrue("No private fixture here", real.isFile)
        val result = imported(import(real))
        println("Older real import: ${result.report.rowCounts}, warnings: ${result.report.ruleWarnings}")
        assertThat(result.report.mismatches).isEmpty()
    }

    /** For comparing by eye with the old app's accounts list. It holds real names, so it stays in the gitignored build/. */
    private fun writeBalancesForTheUser() {
        val today = LocalDate.now().toString()
        val lines = mutableListOf("Balances on $today, from the imported database")
        onLive { connection ->
            val accounts = mutableListOf<Triple<Long, String, String>>()
            connection.forEachRow("SELECT id, name, currency_code FROM account WHERE closed = 0 ORDER BY position, id") {
                accounts += Triple(it.getLong(0), it.getText(1), it.getText(2))
            }
            accounts.forEach { (id, name, currency) ->
                val minor = balance(id, today)
                lines += "$name\t${java.math.BigDecimal.valueOf(minor, 2).toPlainString()} $currency"
            }
        }
        val report = File("../../build/work/real-import-balances.txt")
        report.parentFile.mkdirs()
        report.writeText(lines.joinToString("\n", postfix = "\n"))
    }
}
