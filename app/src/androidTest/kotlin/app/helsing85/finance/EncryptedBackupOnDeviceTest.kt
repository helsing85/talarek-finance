package app.helsing85.finance

import androidx.room3.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.helsing85.finance.core.backup.BackupEngine
import app.helsing85.finance.core.backup.BackupProblem
import app.helsing85.finance.core.backup.BackupReason
import app.helsing85.finance.core.backup.RestoreResult
import app.helsing85.finance.core.database.CurrencyEntity
import app.helsing85.finance.core.database.TalarekDatabase
import app.helsing85.finance.core.database.talarekDefaults
import com.google.common.truth.Truth.assertThat
import java.io.File
import java.time.Instant
import java.time.ZoneId
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EncryptedBackupOnDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val root = File(context.noBackupFilesDir, "encrypted-backup-test")
    private val live = File(root, "talarek.db")
    private var password: CharArray? = "zażółć".toCharArray()

    @Before
    fun setUp() = runBlocking {
        root.deleteRecursively()
        root.mkdirs()
        val db = Room.databaseBuilder<TalarekDatabase>(context, live.path).talarekDefaults().build()
        try {
            db.ledgerDao().upsert(CurrencyEntity("PLN", 2))
        } finally {
            db.close()
        }
    }

    @After
    fun tearDown() {
        root.deleteRecursively()
    }

    private fun engine(iterations: Int = 1000) = BackupEngine(
        live, File(root, "Backups"), File(root, "work"), "test", Instant::now, ZoneId.systemDefault(), 1, { password }, iterations,
    )

    /** A backup made on one device must open on another, so Android must derive the same key as the JVM does. */
    @Test
    fun derivesTheSameKeyAsTheJvm() {
        val spec = PBEKeySpec("zażółć".toCharArray(), ByteArray(16) { it.toByte() }, 1000, 256)
        val key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        assertThat(key.joinToString("") { "%02x".format(it) }).isEqualTo(EXPECTED_KEY)
    }

    @Test
    fun encryptsAndRestores() {
        val backup = engine().createBackup(BackupReason.MANUAL)
        assertThat(backup.isEncrypted).isTrue()
        assertThat(engine().restore(backup.file.inputStream())).isInstanceOf(RestoreResult.Restored::class.java)
        val wrong = engine().restore(backup.file.inputStream(), "wrong".toCharArray()) as RestoreResult.Refused
        assertThat(wrong.problem).isEqualTo(BackupProblem.WRONG_PASSWORD_OR_DAMAGED)
    }

    /** Reports how long the real iteration count takes here, since a phone must not be left waiting for long. */
    @Test
    fun theRealKeyStrengthIsBearable() {
        val started = System.nanoTime()
        val backup = engine(iterations = 600_000).createBackup(BackupReason.MANUAL)
        val millis = (System.nanoTime() - started) / 1_000_000
        println("Encrypted backup at full strength: $millis ms")
        android.util.Log.i("TalarekTest", "Encrypted backup at full strength: $millis ms")
        assertThat(backup.isEncrypted).isTrue()
        assertThat(millis).isLessThan(60_000)
    }
}
private const val EXPECTED_KEY = "92c9c7cb8f148f71087e527dfd8e6867b73bde635a3d04645cf5f3e77b426349"
