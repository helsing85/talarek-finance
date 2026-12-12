package app.helsing85.finance.core.platform

import android.content.Context
import android.net.Uri
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking

internal val Context.backupStore by preferencesDataStore(name = "backup_settings")

/** For Android's backup agent, which runs without the rest of the app. */
internal fun cloudBackupOn(context: Context): Boolean = runBlocking {
    context.backupStore.data.first()[androidx.datastore.preferences.core.booleanPreferencesKey("cloud_backup")] ?: false
}

data class BackupPreferences(
    val mirrorFolder: Uri?,
    val encryptionOn: Boolean,
    /** Days between automatic backups; 0 for none. Daily at first. */
    val autoBackupDays: Int = 1,
    /** Android's own backup to the user's Google account takes the newest backup. Off at first. */
    val cloudBackup: Boolean = false,
    /** How many backups of each kind stay in the app's folder; 0, the start, keeps all. */
    val keepBackups: Int = 0,
    /** The days last chosen between automatic backups, kept while they are off so that turning them on brings it back. */
    val autoBackupEvery: Int = 1,
)

/** Which backups went to which mirror folder, so that each goes once. */
data class MirrorRecord(val folder: String?, val names: Set<String>)

/** The user's backup choices. Encryption is off until the user turns it on and gives a password. */
class BackupSettings(private val context: Context) {
    private val box = SecretBox("talarek-backup-password")

    val preferences: Flow<BackupPreferences> = context.backupStore.data.map { stored ->
        BackupPreferences(
            stored[MIRROR_FOLDER]?.let(Uri::parse),
            stored[SEALED_PASSWORD] != null,
            stored[AUTO_BACKUP_DAYS] ?: 1,
            stored[CLOUD_BACKUP] ?: false,
            stored[KEEP_BACKUPS] ?: 0,
            stored[AUTO_BACKUP_EVERY] ?: (stored[AUTO_BACKUP_DAYS] ?: 1).takeIf { it > 0 } ?: 1,
        )
    }

    suspend fun setKeepBackups(count: Int) {
        context.backupStore.edit { it[KEEP_BACKUPS] = count.coerceAtLeast(0) }
    }

    suspend fun mirrorRecord(): MirrorRecord = context.backupStore.data.first().let { MirrorRecord(it[MIRRORED_TO], it[MIRRORED].orEmpty()) }

    suspend fun setMirrorRecord(record: MirrorRecord) {
        context.backupStore.edit {
            if (record.folder == null) it.remove(MIRRORED_TO) else it[MIRRORED_TO] = record.folder
            it[MIRRORED] = record.names
        }
    }

    suspend fun setMirrorFolder(folder: Uri?) {
        context.backupStore.edit { if (folder == null) it.remove(MIRROR_FOLDER) else it[MIRROR_FOLDER] = folder.toString() }
    }

    /** Turns automatic backups on, every so many days as last chosen, or off, keeping that choice. */
    suspend fun setAutoBackup(on: Boolean) {
        context.backupStore.edit { stored ->
            val every = stored[AUTO_BACKUP_EVERY] ?: (stored[AUTO_BACKUP_DAYS] ?: 1).takeIf { it > 0 } ?: 1
            stored[AUTO_BACKUP_EVERY] = every
            stored[AUTO_BACKUP_DAYS] = if (on) every else 0
        }
    }

    /** The days between automatic backups, 1 to [MAX_AUTO_BACKUP_DAYS]; taken at once while they are on. */
    suspend fun setAutoBackupEvery(days: Int) {
        val every = days.coerceIn(1, MAX_AUTO_BACKUP_DAYS)
        context.backupStore.edit { stored ->
            stored[AUTO_BACKUP_EVERY] = every
            if ((stored[AUTO_BACKUP_DAYS] ?: 1) > 0) stored[AUTO_BACKUP_DAYS] = every
        }
    }

    suspend fun setCloudBackup(on: Boolean) {
        context.backupStore.edit { it[CLOUD_BACKUP] = on }
    }

    /** A password turns encryption on for new backups, and null turns it off. Existing backups stay as they are. */
    suspend fun setBackupPassword(password: CharArray?) {
        context.backupStore.edit { if (password == null) it.remove(SEALED_PASSWORD) else it[SEALED_PASSWORD] = box.seal(password) }
    }

    /** Blocking, because the backup engine asks for it from its own background work. */
    fun backupPassword(): CharArray? = runBlocking {
        context.backupStore.data.first()[SEALED_PASSWORD]?.let(box::open)
    }

    companion object {
        const val MAX_AUTO_BACKUP_DAYS = 30

        private val AUTO_BACKUP_DAYS = androidx.datastore.preferences.core.intPreferencesKey("auto_backup_days")
        private val AUTO_BACKUP_EVERY = androidx.datastore.preferences.core.intPreferencesKey("auto_backup_every")
        private val CLOUD_BACKUP = androidx.datastore.preferences.core.booleanPreferencesKey("cloud_backup")
        private val KEEP_BACKUPS = androidx.datastore.preferences.core.intPreferencesKey("keep_backups")
        private val MIRRORED_TO = stringPreferencesKey("mirrored_to")
        private val MIRRORED = androidx.datastore.preferences.core.stringSetPreferencesKey("mirrored")

        /** What retention offers: 0 keeps every backup. */
        val KEEP_CHOICES = listOf(0, 3, 5, 7, 10, 14, 20, 30)
        private val MIRROR_FOLDER = stringPreferencesKey("mirror_folder")
        private val SEALED_PASSWORD = stringPreferencesKey("sealed_password")
    }
}
