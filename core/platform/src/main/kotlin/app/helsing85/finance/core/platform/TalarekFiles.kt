package app.helsing85.finance.core.platform

import android.content.Context
import app.helsing85.finance.core.backup.BACKUP_EXTENSION
import java.io.File

/** Where the app keeps its own files, all in private storage. The user's mirror folder is chosen separately. */
class TalarekFiles(private val context: Context) {
    val database: File get() = context.getDatabasePath(DATABASE_NAME)

    val backups: File get() = File(context.filesDir, "Backups")

    /** How many backups the app holds. Reads only the folder, not the files. */
    fun backupCount(): Int = backups.listFiles { file -> file.isFile && file.extension == BACKUP_EXTENSION }.orEmpty().size

    /** Scratch space beside the database, so that the final rename of an import or restore is atomic. */
    val work: File get() = File(database.parentFile, "work")

    val appVersion: String
        get() = context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "unknown"

    companion object {
        const val DATABASE_NAME = "talarek.db"
    }
}
