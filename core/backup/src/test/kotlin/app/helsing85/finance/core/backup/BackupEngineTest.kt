package app.helsing85.finance.core.backup

import androidx.room3.Room
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import app.helsing85.finance.core.database.AccountEntity
import app.helsing85.finance.core.database.CategoryEntity
import app.helsing85.finance.core.database.CurrencyEntity
import app.helsing85.finance.core.database.SplitEntity
import app.helsing85.finance.core.database.TALAREK_SCHEMA_VERSION
import app.helsing85.finance.core.database.TalarekDatabase
import app.helsing85.finance.core.database.TransferEntity
import app.helsing85.finance.core.database.TxnEntity
import app.helsing85.finance.core.database.sql.forEachRow
import app.helsing85.finance.core.database.sql.openImmutable
import app.helsing85.finance.core.database.sql.queryLong
import app.helsing85.finance.core.database.sql.withConnection
import app.helsing85.finance.core.database.talarekDefaults
import app.helsing85.finance.core.model.TransactionStatus
import com.google.common.truth.Truth.assertThat
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Filled in from the JVM's PBKDF2, with the password encoded as UTF-8. */
private const val EXPECTED_KEY = "92c9c7cb8f148f71087e527dfd8e6867b73bde635a3d04645cf5f3e77b426349"

/** The schema of the database these tests make, as the app makes it. */
private const val SCHEMA = TALAREK_SCHEMA_VERSION

class BackupEngineTest {
    @get:Rule val folder = TemporaryFolder()

    private var clock: Instant = Instant.parse("2026-06-30T12:00:00.123Z")
    private val live get() = File(folder.root, "app/talarek.db")
    private val backups get() = File(folder.root, "Backups")
    private val work get() = File(folder.root, "work")
    private val day = LocalDate.of(2026, 3, 15)

    private fun engine(schema: Int = SCHEMA) = BackupEngine(live, backups, work, "1.2.3", { clock }, ZoneOffset.UTC, schema)

    private fun open(): TalarekDatabase {
        live.parentFile.mkdirs()
        return Room.databaseBuilder<TalarekDatabase>(live.path).talarekDefaults().build()
    }

    /** Made-up data that uses every kind of value: text with odd characters, NULLs, empty strings, negative numbers. */
    @Before
    fun fill(): Unit = runBlocking {
        val db = open()
        try {
            val dao = db.ledgerDao()
            dao.upsert(CurrencyEntity("PLN", 2))
            val a = dao.insert(AccountEntity(name = "Checking żółć", type = "Bank", currencyCode = "PLN", description = ""))
            val b = dao.insert(AccountEntity(name = "Savings", type = "Bank", currencyCode = "PLN", closed = true))
            val food = dao.insert(CategoryEntity(name = "Food", color = -65536))
            val first = dao.insert(TxnEntity(date = day, accountId = a, categoryId = food, payee = "O'Brien \"&\" <co>", amountMinor = -1234, memo = "line\nbreak", status = TransactionStatus.CLEARED))
            val second = dao.insert(TxnEntity(date = day, accountId = a, amountMinor = -3000, payee = "", status = TransactionStatus.RECONCILED))
            dao.insert(SplitEntity(txnId = second, amountMinor = -3000, categoryId = food))
            dao.insert(TransferEntity(txnId = first, targetAccountId = b, targetAmountMinor = 1234, status = TransactionStatus.VOID))
        } finally {
            db.close()
        }
    }

    /** Everything in every table, written out independently of the engine's own digest. */
    private fun dump(file: File): List<String> {
        val lines = mutableListOf<String>()
        file.withConnection(::openImmutable) { connection ->
            lines += "version ${connection.queryLong("PRAGMA user_version")}"
            connection.forEachRow("SELECT type, name, sql FROM sqlite_master WHERE name NOT LIKE 'sqlite_autoindex%' ORDER BY type, name") {
                lines += "${it.getText(0)} ${it.getText(1)} ${if (it.isNull(2)) "" else it.getText(2)}"
            }
            val tables = mutableListOf<String>()
            connection.forEachRow("SELECT name FROM sqlite_master WHERE type = 'table' ORDER BY name") { tables += it.getText(0) }
            tables.forEach { table ->
                val columns = mutableListOf<String>()
                connection.forEachRow("SELECT name FROM pragma_table_info('$table')") { columns += it.getText(0) }
                val quoted = columns.joinToString(" || ',' || ") { "quote(`$it`)" }
                connection.forEachRow("SELECT $quoted FROM `$table` ORDER BY rowid") { lines += "$table: ${it.getText(0)}" }
            }
        }
        return lines
    }

    private fun restore(file: File, engine: BackupEngine = engine()) = engine.restore(file.inputStream())

    private fun reason(result: RestoreResult) = (result as RestoreResult.Refused).problem

    private fun assertLiveUnchanged(before: List<String>) {
        assertThat(dump(live)).isEqualTo(before)
        assertThat(work.listFiles().orEmpty().toList()).isEmpty()
    }

    /** Rewrites a backup's entries, to imitate damage or a backup from elsewhere. */
    private fun rewrite(backup: File, target: File, change: (String, ByteArray) -> ByteArray?) {
        val entries = linkedMapOf<String, ByteArray>()
        ZipInputStream(backup.inputStream()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                entries[entry.name] = zip.readBytes()
            }
        }
        ZipOutputStream(target.outputStream()).use { zip ->
            entries.forEach { (name, bytes) ->
                change(name, bytes)?.let {
                    zip.putNextEntry(ZipEntry(name))
                    zip.write(it)
                    zip.closeEntry()
                }
            }
        }
    }

    private fun editManifest(backup: File, target: File, edit: (String) -> String) = rewrite(backup, target) { name, bytes ->
        if (name == "manifest.json") edit(bytes.toString(Charsets.UTF_8)).toByteArray() else bytes
    }

    @Test
    fun `a restore brings back every table bit for bit`() {
        val before = dump(live)
        val backup = engine().createBackup(BackupReason.MANUAL)

        runBlocking {
            val db = open()
            try {
                db.ledgerDao().insert(TxnEntity(date = day, accountId = 1, amountMinor = 999, status = TransactionStatus.CLEARED))
                db.ledgerDao().deleteTxn(1)
            } finally {
                db.close()
            }
        }
        assertThat(dump(live)).isNotEqualTo(before)

        val result = restore(backup.file)
        assertThat(result).isInstanceOf(RestoreResult.Restored::class.java)
        assertThat(dump(live)).isEqualTo(before)
    }

    @Test
    fun `a restored database opens in the app, stays STRICT and takes new rows`() = runBlocking {
        val backup = engine().createBackup(BackupReason.MANUAL)
        restore(backup.file)
        val db = open()
        try {
            assertThat(db.balanceDao().balance(1, day)).isEqualTo(-4234)
            val id = db.ledgerDao().insert(TxnEntity(date = day, accountId = 1, amountMinor = 1, status = TransactionStatus.CLEARED))
            assertThat(id).isEqualTo(3)
            assertThat(db.balanceDao().balance(1, day)).isEqualTo(-4233)
        } finally {
            db.close()
        }
        live.withConnection(::openImmutable) {
            assertThat(it.queryLong("SELECT strict FROM pragma_table_list WHERE name = 'txn'")).isEqualTo(1)
        }
    }

    @Test
    fun `a restore snapshots the database it replaces first`() {
        val backup = engine().createBackup(BackupReason.MANUAL)
        runBlocking {
            val db = open()
            try {
                db.ledgerDao().insert(TxnEntity(date = day, accountId = 1, amountMinor = 999, status = TransactionStatus.CLEARED))
            } finally {
                db.close()
            }
        }
        val beforeRestore = dump(live)
        clock = clock.plusSeconds(1)
        val result = restore(backup.file) as RestoreResult.Restored
        assertThat(result.safetySnapshot!!.name).isEqualTo("Talarek Backup 2026-06-30_12-00-01-123 before restore.talarek")
        val extracted = File(folder.root, "extracted.db").also { extractBackupDatabase(result.safetySnapshot!!, it) }
        assertThat(dump(extracted)).isEqualTo(beforeRestore)
    }

    @Test
    fun `restoring with no current database takes no snapshot`() {
        val backup = engine().createBackup(BackupReason.MANUAL)
        val elsewhere = File(folder.root, "elsewhere").also { backup.file.copyTo(it) }
        live.delete()
        backups.deleteRecursively()
        val result = restore(elsewhere) as RestoreResult.Restored
        assertThat(result.safetySnapshot).isNull()
        assertThat(live.exists()).isTrue()
    }

    @Test
    fun `a backup describes itself`() {
        val manifest = engine().createBackup(BackupReason.AUTOMATIC).manifest!!
        assertThat(manifest.schemaVersion).isEqualTo(SCHEMA)
        assertThat(manifest.appVersion).isEqualTo("1.2.3")
        assertThat(manifest.reason).isEqualTo(BackupReason.AUTOMATIC)
        assertThat(manifest.createdAt).isEqualTo("2026-06-30T12:00:00.123Z")
        assertThat(manifest.rowCounts["txn"]).isEqualTo(2)
        assertThat(manifest.rowCounts["split"]).isEqualTo(1)
        // The transfer leg is void, so Savings stays at zero.
        assertThat(manifest.balances).containsExactly("1", -4234L, "2", 0L)
    }

    @Test
    fun `backups are listed oldest first, and never overwrite each other`() {
        val first = engine().createBackup(BackupReason.MANUAL)
        val same = engine().createBackup(BackupReason.MANUAL)
        clock = clock.plusSeconds(60)
        val later = engine().createBackup(BackupReason.AUTOMATIC)
        assertThat(first.file.name).isEqualTo("Talarek Backup 2026-06-30_12-00-00-123 manual.talarek")
        assertThat(same.file.name).isEqualTo("Talarek Backup 2026-06-30_12-00-00-123 manual 1.talarek")
        assertThat(engine().listBackups().map { it.file.name }.last()).isEqualTo(later.file.name)
        assertThat(engine().listBackups()).hasSize(3)
    }

    @Test
    fun `nothing temporary is left behind`() {
        engine().createBackup(BackupReason.MANUAL)
        assertThat(work.listFiles().orEmpty().toList()).isEmpty()
        assertThat(backups.listFiles()!!.filter { it.extension != "talarek" }).isEmpty()
    }

    @Test
    fun `an unreadable file stays listed and is never removed`() {
        engine().createBackup(BackupReason.MANUAL)
        val junk = File(backups, "junk.talarek").also { it.writeText("junk") }
        val listed = engine().listBackups()
        assertThat(listed.map { it.file }).contains(junk)
        assertThat(listed.first { it.file == junk }.manifest).isNull()
        engine().createBackup(BackupReason.MANUAL)
        assertThat(junk.exists()).isTrue()
    }

    @Test
    fun `an automatic backup is skipped if the data has not changed`() {
        assertThat(engine().createBackupIfChanged(BackupReason.AUTOMATIC)).isNotNull()
        clock = clock.plusSeconds(60)
        assertThat(engine().createBackupIfChanged(BackupReason.AUTOMATIC)).isNull()
        runBlocking {
            val db = open()
            try {
                db.ledgerDao().insert(TxnEntity(date = day, accountId = 1, amountMinor = 1, memo = "new", status = TransactionStatus.CLEARED))
            } finally {
                db.close()
            }
        }
        clock = clock.plusSeconds(60)
        assertThat(engine().createBackupIfChanged(BackupReason.AUTOMATIC)).isNotNull()
        assertThat(engine().listBackups()).hasSize(2)
    }

    @Test
    fun `a backup taken while the app is using the database includes what is not yet in the main file`() = runBlocking {
        val db = open()
        try {
            db.ledgerDao().insert(TxnEntity(date = day, accountId = 1, amountMinor = 7777, status = TransactionStatus.CLEARED))
            val backup = engine().createBackup(BackupReason.AUTOMATIC)
            assertThat(backup.manifest!!.rowCounts["txn"]).isEqualTo(3)
            assertThat(backup.manifest!!.balances["1"]).isEqualTo(-4234L + 7777)
        } finally {
            db.close()
        }
    }

    private var password: CharArray? = null

    /** Few iterations, so that the tests stay fast. */
    private fun encryptingEngine() = BackupEngine(live, backups, work, "1.2.3", { clock }, ZoneOffset.UTC, SCHEMA, { password }, 1000)

    @Test
    fun `backups are not encrypted unless asked`() {
        val backup = engine().createBackup(BackupReason.MANUAL)
        assertThat(backup.isEncrypted).isFalse()
        ZipInputStream(backup.file.inputStream()).use { assertThat(it.nextEntry!!.name).isEqualTo("manifest.json") }
    }

    @Test
    fun `an encrypted backup restores bit for bit and hides its contents`() {
        val before = dump(live)
        password = "zażółć".toCharArray()
        val backup = encryptingEngine().createBackup(BackupReason.MANUAL)
        assertThat(backup.isEncrypted).isTrue()
        val raw = backup.file.readBytes().toString(Charsets.ISO_8859_1)
        // Longer strings only: two random bytes could match anything.
        listOf("manifest", "balances", "talarek.db", "PK\u0003\u0004").forEach { assertThat(raw).doesNotContain(it) }

        runBlocking {
            val db = open()
            try {
                db.ledgerDao().insert(TxnEntity(date = day, accountId = 1, amountMinor = 5, status = TransactionStatus.CLEARED))
            } finally {
                db.close()
            }
        }
        password = null
        val result = encryptingEngine().restore(backup.file.inputStream(), "zażółć".toCharArray())
        assertThat(result).isInstanceOf(RestoreResult.Restored::class.java)
        assertThat(dump(live)).isEqualTo(before)
    }

    @Test
    fun `an encrypted backup needs its password`() {
        val before = dump(live)
        password = "right".toCharArray()
        val backup = encryptingEngine().createBackup(BackupReason.MANUAL)
        password = null
        assertThat(reason(encryptingEngine().restore(backup.file.inputStream()))).isEqualTo(BackupProblem.NEEDS_PASSWORD)
        assertThat(reason(encryptingEngine().restore(backup.file.inputStream(), "wrong".toCharArray()))).isEqualTo(BackupProblem.WRONG_PASSWORD_OR_DAMAGED)
        assertLiveUnchanged(before)
    }

    @Test
    fun `any change to an encrypted backup is refused, the header included`() {
        val before = dump(live)
        password = "right".toCharArray()
        val backup = encryptingEngine().createBackup(BackupReason.MANUAL).file
        val bytes = backup.readBytes()
        listOf(10, 20, 30, bytes.size / 2, bytes.size - 1).forEach { position ->
            val changed = bytes.copyOf()
            changed[position] = (changed[position].toInt() xor 1).toByte()
            val target = File(folder.root, "changed").also { it.writeBytes(changed) }
            assertThat(reason(encryptingEngine().restore(target.inputStream()))).isEqualTo(BackupProblem.WRONG_PASSWORD_OR_DAMAGED)
        }
        val cut = File(folder.root, "cut").also { it.writeBytes(bytes.copyOf(12)) }
        assertThat(reason(encryptingEngine().restore(cut.inputStream()))).isEqualTo(BackupProblem.DAMAGED)
        assertLiveUnchanged(before)
    }

    @Test
    fun `encrypted backups are listed locked, and unlock on request`() {
        password = "right".toCharArray()
        encryptingEngine().createBackup(BackupReason.MANUAL)
        val listed = encryptingEngine().listBackups().single()
        assertThat(listed.isEncrypted).isTrue()
        assertThat(listed.manifest).isNull()
        assertThat(encryptingEngine().unlockManifest(listed.file, "right".toCharArray())!!.rowCounts["txn"]).isEqualTo(2)
        assertThat(encryptingEngine().unlockManifest(listed.file, "wrong".toCharArray())).isNull()
    }

    @Test
    fun `change detection sees through encryption, and a new password makes a new backup`() {
        password = "right".toCharArray()
        assertThat(encryptingEngine().createBackupIfChanged(BackupReason.AUTOMATIC)).isNotNull()
        clock = clock.plusSeconds(60)
        assertThat(encryptingEngine().createBackupIfChanged(BackupReason.AUTOMATIC)).isNull()
        password = "other".toCharArray()
        clock = clock.plusSeconds(60)
        assertThat(encryptingEngine().createBackupIfChanged(BackupReason.AUTOMATIC)).isNotNull()
    }

    @Test
    fun `safety snapshots are encrypted too when encryption is on`() {
        val plain = engine().createBackup(BackupReason.MANUAL)
        password = "right".toCharArray()
        clock = clock.plusSeconds(60)
        val result = encryptingEngine().restore(plain.file.inputStream()) as RestoreResult.Restored
        assertThat(encryptingEngine().listBackups().first { it.file == result.safetySnapshot }.isEncrypted).isTrue()
    }

    @Test
    fun `the key derivation gives the fixed answer that the device test also checks`() {
        val key = BackupEncryption.deriveKey("zażółć".toCharArray(), ByteArray(16) { it.toByte() }, 1000)
        assertThat(key.toHex()).isEqualTo(EXPECTED_KEY)
    }

    @Test
    fun `refuses a file that is not a backup`() {
        val before = dump(live)
        val junk = File(folder.root, "junk").also { it.writeText("this is not a zip") }
        assertThat(reason(restore(junk))).isEqualTo(BackupProblem.NOT_A_BACKUP)
        assertLiveUnchanged(before)
    }

    @Test
    fun `refuses a backup without its database or manifest`() {
        val before = dump(live)
        val backup = engine().createBackup(BackupReason.MANUAL).file
        val target = File(folder.root, "broken")
        rewrite(backup, target) { name, bytes -> if (name == "talarek.db") null else bytes }
        assertThat(reason(restore(target))).isEqualTo(BackupProblem.NOT_A_BACKUP)
        rewrite(backup, target) { name, bytes -> if (name == "manifest.json") null else bytes }
        assertThat(reason(restore(target))).isEqualTo(BackupProblem.NOT_A_BACKUP)
        assertLiveUnchanged(before)
    }

    @Test
    fun `refuses a truncated backup`() {
        val before = dump(live)
        val backup = engine().createBackup(BackupReason.MANUAL).file
        val bytes = backup.readBytes()
        val target = File(folder.root, "cut").also { it.writeBytes(bytes.copyOf(bytes.size / 2)) }
        assertThat(reason(restore(target))).isAnyOf(BackupProblem.DAMAGED, BackupProblem.NOT_A_BACKUP)
        assertLiveUnchanged(before)
    }

    @Test
    fun `refuses a flipped byte in the compressed file`() {
        val before = dump(live)
        val backup = engine().createBackup(BackupReason.MANUAL).file
        val bytes = backup.readBytes()
        bytes[bytes.size / 2] = (bytes[bytes.size / 2].toInt() xor 0x55).toByte()
        val target = File(folder.root, "flipped").also { it.writeBytes(bytes) }
        assertThat(restore(target)).isInstanceOf(RestoreResult.Refused::class.java)
        assertLiveUnchanged(before)
    }

    @Test
    fun `refuses a database that was changed inside the backup`() {
        val before = dump(live)
        val backup = engine().createBackup(BackupReason.MANUAL).file
        val changed = File(folder.root, "changed.db").also { extractBackupDatabase(backup, it) }
        BundledSQLiteDriver().open(changed.path).let { connection: SQLiteConnection ->
            try {
                connection.execSQL("UPDATE txn SET amount_minor = amount_minor + 1 WHERE id = 1")
            } finally {
                connection.close()
            }
        }
        val target = File(folder.root, "tampered")
        rewrite(backup, target) { name, bytes -> if (name == "talarek.db") changed.readBytes() else bytes }
        assertThat(reason(restore(target))).isEqualTo(BackupProblem.DOES_NOT_MATCH_ITS_MANIFEST)
        assertLiveUnchanged(before)
    }

    @Test
    fun `refuses a manifest that does not match, whichever part differs`() {
        val before = dump(live)
        val backup = engine().createBackup(BackupReason.MANUAL)
        val manifest = backup.manifest!!
        val target = File(folder.root, "edited")
        listOf(
            manifest.fileSha256 to "0".repeat(64),
            manifest.dataSha256 to "0".repeat(64),
            "\"1\": -4234" to "\"1\": -4235",
            "\"txn\": 2" to "\"txn\": 3",
        ).forEach { (old, new) ->
            editManifest(backup.file, target) {
                assertThat(it).contains(old)
                it.replace(old, new)
            }
            assertThat(reason(restore(target))).isEqualTo(BackupProblem.DOES_NOT_MATCH_ITS_MANIFEST)
        }
        assertLiveUnchanged(before)
    }

    @Test
    fun `refuses a backup from a newer version of the app`() {
        val before = dump(live)
        val backup = engine().createBackup(BackupReason.MANUAL).file
        val target = File(folder.root, "newer")
        editManifest(backup, target) { it.replace("\"schemaVersion\": $SCHEMA", "\"schemaVersion\": ${SCHEMA + 1}") }
        assertThat(reason(restore(target))).isEqualTo(BackupProblem.NEWER_THAN_THIS_APP)
        editManifest(backup, target) { it.replace("\"format\": 1", "\"format\": 2") }
        assertThat(reason(restore(target))).isEqualTo(BackupProblem.NEWER_THAN_THIS_APP)
        assertLiveUnchanged(before)
    }

    @Test
    fun `a backup that cannot be taken stops the restore and changes nothing`() {
        val backup = engine().createBackup(BackupReason.MANUAL).file
        val before = dump(live)
        val full = File(folder.root, "not-a-folder").also { it.writeText("a file where the folder should be") }
        val engine = BackupEngine(live, File(full, "Backups"), work, "1.2.3", { clock }, ZoneOffset.UTC)
        assertThat(reason(restore(backup, engine))).isEqualTo(BackupProblem.COULD_NOT_WRITE)
        assertLiveUnchanged(before)
    }

    @Test
    fun `a failed restore makes no snapshot`() {
        val count = engine().listBackups().size
        val junk = File(folder.root, "junk").also { it.writeText("junk") }
        restore(junk)
        assertThat(engine().listBackups()).hasSize(count)
    }

    @Test
    fun `a pending migration gets a snapshot first`() {
        assertThat(engine().snapshotBeforeMigration()).isNull()
        val result = engine(schema = SCHEMA + 1).snapshotBeforeMigration()
        assertThat(result!!.file.name).endsWith(" before migration.talarek")
        assertThat(result.manifest!!.schemaVersion).isEqualTo(SCHEMA)
        live.delete()
        assertThat(engine(schema = SCHEMA + 1).snapshotBeforeMigration()).isNull()
    }

    @Test
    fun `creating a backup with no database fails clearly`() {
        live.delete()
        sidecarsOf(live).forEach(File::delete)
        val error = assertThrows(BackupException::class.java) { engine().createBackup(BackupReason.MANUAL) }
        assertThat(error.problem).isEqualTo(BackupProblem.COULD_NOT_WRITE)
        assertThat(work.listFiles().orEmpty().toList()).isEmpty()
    }

    private class FakeMirror(val failWrites: Boolean = false, val corrupt: Boolean = false) : BackupMirror {
        val files = linkedMapOf<String, ByteArray>()

        override fun list() = files.keys.toSet()

        override fun openWrite(name: String): OutputStream {
            if (failWrites) throw IOException("full")
            return object : ByteArrayOutputStream() {
                override fun close() {
                    val bytes = toByteArray()
                    if (corrupt) bytes[0] = (bytes[0] + 1).toByte()
                    files[name] = bytes
                }
            }
        }

        override fun openRead(name: String): InputStream = ByteArrayInputStream(files.getValue(name))

        override fun rename(from: String, to: String) {
            files[to] = files.remove(from)!!
        }

        override fun delete(name: String) {
            files.remove(name)
        }
    }

    @Test
    fun `mirroring copies only what is missing and never deletes`() {
        val first = engine().createBackup(BackupReason.MANUAL)
        val mirror = FakeMirror()
        assertThat(engine().mirrorBackups(mirror).copied).isEqualTo(1)
        assertThat(mirror.files[first.file.name]).isEqualTo(first.file.readBytes())

        mirror.files["older one from before.talarek"] = byteArrayOf(1)
        clock = clock.plusSeconds(60)
        val second = engine().createBackup(BackupReason.MANUAL)
        val result = engine().mirrorBackups(mirror)
        assertThat(result.copied).isEqualTo(1)
        assertThat(mirror.files.keys).containsExactly(first.file.name, "older one from before.talarek", second.file.name)
    }

    @Test
    fun `a backup from the mirror restores`() {
        val before = dump(live)
        val backup = engine().createBackup(BackupReason.MANUAL)
        val mirror = FakeMirror()
        engine().mirrorBackups(mirror)
        live.delete()
        sidecarsOf(live).forEach(File::delete)
        val result = engine().restore(mirror.openRead(backup.file.name))
        assertThat(result).isInstanceOf(RestoreResult.Restored::class.java)
        assertThat(dump(live)).isEqualTo(before)
    }

    @Test
    fun `a mirror copy that reads back wrong is removed and reported`() {
        val backup = engine().createBackup(BackupReason.MANUAL)
        val mirror = FakeMirror(corrupt = true)
        val result = engine().mirrorBackups(mirror)
        assertThat(result.copied).isEqualTo(0)
        assertThat(result.failed).containsExactly(backup.file.name)
        assertThat(mirror.files).isEmpty()
        assertThat(backup.file.exists()).isTrue()
    }

    @Test
    fun `a mirror that cannot be written is reported`() {
        engine().createBackup(BackupReason.MANUAL)
        val result = engine().mirrorBackups(FakeMirror(failWrites = true))
        assertThat(result.failed).hasSize(1)
    }

    @Test
    fun `a backup copied before is not copied again after the user deleted it there`() {
        val first = engine().createBackup(BackupReason.MANUAL)
        val mirror = FakeMirror()
        val result = engine().mirrorBackups(mirror)
        assertThat(result.mirrored).containsExactly(first.file.name)
        mirror.files.clear()
        clock = clock.plusSeconds(60)
        val second = engine().createBackup(BackupReason.MANUAL)
        assertThat(engine().mirrorBackups(mirror, copiedBefore = result.mirrored).copied).isEqualTo(1)
        assertThat(mirror.files.keys).containsExactly(second.file.name)
    }

    @Test
    fun `a failed copy is tried again`() {
        engine().createBackup(BackupReason.MANUAL)
        val failed = engine().mirrorBackups(FakeMirror(failWrites = true))
        assertThat(failed.mirrored).isEmpty()
        assertThat(engine().mirrorBackups(FakeMirror(), failed.mirrored).copied).isEqualTo(1)
    }

    @Test
    fun `kinds come from the names`() {
        assertThat(backupKindOf("Talarek Backup 2026-03-15_10-00-00-000 manual.talarek")).isEqualTo(BackupKind.MANUAL)
        assertThat(backupKindOf("Talarek Backup 2026-03-15_10-00-00-000 automatic 2.talarek")).isEqualTo(BackupKind.AUTOMATIC)
        assertThat(backupKindOf("Talarek Backup 2026-03-15_10-00-00-000 before import.talarek")).isEqualTo(BackupKind.SNAPSHOT)
        assertThat(backupKindOf("Talarek Backup 2026-03-15_10-00-00-000 before migration.talarek")).isEqualTo(BackupKind.SNAPSHOT)
        assertThat(backupKindOf("my copy.talarek")).isNull()
        assertThat(backupKindOf("Talarek Backup 2026-03-15_10-00-00-000 something.talarek")).isNull()
    }

    @Test
    fun `times come from the names`() {
        val utc = ZoneId.of("UTC")
        assertThat(backupTimeOf("Talarek Backup 2026-03-15_10-20-30-456 automatic 2.talarek", utc))
            .isEqualTo(Instant.parse("2026-03-15T10:20:30.456Z").toEpochMilli())
        assertThat(backupTimeOf("Talarek Backup 2026-03-15_10-00-00-000 before import.talarek", ZoneId.of("Europe/Warsaw")))
            .isEqualTo(Instant.parse("2026-03-15T09:00:00Z").toEpochMilli())
        assertThat(backupTimeOf("my copy.talarek", utc)).isNull()
        assertThat(backupTimeOf("Talarek Backup yesterday manual.talarek", utc)).isNull()
    }

    @Test
    fun `retention keeps the newest of each kind, counted apart`() {
        fun name(day: Int, reason: String) = "Talarek Backup 2026-03-${"%02d".format(day)}_10-00-00-000 $reason.talarek"
        val names = listOf(
            name(1, "automatic"), name(2, "automatic"), name(3, "automatic"),
            name(1, "manual"), name(5, "manual"),
            name(4, "before import"),
            "my copy.talarek",
        )
        assertThat(backupsBeyond(names, 2)).containsExactly(name(1, "automatic"))
        assertThat(backupsBeyond(names, 1)).containsExactly(name(1, "automatic"), name(1, "manual"), name(2, "automatic")).inOrder()
        assertThat(backupsBeyond(names, 0)).isEmpty()
    }

    @Test
    fun `retention deletes in this app's folder only what is beyond the count`() {
        val old = engine().createBackup(BackupReason.AUTOMATIC)
        clock = clock.plusSeconds(60)
        val manual = engine().createBackup(BackupReason.MANUAL)
        clock = clock.plusSeconds(60)
        val newer = engine().createBackup(BackupReason.AUTOMATIC)
        assertThat(engine().applyRetention(1)).containsExactly(old.file.name)
        assertThat(engine().listBackups().map { it.file.name }).containsExactly(manual.file.name, newer.file.name)
    }

    @Test
    fun `deleting refuses a file outside the backups`() {
        engine().createBackup(BackupReason.MANUAL)
        val elsewhere = File(folder.root, "other.talarek").apply { writeText("x") }
        val error = runCatching { engine().deleteBackup(elsewhere) }.exceptionOrNull()
        assertThat(error).isInstanceOf(IllegalArgumentException::class.java)
        assertThat(elsewhere.exists()).isTrue()
    }

    @Test
    fun `a backup carries its settings to the restore, and the data checks stay as they were`() {
        val withSettings = BackupEngine(live, backups, work, "1.2.3", { clock }, ZoneOffset.UTC, SCHEMA, settings = { """{"theme":"DARK"}""" })
        val backup = withSettings.createBackup(BackupReason.MANUAL)
        val result = engine().restore(backup.file.inputStream())
        assertThat((result as RestoreResult.Restored).settings).isEqualTo("""{"theme":"DARK"}""")
    }

    @Test
    fun `a backup without settings restores with none`() {
        val backup = engine().createBackup(BackupReason.MANUAL)
        val result = engine().restore(backup.file.inputStream())
        assertThat((result as RestoreResult.Restored).settings).isNull()
    }
}
