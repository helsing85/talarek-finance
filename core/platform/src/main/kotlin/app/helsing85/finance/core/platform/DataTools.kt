package app.helsing85.finance.core.platform

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.room3.Room
import app.helsing85.finance.core.backup.BackupEngine
import app.helsing85.finance.core.backup.BackupException
import app.helsing85.finance.core.backup.BackupFile
import app.helsing85.finance.core.backup.BackupReason
import app.helsing85.finance.core.backup.MirrorResult
import app.helsing85.finance.core.backup.RestoreResult
import app.helsing85.finance.core.backup.backupTimeOf
import app.helsing85.finance.core.data.DatabaseHolder
import app.helsing85.finance.core.database.TalarekDatabase
import app.helsing85.finance.core.database.createFileAndClose
import app.helsing85.finance.core.database.talarekDefaults
import app.helsing85.finance.core.importer.BackupImportRequest
import app.helsing85.finance.core.importer.ImportResult
import app.helsing85.finance.core.importer.LegacyImportRequest
import app.helsing85.finance.core.importer.importLegacyBackup
import app.helsing85.finance.core.importer.importLegacyDatabase
import java.io.File
import java.io.IOException
import java.io.InputStream
import kotlinx.coroutines.flow.first

/** What kind of file the user picked, judged by its first bytes rather than its name. */
enum class PickedFileKind { LEGACY_DATABASE, LEGACY_BACKUP, TALAREK_BACKUP, UNKNOWN }

/**
 * Every operation that imports, backs up or restores. All of them hold the database's lock, so that they cannot
 * overlap, and those that replace the file do so with the database closed.
 */
class DataTools(
    private val context: Context,
    private val files: TalarekFiles,
    private val settings: BackupSettings,
    private val holder: DatabaseHolder,
    private val uploads: SftpUploads,
) {
    private val settingsTransfer = SettingsTransfer(context)

    private val engine = BackupEngine(
        liveDatabase = files.database,
        backupDir = files.backups,
        workDir = files.work,
        appVersion = files.appVersion,
        backupPassword = settings::backupPassword,
        settings = settingsTransfer::snapshot,
    )

    /** Puts back a restored backup's settings; see [SettingsTransfer.apply]. Returns its language, or null. */
    suspend fun applySettings(text: String): LanguageChoice? = settingsTransfer.apply(text)

    fun listBackups(): List<BackupFile> = engine.listBackups().reversed()

    /** Throws [BackupException] if the backup cannot be made. */
    suspend fun backUpNow(): BackupFile =
        holder.whileInPlace { engine.createBackup(BackupReason.MANUAL) }.also { uploads.backedUp(UploadKind.MANUAL_BACKUP, it.file) }

    /**
     * For the scheduled work: does nothing while automatic backups are off, before the chosen number of days has
     * passed since the last automatic one, if the data has not changed, or if there is no database yet.
     */
    suspend fun backUpIfChanged(now: Long = System.currentTimeMillis()): BackupFile? {
        val days = settings.preferences.first().autoBackupDays
        if (days <= 0) return null
        val last = files.backups.listFiles { file -> file.isFile && file.name.contains(" ${BackupReason.AUTOMATIC.label}") }
            .orEmpty().maxOfOrNull { backupTimeOf(it.name) ?: it.lastModified() }
        // An hour's slack, so that a daily job running a little early still counts as a day.
        if (last != null && now - last < days * DAY_MILLIS - HOUR_MILLIS) return null
        return holder.whileInPlace {
            if (files.database.exists()) engine.createBackupIfChanged(BackupReason.AUTOMATIC) else null
        }?.also { uploads.backedUp(UploadKind.AUTOMATIC_BACKUP, it.file) }
    }

    /**
     * After every new backup: copies new backups to the chosen folder, each once, then applies retention if the user
     * turned it on. The chosen folder is the user's to tidy: nothing there is deleted. Null if no folder is chosen.
     */
    suspend fun mirror(): MirrorResult? {
        val preferences = settings.preferences.first()
        val folder = preferences.mirrorFolder
        val result = if (folder == null) null else holder.whileInPlace {
            val record = settings.mirrorRecord()
            val copiedBefore = when (record.folder) {
                folder.toString() -> record.names
                // Before Talarek kept a record, every backup had been copied there already, except perhaps the newest,
                // which may have been made just now.
                null -> engine.listBackups().map { it.file.name }.dropLast(1).toSet()
                else -> emptySet()
            }
            try {
                engine.mirrorBackups(SafBackupMirror(context, folder), copiedBefore)
                    .also { settings.setMirrorRecord(MirrorRecord(folder.toString(), it.mirrored)) }
            } catch (error: IOException) {
                MirrorResult(0, listOf("folder"))
            } catch (error: SecurityException) {
                // The user took back the permission, or the folder is gone.
                MirrorResult(0, listOf("folder"))
            }
        }
        if (preferences.keepBackups > 0) holder.whileInPlace { engine.applyRetention(preferences.keepBackups) }
        return result
    }

    /** A newly chosen folder gets every backup, as nothing has been copied there yet. */
    suspend fun startMirroringTo(folder: Uri) {
        settings.setMirrorRecord(MirrorRecord(folder.toString(), emptySet()))
        settings.setMirrorFolder(folder)
    }

    /** At the user's request, one backup in the app's folder. Its copy in the chosen folder stays. */
    suspend fun deleteBackup(file: File): Boolean = holder.whileInPlace { engine.deleteBackup(file) }

    /** Copies a backup where the user chose, checking the copy. */
    fun copyBackup(file: File, target: Uri) {
        context.contentResolver.openOutputStream(target, "wt")?.use { output -> file.inputStream().use { it.copyTo(output) } }
            ?: throw IOException("The place cannot be written")
        val written = context.contentResolver.openInputStream(target)?.use { it.readBytes() } ?: throw IOException("The copy cannot be read")
        if (!written.contentEquals(file.readBytes())) throw IOException("The copy differs from the backup")
    }

    suspend fun restore(open: () -> InputStream, password: CharArray?): RestoreResult =
        holder.whileClosed { engine.restore(open(), password) }

    /** The old app's database from a picked folder. Null if the folder does not hold it. */
    suspend fun importFromFolder(folder: Uri): ImportResult? {
        val source = LegacyFolder(context, folder).findDatabase() ?: return null
        return importDatabase(source.open, source.name, source.hasUnfinishedWrite)
    }

    suspend fun importDatabase(open: () -> InputStream, name: String, hasUnfinishedWrite: Boolean): ImportResult = holder.whileClosed {
        files.database.parentFile?.mkdirs()
        importLegacyDatabase(
            LegacyImportRequest(
                source = open(),
                sourceName = name,
                hasUnfinishedWrite = hasUnfinishedWrite,
                workDir = files.work,
                liveDatabase = files.database,
                snapshotDir = files.backups,
                createEmptyDatabase = ::createEmpty,
                appVersion = files.appVersion,
                backupPassword = settings::backupPassword,
            ),
        )
    }

    suspend fun importBackup(open: () -> InputStream, name: String, password: CharArray?): ImportResult = holder.whileClosed {
        files.database.parentFile?.mkdirs()
        importLegacyBackup(
            BackupImportRequest(
                source = open(),
                sourceName = name,
                password = password,
                workDir = files.work,
                liveDatabase = files.database,
                snapshotDir = files.backups,
                createEmptyDatabase = ::createEmpty,
                appVersion = files.appVersion,
                backupPassword = settings::backupPassword,
            ),
        )
    }

    private suspend fun createEmpty(file: File) {
        Room.databaseBuilder<TalarekDatabase>(context, file.path).talarekDefaults().build().createFileAndClose()
    }

    /** Judges a picked file. A Talarek backup and an encrypted old backup both have no other mark than these. */
    fun kindOf(uri: Uri): PickedFileKind {
        val start = ByteArray(16)
        val read = context.contentResolver.openInputStream(uri)?.use { it.read(start) } ?: return PickedFileKind.UNKNOWN
        val text = String(start, 0, maxOf(read, 0), Charsets.ISO_8859_1)
        return when {
            text.startsWith("SQLite format 3") -> PickedFileKind.LEGACY_DATABASE
            text.startsWith("TALAREK") || text.startsWith("PK") -> PickedFileKind.TALAREK_BACKUP
            read >= 3 && start[0] == 0x1f.toByte() && start[1] == 0x8b.toByte() -> PickedFileKind.LEGACY_BACKUP
            displayName(uri).endsWith(".cdb", ignoreCase = true) -> PickedFileKind.LEGACY_BACKUP
            else -> PickedFileKind.UNKNOWN
        }
    }

    fun displayName(uri: Uri): String =
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        } ?: "file"

    fun openPicked(uri: Uri): InputStream =
        context.contentResolver.openInputStream(uri) ?: throw IOException("The file cannot be opened")
}

private const val HOUR_MILLIS = 60 * 60 * 1000L
private const val DAY_MILLIS = 24 * HOUR_MILLIS
