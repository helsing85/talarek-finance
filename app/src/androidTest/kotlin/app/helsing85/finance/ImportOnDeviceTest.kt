package app.helsing85.finance

import androidx.room3.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.helsing85.finance.core.database.TalarekDatabase
import app.helsing85.finance.core.database.createFileAndClose
import app.helsing85.finance.core.database.talarekDefaults
import app.helsing85.finance.core.importer.ImportResult
import app.helsing85.finance.core.importer.LegacyImportRequest
import app.helsing85.finance.core.importer.importLegacyDatabase
import app.helsing85.finance.core.importer.writeMadeUpLegacyDatabase
import com.google.common.truth.Truth.assertThat
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** The importer's own tests run on the JVM. This proves the whole pipeline also works on Android, with made-up data. */
@RunWith(AndroidJUnit4::class)
class ImportOnDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val root = File(context.noBackupFilesDir, "import-test")
    private val live = File(root, "talarek.db")

    @Before
    fun setUp() {
        root.deleteRecursively()
        root.mkdirs()
    }

    @After
    fun tearDown() {
        root.deleteRecursively()
    }

    private suspend fun importOnce(source: File): ImportResult = importLegacyDatabase(
        LegacyImportRequest(
            source = source.inputStream(),
            sourceName = source.name,
            hasUnfinishedWrite = false,
            workDir = File(root, "work"),
            liveDatabase = live,
            snapshotDir = File(root, "snapshots"),
            createEmptyDatabase = { file ->
                Room.databaseBuilder<TalarekDatabase>(context, file.path).talarekDefaults().build().createFileAndClose()
            },
        ),
    )

    @Test
    fun importsVerifiesSwapsAndSnapshots() = runBlocking {
        val source = File(root, "CashDroidKaC.db")
        writeMadeUpLegacyDatabase(source)

        val first = importOnce(source)
        assertThat(first).isInstanceOf(ImportResult.Imported::class.java)
        assertThat((first as ImportResult.Imported).report.matches).isTrue()
        assertThat(first.snapshot).isNull()

        val db = Room.databaseBuilder<TalarekDatabase>(context, live.path).talarekDefaults().build()
        try {
            assertThat(db.balanceDao().balance(1, LocalDate.parse("2026-06-30"))).isEqualTo(989300)
        } finally {
            db.close()
        }

        val second = importOnce(source)
        assertThat(second).isInstanceOf(ImportResult.Imported::class.java)
        assertThat((second as ImportResult.Imported).snapshot!!.isFile).isTrue()
    }
}
