package app.helsing85.finance.core.platform

import android.app.backup.BackupAgent
import android.app.backup.BackupDataInput
import android.app.backup.BackupDataOutput
import android.app.backup.FullBackupDataOutput
import android.os.ParcelFileDescriptor
import app.helsing85.finance.core.backup.BACKUP_EXTENSION
import java.io.File

/**
 * Android's own backup, to the user's Google account or to a new phone, while the user has turned it on. It takes
 * only the newest of Talarek's backups: a finished, checked file, never the live database, which could be caught in
 * the middle of a write. Restored, the file appears in Talarek's backups, to be restored from there.
 *
 * Android runs this without the rest of the app, so it reads the setting and the folder directly.
 */
class CloudBackupAgent : BackupAgent() {
    override fun onFullBackup(data: FullBackupDataOutput) {
        if (!cloudBackupOn(this)) return
        val newest = File(filesDir, "Backups").listFiles { file -> file.isFile && file.extension == BACKUP_EXTENSION }
            // By name, which starts with the time, as the backups list orders them; a restored file has a 1970 time.
            .orEmpty().maxByOrNull { it.name } ?: return
        fullBackupFile(newest, data)
    }

    // Only the full backup above is used.
    override fun onBackup(oldState: ParcelFileDescriptor?, data: BackupDataOutput?, newState: ParcelFileDescriptor?) = Unit

    override fun onRestore(data: BackupDataInput?, appVersionCode: Int, newState: ParcelFileDescriptor?) = Unit
}
