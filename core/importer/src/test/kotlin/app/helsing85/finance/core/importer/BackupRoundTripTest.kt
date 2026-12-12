package app.helsing85.finance.core.importer

import androidx.room3.Room
import app.helsing85.finance.core.backup.BackupEngine
import app.helsing85.finance.core.backup.BackupReason
import app.helsing85.finance.core.backup.RestoreResult
import app.helsing85.finance.core.database.TalarekDatabase
import app.helsing85.finance.core.database.createFileAndClose
import app.helsing85.finance.core.database.sql.*
import app.helsing85.finance.core.database.talarekDefaults
import com.google.common.truth.Truth.assertThat
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Phase 4's exit test: import, back up, change the data, restore, and compare every table with the original. */
class BackupRoundTripTest {
    @get:Rule val folder = TemporaryFolder()

    private val live get() = File(folder.root, "app/talarek.db")
    private val backups get() = File(folder.root, "Backups")
    private val work get() = File(folder.root, "work")

    private fun importFrom(source: File) {
        val result = runBlocking {
            importLegacyDatabase(
                LegacyImportRequest(
                    source.inputStream(), source.name, false, work, live, backups,
                    { file ->
                        file.absoluteFile.parentFile?.mkdirs()
                        Room.databaseBuilder<TalarekDatabase>(file.path).talarekDefaults().build().createFileAndClose()
                    },
                ),
            )
        }
        assertThat(result).isInstanceOf(ImportResult.Imported::class.java)
    }

    /** One hash per table, from every column of every row, so that a failure names the table and no data. */
    private fun tableHashes(file: File): Map<String, String> = file.withConnection(::openImmutable) { connection ->
        val tables = mutableListOf<String>()
        connection.forEachRow("SELECT name FROM sqlite_master WHERE type = 'table' ORDER BY name") { tables += it.getText(0) }
        tables.associateWith { table ->
            val columns = mutableListOf<String>()
            connection.forEachRow("SELECT name FROM pragma_table_info('$table')") { columns += it.getText(0) }
            val quoted = columns.joinToString(" || ',' || ") { "quote(`$it`)" }
            val digest = MessageDigest.getInstance("SHA-256")
            connection.forEachRow("SELECT $quoted FROM `$table` ORDER BY rowid") { digest.update(it.getText(0).toByteArray()) }
            digest.digest().joinToString("") { "%02x".format(it) }
        }
    }

    private fun roundTrip(source: File): Int {
        importFrom(source)
        val before = tableHashes(live)
        val engine = BackupEngine(live, backups, work, "test")
        val backup = engine.createBackup(BackupReason.MANUAL)

        live.withConnection(::openReadWrite) { it.execute("UPDATE txn SET memo = 'changed', amount_minor = amount_minor + 1") }
        assertThat(tableHashes(live)["txn"]).isNotEqualTo(before["txn"])

        assertThat(engine.restore(backup.file.inputStream())).isInstanceOf(RestoreResult.Restored::class.java)
        assertThat(tableHashes(live)).isEqualTo(before)
        return before.size
    }

    @Test
    fun `made-up data comes back exactly`() {
        val source = File(folder.root, "CashDroidKaC.db")
        writeMadeUpLegacyDatabase(source)
        assertThat(roundTrip(source)).isGreaterThan(15)
    }

    /** The user's real data, kept out of git. It runs only where the copy exists, and prints only counts. */
    @Test
    fun `real data comes back exactly`() {
        val real = File("../../fixtures/private/emulator-CashDroidKaC.db")
        assumeTrue("No private fixture here", real.isFile)
        println("Real round trip: ${roundTrip(real)} tables identical")
    }
}
