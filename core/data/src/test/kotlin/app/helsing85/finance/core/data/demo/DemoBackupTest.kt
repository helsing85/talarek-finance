package app.helsing85.finance.core.data.demo

import androidx.room3.Room
import app.helsing85.finance.core.backup.BackupEngine
import app.helsing85.finance.core.backup.BackupReason
import app.helsing85.finance.core.backup.RestoreResult
import app.helsing85.finance.core.data.DatabaseHolder
import app.helsing85.finance.core.database.TalarekDatabase
import app.helsing85.finance.core.database.talarekDefaults
import com.google.common.truth.Truth.assertThat
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Writes the demo data as one of the app's own backups per language, to `build/demo/<language>/` at the project's
 * root, ready to restore on a device for the help pages' screenshots (see `scripts/help/`). Dated today, so the
 * current month, the reminders and the budgets' current periods always have something to show.
 */
class DemoBackupTest {
    @get:Rule val folder = TemporaryFolder()

    @Test
    fun `English demo data makes a backup that passes its check`() = write(DemoNames.ENGLISH)

    @Test
    fun `Polish demo data makes a backup that passes its check`() = write(DemoNames.POLISH)

    private fun write(names: DemoNames) {
        val live = File(folder.root, "talarek.db")
        val holder = DatabaseHolder(Dispatchers.IO) { Room.databaseBuilder<TalarekDatabase>(live.path).talarekDefaults().build() }
        runBlocking {
            holder.ensureOpen()
            DemoData(holder, names, LocalDate.now()).fill()
        }
        holder.database.value?.close()

        val out = File("../../build/demo/${names.language}").apply { deleteRecursively(); mkdirs() }
        val work = File(folder.root, "work").apply { mkdirs() }
        val backup = BackupEngine(live, out, work, "demo").createBackup(BackupReason.MANUAL)

        val manifest = checkNotNull(backup.manifest)
        assertThat(manifest.rowCounts.getValue("txn")).isGreaterThan(500L)
        // A restore runs the same check: the backup must open as the app opens it.
        val restored = BackupEngine(File(folder.root, "other.db"), File(folder.root, "restored"), work, "demo")
            .restore(backup.file.inputStream())
        assertThat(restored).isInstanceOf(RestoreResult.Restored::class.java)
        println("Demo backup (${names.language}): ${backup.file.canonicalPath}")
    }
}
