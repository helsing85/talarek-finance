package app.helsing85.finance.core.platform

import android.content.Context
import app.helsing85.finance.core.backup.TalarekFolders
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

sealed interface ExportResult {
    /** No folder is chosen for Talarek's files yet; the backup screen chooses it. */
    data object NoFolder : ExportResult

    data class Done(val path: String) : ExportResult

    data object Failed : ExportResult
}

/**
 * Writes report, QIF and CSV exports to `Talarek/Exports` beside the backups, under the folder the user picked for them. Never a
 * file picker: the system creates the file before Talarek could look at where it is, and it must never be the old
 * app's folder. A name already there gets a number rather than replacing the file.
 */
class ReportExports(
    private val context: Context,
    private val settings: BackupSettings,
    private val uploads: SftpUploads,
) {
    suspend fun export(fileName: String, text: String): ExportResult = export(fileName, text.toByteArray(Charsets.UTF_8))

    /**
     * Writes [bytes] as [fileName], with a number added before the extension when the name is taken, then hands it
     * to the SFTP uploads as [kind].
     */
    suspend fun export(fileName: String, bytes: ByteArray, kind: UploadKind = UploadKind.REPORT_EXPORT): ExportResult = withContext(Dispatchers.IO) {
        val folder = settings.preferences.first().mirrorFolder ?: return@withContext ExportResult.NoFolder
        try {
            if (LegacyFolder(context, folder).isOldAppsFolder()) return@withContext ExportResult.Failed
            val exports = SafBackupMirror(context, folder, TalarekFolders.EXPORTS)
            val taken = exports.list()
            val dot = fileName.lastIndexOf('.').takeIf { it > 0 } ?: fileName.length
            val stem = fileName.substring(0, dot)
            val extension = fileName.substring(dot)
            val name = generateSequence(1) { it + 1 }.map { if (it == 1) fileName else "$stem ($it)$extension" }.first { it !in taken }
            exports.openWrite(name).use { it.write(bytes) }
            uploads.exported(kind, name, bytes)
            ExportResult.Done("${TalarekFolders.ROOT}/${TalarekFolders.EXPORTS}/$name")
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            ExportResult.Failed
        }
    }
}
