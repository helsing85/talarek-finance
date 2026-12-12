package app.helsing85.finance.core.platform

import android.content.Context
import android.net.Uri
import app.helsing85.finance.core.backup.BackupEngine
import app.helsing85.finance.core.backup.BackupReason
import app.helsing85.finance.core.data.DatabaseHolder
import app.helsing85.finance.core.data.FileImportOptions
import app.helsing85.finance.core.data.FileImportResult
import app.helsing85.finance.core.data.exportAccounts
import app.helsing85.finance.core.data.transactionSpan
import app.helsing85.finance.core.data.importFileSafely
import app.helsing85.finance.core.domain.interchange.CsvFormat
import app.helsing85.finance.core.domain.interchange.FileContents
import app.helsing85.finance.core.domain.interchange.QifFormat
import app.helsing85.finance.core.domain.interchange.QifOptions
import app.helsing85.finance.core.domain.interchange.ReadResult
import app.helsing85.finance.core.domain.report.DateRange
import java.io.IOException
import java.nio.charset.Charset
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class FileFormat(val extension: String) { QIF(".qif"), CSV(".csv") }

/** The encodings the old app offered. */
enum class FileEncoding(val charsetName: String, val label: String) {
    UTF8("UTF-8", "UTF-8"),
    CP1250("windows-1250", "Windows-1250"),
    CP1252("windows-1252", "Windows-1252"),
    ;

    val charset: Charset get() = Charset.forName(charsetName)
}

data class ExportRequest(
    val format: FileFormat,
    val range: DateRange,
    /** Empty means all. */
    val accounts: Set<Long>,
    val qif: QifOptions,
    val encoding: FileEncoding,
    val fileName: String,
)

/** QIF and CSV files: reading a picked one, importing it after a snapshot, and exporting to `Talarek/Exports`. */
class FileExchange(
    private val context: Context,
    private val files: TalarekFiles,
    private val settings: BackupSettings,
    private val holder: DatabaseHolder,
    private val exports: ReportExports,
) {
    private val engine = BackupEngine(files.database, files.backups, files.work, files.appVersion, backupPassword = settings::backupPassword)

    /** Reads a picked file; a name ending in `.qif` is QIF and anything else CSV, as in the old app. */
    suspend fun read(uri: Uri, name: String, encoding: FileEncoding, usDates: Boolean, today: LocalDate): ReadResult = withContext(Dispatchers.IO) {
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: throw IOException("The file cannot be opened")
        val text = String(bytes, encoding.charset)
        if (name.endsWith(".qif", ignoreCase = true)) QifFormat.read(text, usDates, today) else CsvFormat.read(text, usDates, today)
    }

    /** Takes a snapshot, then adds [contents] in one write or not at all. */
    suspend fun import(contents: FileContents, options: FileImportOptions): FileImportResult = holder.withDatabase { db ->
        engine.createBackup(BackupReason.BEFORE_IMPORT)
        db.importFileSafely(contents, options)
    }

    /** From the first transaction's day to the last's; null when there are none. */
    suspend fun transactionSpan(): DateRange? = holder.withDatabase { it.transactionSpan() }

    suspend fun export(request: ExportRequest): ExportResult {
        val accounts = holder.withDatabase { it.exportAccounts(request.range, request.accounts) }
        val text = when (request.format) {
            FileFormat.QIF -> QifFormat.write(accounts, request.qif)
            FileFormat.CSV -> CsvFormat.write(accounts.flatMap { it.transactions })
        }
        val name = request.fileName.trim().let { if (it.endsWith(request.format.extension, ignoreCase = true)) it else it + request.format.extension }
        return exports.export(name, text.toByteArray(request.encoding.charset), UploadKind.EXPORT)
    }
}
