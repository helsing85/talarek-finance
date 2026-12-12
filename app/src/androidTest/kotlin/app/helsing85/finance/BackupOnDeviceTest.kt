package app.helsing85.finance

import android.net.Uri
import android.provider.DocumentsContract
import androidx.room3.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.helsing85.finance.core.platform.LegacyFolder
import app.helsing85.finance.core.platform.SafBackupMirror
import app.helsing85.finance.core.backup.BackupEngine
import app.helsing85.finance.core.backup.BackupReason
import app.helsing85.finance.core.backup.RestoreResult
import app.helsing85.finance.core.database.AccountEntity
import app.helsing85.finance.core.database.CurrencyEntity
import app.helsing85.finance.core.database.TalarekDatabase
import app.helsing85.finance.core.database.TxnEntity
import app.helsing85.finance.core.database.talarekDefaults
import app.helsing85.finance.core.model.TransactionStatus
import com.google.common.truth.Truth.assertThat
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Backups, restore and the storage-framework mirror on a real Android, with made-up data. */
@RunWith(AndroidJUnit4::class)
class BackupOnDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val root = File(context.noBackupFilesDir, "backup-test")
    private val live = File(root, "talarek.db")
    private val documents = File(context.cacheDir, "test-documents")
    private val day = LocalDate.of(2026, 3, 15)

    private val engine get() = BackupEngine(live, File(root, "Backups"), File(root, "work"), "test")

    private fun tree(folder: String): Uri {
        File(documents, folder).mkdirs()
        return DocumentsContract.buildTreeDocumentUri("${context.packageName}.testdocuments", folder)
    }

    private fun database() = Room.databaseBuilder<TalarekDatabase>(context, live.path).talarekDefaults().build()

    private suspend fun balance(): Long {
        val db = database()
        try {
            return db.balanceDao().balance(1, day)
        } finally {
            db.close()
        }
    }

    private suspend fun addAmount(minor: Long) {
        val db = database()
        try {
            db.ledgerDao().insert(TxnEntity(date = day, accountId = 1, amountMinor = minor, status = TransactionStatus.CLEARED))
        } finally {
            db.close()
        }
    }

    @Before
    fun setUp() = runBlocking {
        root.deleteRecursively()
        documents.deleteRecursively()
        root.mkdirs()
        val db = database()
        try {
            db.ledgerDao().upsert(CurrencyEntity("PLN", 2))
            db.ledgerDao().insert(AccountEntity(name = "Checking", type = "Bank", currencyCode = "PLN"))
        } finally {
            db.close()
        }
        addAmount(1000)
    }

    @After
    fun tearDown() {
        root.deleteRecursively()
        documents.deleteRecursively()
    }

    @Test
    fun backsUpAndRestores() = runBlocking {
        val backup = engine.createBackup(BackupReason.MANUAL)
        addAmount(234)
        assertThat(balance()).isEqualTo(1234)

        val result = engine.restore(backup.file.inputStream())
        assertThat(result).isInstanceOf(RestoreResult.Restored::class.java)
        assertThat(balance()).isEqualTo(1000)
        assertThat((result as RestoreResult.Restored).safetySnapshot!!.isFile).isTrue()
    }

    @Test
    fun backsUpWhileTheDatabaseIsOpen() = runBlocking {
        val db = database()
        try {
            db.ledgerDao().insert(TxnEntity(date = day, accountId = 1, amountMinor = 5, status = TransactionStatus.CLEARED))
            assertThat(engine.createBackup(BackupReason.AUTOMATIC).manifest!!.balances["1"]).isEqualTo(1005L)
        } finally {
            db.close()
        }
    }

    @Test
    fun mirrorMakesItsOwnFoldersAndRestoresFromThem() = runBlocking {
        val backup = engine.createBackup(BackupReason.MANUAL)
        val mirror = SafBackupMirror(context, tree("Documents"))

        val result = engine.mirrorBackups(mirror)
        assertThat(result.failed).isEmpty()
        assertThat(result.copied).isEqualTo(1)
        val copy = File(documents, "Documents/Talarek/Backups/${backup.file.name}")
        assertThat(copy.readBytes()).isEqualTo(backup.file.readBytes())
        assertThat(File(documents, "Documents/Talarek/Backups").list()!!.toList()).containsExactly(backup.file.name)
        assertThat(engine.mirrorBackups(mirror).copied).isEqualTo(0)

        addAmount(234)
        assertThat(engine.restore(mirror.openRead(backup.file.name))).isInstanceOf(RestoreResult.Restored::class.java)
        assertThat(balance()).isEqualTo(1000)
    }

    @Test
    fun theOldAppsFolderIsRecognized() {
        fun holdsDatabase(name: String): Uri {
            File(documents, "$name/DB").mkdirs()
            File(documents, "$name/DB/CashDroidKaC.db").writeText("x")
            return tree(name)
        }
        assertThat(LegacyFolder(context, holdsDatabase("Renamed")).isOldAppsFolder()).isTrue()
        assertThat(LegacyFolder(context, tree("Documents")).isOldAppsFolder()).isFalse()
        // These need no access: the path alone decides, so the folder itself is never touched.
        listOf("primary:Cash Droid", "primary:Cash Droid/Backups", "1234-ABCD:cash droid/DB").forEach { id ->
            val real = DocumentsContract.buildTreeDocumentUri("com.android.externalstorage.documents", id)
            assertThat(LegacyFolder(context, real).isOldAppsFolder()).isTrue()
        }
    }

    @Test
    fun aJournalBesideTheOldDatabaseIsNoticed() {
        File(documents, "Old/DB").mkdirs()
        File(documents, "Old/DB/CashDroidKaC.db").writeText("x")
        assertThat(LegacyFolder(context, tree("Old")).findDatabase()!!.hasUnfinishedWrite).isFalse()
        File(documents, "Old/DB/CashDroidKaC.db-journal").writeText("y")
        assertThat(LegacyFolder(context, tree("Old")).findDatabase()!!.hasUnfinishedWrite).isTrue()
    }

    @Test
    fun aPickedFolderNamedTalarekIsUsedAsTheRoot() {
        engine.createBackup(BackupReason.MANUAL)
        assertThat(engine.mirrorBackups(SafBackupMirror(context, tree("Talarek"))).copied).isEqualTo(1)
        assertThat(File(documents, "Talarek/Backups").list()!!.toList()).hasSize(1)
        assertThat(File(documents, "Talarek/Talarek").exists()).isFalse()
    }
}
