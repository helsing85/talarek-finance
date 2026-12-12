package app.helsing85.finance.core.importer

import app.helsing85.finance.core.database.sql.*
import androidx.room3.Room
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import app.helsing85.finance.core.backup.extractBackupDatabase
import app.helsing85.finance.core.database.TalarekDatabase
import app.helsing85.finance.core.database.createFileAndClose
import app.helsing85.finance.core.database.talarekDefaults
import com.google.common.truth.Truth.assertThat
import java.io.File
import java.time.Instant
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import kotlinx.coroutines.runBlocking
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BackupImporterTest {
    @get:Rule val folder = TemporaryFolder()

    private val now: Instant = Instant.parse("2026-06-30T12:00:00Z")
    private val live get() = File(folder.root, "app/talarek.db")
    private val snapshots get() = File(folder.root, "snapshots")
    private val work get() = File(folder.root, "work")
    private val backupFile get() = File(folder.root, "Backup.cdb")

    private fun createEmpty(file: File) = runBlocking {
        file.absoluteFile.parentFile?.mkdirs()
        Room.databaseBuilder<TalarekDatabase>(file.path).talarekDefaults().build().createFileAndClose()
    }

    private fun import(file: File = backupFile, password: String? = null, target: File = live, afterCopy: (File) -> Unit = {}): ImportResult = runBlocking {
        runBackupImport(
            BackupImportRequest(
                source = file.inputStream(),
                sourceName = file.name,
                password = password?.toCharArray(),
                workDir = work,
                liveDatabase = target,
                snapshotDir = snapshots,
                createEmptyDatabase = { createEmpty(it) },
                now = now,
            ),
            afterCopy,
        )
    }

    private fun imported(result: ImportResult): ImportResult.Imported {
        if (result !is ImportResult.Imported) fail("Expected an import, got $result")
        return result as ImportResult.Imported
    }

    private fun refusal(result: ImportResult): RefusalReason {
        assertThat(result).isInstanceOf(ImportResult.Refused::class.java)
        assertThat(live.exists()).isFalse()
        assertThat(work.listFiles().orEmpty().toList()).isEmpty()
        return (result as ImportResult.Refused).reason
    }

    private fun assertRefused(reason: RefusalReason, replace: (String) -> String) {
        writeMadeUpBackup(backupFile, xml = madeUpBackupXml(replace = replace))
        assertThat(refusal(import())).isEqualTo(reason)
    }

    private fun <T> on(file: File, block: (SQLiteConnection) -> T): T = file.withConnection(::openReadOnly, block)

    private fun long(sql: String, file: File = live): Long = on(file) { it.queryLong(sql) }

    private fun text(sql: String, file: File = live): String? = on(file) { it.queryText(sql) }

    @Test
    fun `the key derivation matches BouncyCastle`() {
        val provider = BouncyCastleProvider()
        val salt = "Gn1MJ4'&rs6#0ons{.:q}\$(._=+G_uRv".toByteArray()
        listOf("test", "a", "correct horse battery staple", "zażółć gęślą jaźń", "x".repeat(200)).forEach { password ->
            val expected = SecretKeyFactory.getInstance("PBEWithSHA256And256BitAES-CBC-BC", provider)
                .generateSecret(PBEKeySpec(password.toCharArray(), salt, 256, 128))
                .encoded
            assertThat(BackupCipher.deriveKey(password.toCharArray()).toList()).isEqualTo(expected.toList())
        }
    }

    @Test
    fun `imports a plain backup and matches every balance`() {
        writeMadeUpBackup(backupFile)
        val result = imported(import())
        assertThat(result.report.matches).isTrue()
        assertThat(result.report.ruleWarnings).isEmpty()
        assertThat(balance("Checking", "2026-06-30")).isEqualTo(989300)
        assertThat(balance("Savings", "2026-06-30")).isEqualTo(4100)
        assertThat(balance("Euro", "2026-06-30")).isEqualTo(900)
        assertThat(balance("Yen", "2026-06-30")).isEqualTo(-123)
        assertThat(balance("Dinar", "2026-06-30")).isEqualTo(-12340)
    }

    private fun balance(name: String, date: String, file: File = live) = on(file) {
        it.queryLong(
            """
            SELECT IFNULL((SELECT SUM(t.amount_minor) FROM txn t JOIN account a ON a.id = t.account_id WHERE a.name = ?1 AND t.date <= ?2 AND t.status <> 'V'), 0)
              + IFNULL((SELECT SUM(x.target_amount_minor) FROM transfer x JOIN txn t ON t.id = x.txn_id JOIN account a ON a.id = x.target_account_id
                WHERE a.name = ?1 AND t.date <= ?2 AND x.status <> 'V'), 0)
            """,
            listOf(name, date),
        )
    }

    @Test
    fun `decrypts with the right password`() {
        writeMadeUpBackup(backupFile, "secret".toCharArray())
        assertThat(imported(import(password = "secret")).report.matches).isTrue()
    }

    @Test
    fun `a plain backup ignores any password given`() {
        writeMadeUpBackup(backupFile)
        assertThat(imported(import(password = "unused")).report.matches).isTrue()
    }

    @Test
    fun `an encrypted backup needs a password`() {
        writeMadeUpBackup(backupFile, "secret".toCharArray())
        assertThat(refusal(import())).isEqualTo(RefusalReason.NEEDS_PASSWORD)
    }

    @Test
    fun `refuses a wrong password`() {
        writeMadeUpBackup(backupFile, "secret".toCharArray())
        assertThat(refusal(import(password = "wrong"))).isEqualTo(RefusalReason.WRONG_PASSWORD_OR_DAMAGED)
    }

    @Test
    fun `refuses a truncated backup`() {
        writeMadeUpBackup(backupFile)
        val bytes = backupFile.readBytes()
        backupFile.writeBytes(bytes.copyOf(bytes.size - 20))
        assertThat(refusal(import())).isEqualTo(RefusalReason.NOT_A_BACKUP)
    }

    @Test
    fun `refuses a flipped byte through the checksum`() {
        writeMadeUpBackup(backupFile)
        val bytes = backupFile.readBytes()
        bytes[bytes.size / 2] = (bytes[bytes.size / 2].toInt() xor 0x55).toByte()
        backupFile.writeBytes(bytes)
        assertThat(refusal(import())).isEqualTo(RefusalReason.NOT_A_BACKUP)
    }

    @Test
    fun `refuses a truncated encrypted backup`() {
        writeMadeUpBackup(backupFile, "secret".toCharArray())
        val bytes = backupFile.readBytes()
        backupFile.writeBytes(bytes.copyOf(bytes.size - 16))
        assertThat(refusal(import(password = "secret"))).isEqualTo(RefusalReason.WRONG_PASSWORD_OR_DAMAGED)
    }

    @Test
    fun `refuses a file that is not a backup`() {
        backupFile.writeText("no")
        assertThat(refusal(import(password = "x"))).isEqualTo(RefusalReason.NOT_A_BACKUP)
    }

    @Test
    fun `refuses compressed text that is not a backup`() {
        writeMadeUpBackup(backupFile, xml = "not xml at all")
        assertThat(refusal(import())).isEqualTo(RefusalReason.NOT_A_BACKUP)
        writeMadeUpBackup(backupFile, xml = "<Other database=\"43\" />")
        assertThat(refusal(import())).isEqualTo(RefusalReason.NOT_A_BACKUP)
    }

    @Test
    fun `does not load anything outside the document`() {
        val secret = File(folder.root, "outside.txt").also { it.writeText("OUTSIDE") }
        writeMadeUpBackup(
            backupFile,
            xml = madeUpBackupXml { it.replace("<CashDroid ", "<!DOCTYPE CashDroid [<!ENTITY x SYSTEM \"${secret.toURI()}\">]><CashDroid ").replace("<Memo>salary</Memo>", "<Memo>&x;</Memo>") },
        )
        assertThat(refusal(import())).isEqualTo(RefusalReason.NOT_A_BACKUP)
    }

    @Test
    fun `refuses a newer version and accepts an old one`() {
        writeMadeUpBackup(backupFile, xml = madeUpBackupXml(database = 44))
        assertThat(refusal(import())).isEqualTo(RefusalReason.UNSUPPORTED_VERSION)
        writeMadeUpBackup(backupFile, xml = madeUpBackupXml(database = 33))
        assertThat(imported(import()).report.matches).isTrue()
    }

    @Test
    fun `a bad amount refuses instead of counting as zero`() =
        assertRefused(RefusalReason.INVALID_DATA) { it.replace("Amount=\"10000.00\"", "Amount=\"lots\"") }

    @Test
    fun `refuses an amount a currency cannot hold`() =
        assertRefused(RefusalReason.AMOUNT_NOT_REPRESENTABLE) { it.replace("Amount=\"-123\"", "Amount=\"-123.50\"") }

    @Test
    fun `refuses a row on an account that is not listed`() =
        assertRefused(RefusalReason.BROKEN_REFERENCES) { it.replace("Transaction Account=\"Savings\"", "Transaction Account=\"Nowhere\"") }

    @Test
    fun `refuses a bad date`() =
        assertRefused(RefusalReason.BAD_DATE) { it.replace("Date=\"2026-01-05\"", "Date=\"2026-13-45\"") }

    @Test
    fun `refuses an unknown currency`() =
        assertRefused(RefusalReason.UNKNOWN_CURRENCY) { it.replace("Currency=\"KWD\"", "Currency=\"QQQ\"") }

    @Test
    fun `an equal transfer has its amount worked out, in either form`() {
        writeMadeUpBackup(backupFile)
        imported(import())
        assertThat(long("SELECT COUNT(*) FROM transfer")).isEqualTo(4)
        assertThat(long("SELECT target_amount_minor FROM transfer WHERE id = 1")).isEqualTo(2500)
        assertThat(long("SELECT target_amount_minor FROM transfer WHERE id = 2")).isEqualTo(900)
        assertThat(long("SELECT target_amount_minor FROM transfer WHERE split_id IS NOT NULL")).isEqualTo(1000)
        assertThat(text("SELECT status FROM transfer WHERE split_id IS NOT NULL")).isEqualTo("U")
    }

    @Test
    fun `old patterns get their step`() {
        writeMadeUpBackup(backupFile, xml = madeUpBackupXml { it.replace("Pattern=\"M1\" Notification", "Pattern=\"M\" Step=\"3\" Notification").replace("Pattern=\"D90\"", "Pattern=\"D\"") })
        imported(import())
        assertThat(text("SELECT pattern FROM schedule WHERE id = 1")).isEqualTo("M3")
        assertThat(text("SELECT pattern FROM schedule WHERE id = 3")).isEqualTo("D1")
    }

    @Test
    fun `zero and duplicate rates are skipped, as the old app does`() {
        writeMadeUpBackup(
            backupFile,
            xml = madeUpBackupXml {
                it.replace(
                    "</Exchanges>",
                    "<Exchange Date=\"2026-01-04\" From=\"EUR\" To=\"PLN\" Exchange=\"0.00\" /><Exchange Date=\"2026-01-02\" From=\"EUR\" To=\"PLN\" Exchange=\"9.99\" /></Exchanges>",
                )
            },
        )
        imported(import())
        assertThat(long("SELECT COUNT(*) FROM exchange_rate")).isEqualTo(3)
        assertThat(text("SELECT rate FROM exchange_rate WHERE id = 1")).isEqualTo("4.2500")
    }

    @Test
    fun `a name no list holds is created, parents included`() {
        writeMadeUpBackup(backupFile, xml = madeUpBackupXml { it.replace("<Category>Pay</Category>", "<Category>New:Thing:Extra</Category>") })
        assertThat(imported(import()).report.matches).isTrue()
        assertThat(text("SELECT c.name FROM txn t JOIN category c ON c.id = t.category_id WHERE t.id = 1")).isEqualTo("Thing, Extra")
        assertThat(text("SELECT p.name FROM txn t JOIN category c ON c.id = t.category_id JOIN category p ON p.id = c.parent_id WHERE t.id = 1")).isEqualTo("New")
    }

    @Test
    fun `report and budget elements keep the codes the database uses`() {
        writeMadeUpBackup(backupFile)
        imported(import())
        assertThat(long("SELECT element_id FROM report_id_element WHERE element = 'C'")).isEqualTo(-1)
        assertThat(long("SELECT COUNT(*) FROM report_id_element WHERE element = 'T'")).isEqualTo(1)
        assertThat(text("SELECT text FROM report_text_element WHERE element = 'E'")).isEqualTo("Shop")
        assertThat(text("SELECT text FROM report_text_element WHERE element = 'R'")).isEqualTo("PLN")
        assertThat(long("SELECT include_sub_elements FROM budget_element WHERE element = 'C'")).isEqualTo(1)
        assertThat(on(live) { it.queryText("SELECT quote(currency_code) FROM report WHERE id = 2") }).isEqualTo("NULL")
    }

    private fun damage(sql: String): (File) -> Unit = { file ->
        val connection = BundledSQLiteDriver().open(file.path)
        try {
            connection.execSQL(sql)
        } finally {
            connection.close()
        }
    }

    private fun assertVerificationStops(sql: String, expected: String) {
        writeMadeUpBackup(backupFile)
        val result = import(afterCopy = damage(sql))
        assertThat(refusal(result)).isEqualTo(RefusalReason.VERIFICATION_FAILED)
        assertThat((result as ImportResult.Refused).report!!.mismatches.joinToString("\n")).contains(expected)
    }

    @Test
    fun `verification stops the swap when an amount changes`() =
        assertVerificationStops("UPDATE txn SET amount_minor = amount_minor + 1 WHERE id = 1", "Balance of account 1")

    @Test
    fun `verification stops the swap when a row goes missing`() =
        assertVerificationStops("DELETE FROM txn WHERE id = 14", "Row count of txn")

    @Test
    fun `verification stops the swap when a worked-out transfer changes`() =
        assertVerificationStops("UPDATE transfer SET target_amount_minor = 1 WHERE id = 1", "Balance of account 2")

    @Test
    fun `verification stops the swap when only text changes`() =
        assertVerificationStops("UPDATE txn SET memo = 'changed' WHERE id = 1", "Row contents of txn")

    @Test
    fun `verification is independent of the row planning`() {
        writeMadeUpBackup(backupFile)
        val xml = openBackup(backupFile.readBytes(), null)
        val backup = BackupParser().also { parseBackupXml(xml, it) }.backup
        val tables = planBackupTables(backup)
        createEmpty(live)
        live.withConnection(::openReadWrite) { writePlannedTables(it, tables, listOf("now", "x", 0L, "x")) }
        // The same wrong plan wrote the file and is compared with it, so row digests alone would not see this.
        val wrong = tables.map { table ->
            if (table.table != "txn") table else PlannedTable(table.table, table.columns, table.rows.map { row -> row.toMutableList().also { it[6] = (it[6] as Long) + 1 } })
        }
        val other = File(folder.root, "wrong.db").also(::createEmpty)
        other.withConnection(::openReadWrite) { writePlannedTables(it, wrong, listOf("now", "x", 0L, "x")) }
        val report = on(other) { verifyBackupImport(xml, wrong, it, now.atZone(java.time.ZoneOffset.UTC).toLocalDate()) }
        assertThat(report.mismatches.joinToString("\n")).contains("Balance of account 1")
    }

    @Test
    fun `replacing a database snapshots the old one first`() {
        writeMadeUpBackup(backupFile)
        imported(import())
        writeMadeUpBackup(backupFile, xml = madeUpBackupXml { it.replace("Amount=\"10000.00\"", "Amount=\"10001.00\"") })
        val result = imported(import())
        assertThat(balance("Checking", "2026-06-30")).isEqualTo(989300 + 100)
        val extracted = File(folder.root, "extracted.db").also { extractBackupDatabase(result.snapshot!!, it) }
        assertThat(balance("Checking", "2026-06-30", extracted)).isEqualTo(989300)
    }

    /** An element's id means nothing across imports, so compare what it points at. Codes below 1 stand for themselves. */
    private fun elementName(alias: String) = """
        CASE WHEN $alias.element = 'T' THEN NULL
             WHEN $alias.element_id < 1 THEN CAST($alias.element_id AS TEXT)
             WHEN $alias.element = 'A' THEN (SELECT name FROM account WHERE id = $alias.element_id)
             WHEN $alias.element = 'C' THEN (SELECT IFNULL(p.name || ':', '') || c.name FROM category c LEFT JOIN category p ON p.id = c.parent_id WHERE c.id = $alias.element_id)
             WHEN $alias.element = 'P' THEN (SELECT IFNULL(p.name || ':', '') || c.name FROM project c LEFT JOIN project p ON p.id = c.parent_id WHERE c.id = $alias.element_id)
        END
    """

    /** Names, not ids, because a backup does not keep ids. Empty text counts as none, because a backup drops it. */
    private fun comparableContents(file: File): Map<String, List<String>> = on(file) { connection ->
        fun rows(sql: String): List<String> {
            val out = mutableListOf<String>()
            connection.forEachRow(sql) { row ->
                out += (0 until row.getColumnCount()).joinToString("|") { if (row.isNull(it)) "" else row.getText(it) }
            }
            return out.sorted()
        }
        val category = "(SELECT IFNULL(p.name || ':', '') || c.name FROM category c LEFT JOIN category p ON p.id = c.parent_id WHERE c.id = %s)"
        val project = "(SELECT IFNULL(p.name || ':', '') || c.name FROM project c LEFT JOIN project p ON p.id = c.parent_id WHERE c.id = %s)"
        val hasSplits = "EXISTS (SELECT 1 FROM split s WHERE s.txn_id = t.id)"
        mapOf(
            "accounts" to rows("SELECT name, type, currency_code, position, closed, NULLIF(description, '') FROM account"),
            "balances" to rows(
                """
                SELECT a.name,
                  IFNULL((SELECT SUM(t.amount_minor) FROM txn t WHERE t.account_id = a.id AND t.status <> 'V'), 0)
                  + IFNULL((SELECT SUM(x.target_amount_minor) FROM transfer x WHERE x.target_account_id = a.id AND x.status <> 'V'), 0)
                FROM account a
                """,
            ),
            "categories" to rows("SELECT ${category.format("x.id")}, x.color | -16777216 FROM category x"),
            "projects" to rows("SELECT ${project.format("x.id")} FROM project x"),
            // A backup leaves out a split parent's project, so it cannot be compared.
            "transactions" to rows(
                """
                SELECT t.date, a.name, t.amount_minor, t.status, NULLIF(t.payee, ''), NULLIF(t.memo, ''),
                  ${category.format("t.category_id")}, CASE WHEN $hasSplits THEN NULL ELSE ${project.format("t.project_id")} END
                FROM txn t JOIN account a ON a.id = t.account_id
                """,
            ),
            "splits" to rows(
                """
                SELECT t.date, a.name, t.amount_minor, s.amount_minor, ${category.format("s.category_id")}, ${project.format("s.project_id")}, NULLIF(s.memo, '')
                FROM split s JOIN txn t ON t.id = s.txn_id JOIN account a ON a.id = t.account_id
                """,
            ),
            "transfers" to rows(
                """
                SELECT t.date, a.name, b.name, x.target_amount_minor, x.status, s.amount_minor
                FROM transfer x JOIN txn t ON t.id = x.txn_id JOIN account a ON a.id = t.account_id
                JOIN account b ON b.id = x.target_account_id LEFT JOIN split s ON s.id = x.split_id
                """,
            ),
            "schedules" to rows(
                """
                SELECT t.date, a.name, t.amount_minor, NULLIF(t.payee, ''), NULLIF(t.memo, ''), t.status, ${category.format("t.category_id")}, ${project.format("t.project_id")},
                  t.pattern, NULLIF(t.ends, ''), NULLIF(t.skipped, ''), t.notification_days, b.name, t.target_amount_minor, t.target_status
                FROM schedule t JOIN account a ON a.id = t.account_id LEFT JOIN account b ON b.id = t.target_account_id
                """,
            ),
            "schedule splits" to rows("SELECT amount_minor, ${category.format("category_id")}, ${project.format("project_id")}, NULLIF(memo, ''), target_amount_minor, target_status FROM schedule_split"),
            "budget elements" to rows(
                """
                SELECT b.name, e.element, e.include_sub_elements, ${elementName("e")}
                FROM budget_element e JOIN budget b ON b.id = e.budget_id
                """,
            ),
            "report elements" to rows(
                """
                SELECT r.name, e.element, e.include_sub_elements, ${elementName("e")}
                FROM report_id_element e JOIN report r ON r.id = e.report_id
                """,
            ),
            "report texts" to rows("SELECT r.name, e.element, e.text FROM report_text_element e JOIN report r ON r.id = e.report_id"),
            "groups" to rows("SELECT g.name, a.name FROM account_group_member m JOIN account_group g ON g.id = m.group_id JOIN account a ON a.id = m.account_id"),
            "rates" to rows("SELECT date, from_code, to_code, CAST(rate AS REAL) FROM exchange_rate"),
            "budgets" to rows("SELECT name, currency_code, amount_minor, date, pattern, NULLIF(ends, ''), NULLIF(description, '') FROM budget"),
            "reports" to rows("SELECT name, type, period, sign, currency_code FROM report"),
        )
    }

    @Test
    fun `a backup imports to the same data as its database`() {
        val source = File(folder.root, "CashDroidKaC.db")
        writeMadeUpLegacyDatabase(source)
        val fromDatabase = File(folder.root, "from-database.db")
        val result = runBlocking {
            importLegacyDatabase(
                LegacyImportRequest(source.inputStream(), source.name, false, work, fromDatabase, snapshots, { createEmpty(it) }, now),
            )
        }
        assertThat(result).isInstanceOf(ImportResult.Imported::class.java)

        writeMadeUpBackup(backupFile, "secret".toCharArray())
        imported(import(password = "secret"))

        val expected = comparableContents(fromDatabase)
        val found = comparableContents(live)
        expected.keys.forEach { assertThat(found[it]).isEqualTo(expected[it]) }
    }

    private val privateFixtures = File("../../fixtures/private")

    /** The user's real data, kept out of git. It runs only where the copy exists, and prints only counts. */
    @Test
    fun `imports the real encrypted backup with every check passing`() {
        val real = File(privateFixtures, "Encrypted Backup - password 'test'.cdb")
        assumeTrue("No private fixture here", real.isFile)
        val result = imported(import(real, password = "test"))
        println("Real backup: ${result.report.rowCounts}, accounts checked: ${result.report.accountsChecked}")
        assertThat(result.report.mismatches).isEmpty()
        assertThat(result.report.ruleWarnings).isEmpty()
        assertThat(result.report.accountsChecked).isGreaterThan(0)
    }

    /**
     * Backups made by the original app 1.4.3.4 from Google Play on 2026-12-02, plain and encrypted, from made-up data.
     * The balances are the ones the original showed. They are not committed, because they hold its category names.
     */
    @Test
    fun `imports the original app's own backups with the balances it showed`() {
        val original = File(privateFixtures, "original-1.4.3.4")
        assumeTrue("No private fixture here", original.isDirectory)
        listOf("plain.cdb" to null, "encrypted.cdb" to "test").forEach { (name, password) ->
            val target = File(folder.root, "$name.db")
            val result = imported(import(File(original, name), password = password, target = target))
            println("Original $name: ${result.report.rowCounts}, warnings: ${result.report.ruleWarnings}")
            assertThat(result.report.mismatches).isEmpty()
            assertThat(balance("Bank", "2026-12-02", target)).isEqualTo(400250)
            assertThat(balance("Gotówka", "2026-12-02", target)).isEqualTo(15401)
            assertThat(balance("Karta kredytowa", "2026-12-02", target)).isEqualTo(0)
            assertThat(balance("Yen cash", "2026-12-02", target)).isEqualTo(11250)
            // A split line sending 100 zł, booked by the original as 23.26 € taken from the receiving account.
            assertThat(balance("Euro travel", "2026-12-02", target)).isEqualTo(32729)
        }
    }

    /** The original keeps hundredths only: 1234.567 typed there became 1234.57, and 0.125 became 0.13. */
    @Test
    fun `imports the original app's own backup with a currency of three decimals`() {
        val original = File(privateFixtures, "original-1.4.3.4/dinar-encrypted.cdb")
        assumeTrue("No private fixture here", original.isFile)
        val result = imported(import(original, password = "test"))
        assertThat(result.report.mismatches).isEmpty()
        assertThat(balance("Dinars", "2026-12-02")).isEqualTo(1234440)
        assertThat(balance("Bank", "2026-12-02")).isEqualTo(400250)
    }

    /**
     * The phase's exit test. It needs a backup and a database taken from the same data, and it prints no values.
     * Each folder named fixtures/private/pair* holds backup.cdb and CashDroidKaC.db, and password.txt if encrypted.
     */
    @Test
    fun `real backups import to the same data as their databases`() {
        val pairs = privateFixtures.listFiles { file -> file.isDirectory && file.name.startsWith("pair") }.orEmpty().sortedBy { it.name }
        assumeTrue("No matching pair here", pairs.isNotEmpty())
        pairs.forEach { pair ->
            val backup = File(pair, "backup.cdb")
            val database = File(pair, "CashDroidKaC.db")
            val fromDatabase = File(folder.root, "${pair.name}-from-database.db")
            val fromBackup = File(folder.root, "${pair.name}-from-backup.db")
            runBlocking {
                importLegacyDatabase(
                    LegacyImportRequest(database.inputStream(), database.name, false, work, fromDatabase, snapshots, { createEmpty(it) }, now),
                )
            }.let(::imported)
            val password = File(pair, "password.txt").takeIf(File::isFile)?.readText()?.trim()
            imported(import(backup, password = password, target = fromBackup))

            val expected = comparableContents(fromDatabase)
            val found = comparableContents(fromBackup)
            val detail = expected.keys.filter { expected[it] != found[it] }.map { key ->
                val onlyInDatabase = (expected.getValue(key) - found.getValue(key).toSet()).size
                val onlyInBackup = (found.getValue(key) - expected.getValue(key).toSet()).size
                "$key: $onlyInDatabase only in the database, $onlyInBackup only in the backup"
            }
            println("Real pair ${pair.name}, encrypted: ${password != null}: compared ${expected.mapValues { it.value.size }}, differences: $detail")
            assertThat(detail).isEmpty()
        }
    }
}
