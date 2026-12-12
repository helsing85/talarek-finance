package app.helsing85.finance

import androidx.room3.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.helsing85.finance.core.database.TalarekDatabase
import app.helsing85.finance.core.database.createFileAndClose
import app.helsing85.finance.core.database.talarekDefaults
import app.helsing85.finance.core.importer.BackupImportRequest
import app.helsing85.finance.core.importer.ImportResult
import app.helsing85.finance.core.importer.RefusalReason
import app.helsing85.finance.core.importer.importLegacyBackup
import app.helsing85.finance.core.importer.madeUpBackupXml
import app.helsing85.finance.core.importer.writeMadeUpBackup
import com.google.common.truth.Truth.assertThat
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Android has its own XML parser and crypto provider, so backups need proving here as well. The data is made up. */
@RunWith(AndroidJUnit4::class)
class BackupImportOnDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val root = File(context.noBackupFilesDir, "backup-import-test")
    private val live = File(root, "talarek.db")
    private val backup = File(root, "Backup.cdb")

    @Before
    fun setUp() {
        root.deleteRecursively()
        root.mkdirs()
    }

    @After
    fun tearDown() {
        root.deleteRecursively()
    }

    private suspend fun import(password: String?): ImportResult = importLegacyBackup(
        BackupImportRequest(
            source = backup.inputStream(),
            sourceName = backup.name,
            password = password?.toCharArray(),
            workDir = File(root, "work"),
            liveDatabase = live,
            snapshotDir = File(root, "snapshots"),
            createEmptyDatabase = { file ->
                Room.databaseBuilder<TalarekDatabase>(context, file.path).talarekDefaults().build().createFileAndClose()
            },
        ),
    )

    @Test
    fun importsAnEncryptedBackup() = runBlocking {
        writeMadeUpBackup(backup, "zażółć".toCharArray())
        val result = import("zażółć")
        assertThat(result).isInstanceOf(ImportResult.Imported::class.java)
        assertThat((result as ImportResult.Imported).report.matches).isTrue()

        val db = Room.databaseBuilder<TalarekDatabase>(context, live.path).talarekDefaults().build()
        try {
            assertThat(db.balanceDao().balance(1, LocalDate.parse("2026-06-30"))).isEqualTo(989300)
        } finally {
            db.close()
        }
    }

    @Test
    fun refusesAWrongPassword() = runBlocking {
        writeMadeUpBackup(backup, "right".toCharArray())
        assertThat((import("wrong") as ImportResult.Refused).reason).isEqualTo(RefusalReason.WRONG_PASSWORD_OR_DAMAGED)
        assertThat(live.exists()).isFalse()
    }

    @Test
    fun doesNotLoadAnythingOutsideTheDocument() = runBlocking {
        val outside = File(root, "outside.txt").also { it.writeText("OUTSIDE") }
        writeMadeUpBackup(
            backup,
            xml = madeUpBackupXml {
                it.replace("<CashDroid ", "<!DOCTYPE CashDroid [<!ENTITY x SYSTEM \"${outside.toURI()}\">]><CashDroid ")
                    .replace("<Memo>salary</Memo>", "<Memo>&x;</Memo>")
            },
        )
        assertThat(import(null)).isInstanceOf(ImportResult.Refused::class.java)
        assertThat(live.exists()).isFalse()
    }
}
