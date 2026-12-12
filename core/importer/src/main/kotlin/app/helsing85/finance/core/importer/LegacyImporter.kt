package app.helsing85.finance.core.importer

import app.helsing85.finance.core.database.sql.*
import androidx.sqlite.SQLiteException
import app.helsing85.finance.core.backup.BackupEngine
import app.helsing85.finance.core.backup.BackupReason
import app.helsing85.finance.core.backup.sidecarsOf
import app.helsing85.finance.core.backup.swapInto
import java.io.File
import java.io.InputStream
import java.security.DigestInputStream
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException

class LegacyImportRequest(
    /** The old `CashDroidKaC.db`. It is only ever read, and only into a private copy. */
    val source: InputStream,
    val sourceName: String,
    /** True if a non-empty `-journal` or `-wal` lay beside the source, which means its last write did not finish. */
    val hasUnfinishedWrite: Boolean,
    /** Private scratch space on the same filesystem as [liveDatabase], so that the final rename is atomic. */
    val workDir: File,
    /** The new app's database. It must be closed for the whole import. */
    val liveDatabase: File,
    val snapshotDir: File,
    /** Creates an empty database with the current schema at the given path, and closes it. */
    val createEmptyDatabase: suspend (File) -> Unit,
    val now: Instant = Instant.now(),
    /** Written into the snapshot of the database this import replaces. */
    val appVersion: String = "unknown",
    /** If it gives a password, the snapshot of the replaced database is encrypted with it. */
    val backupPassword: () -> CharArray? = { null },
)

/**
 * Imports the old app's raw database. The current database is replaced only if every check passes, and a snapshot of
 * it is taken first. On any problem the result is [ImportResult.Refused] and the current database is untouched.
 */
suspend fun importLegacyDatabase(request: LegacyImportRequest): ImportResult =
    runImport(request, afterCopy = {})

/** [afterCopy] lets a test damage the new database, to prove that verification stops the swap. */
internal suspend fun runImport(request: LegacyImportRequest, afterCopy: (File) -> Unit): ImportResult {
    val destination = ImportDestination(request.workDir, request.liveDatabase, request.snapshotDir, request.createEmptyDatabase, request.now, request.appVersion, request.backupPassword)
    return guardedImport(destination, request.source, afterCopy) { sourceCopy, newDatabase, size, sha256 ->
        if (request.hasUnfinishedWrite) {
            refuse(RefusalReason.UNFINISHED_WRITE, "A journal lies beside the source: close the old app and try again")
        }
        sourceCopy.withConnection(::openImmutable) { legacy ->
            checkLegacyDatabase(legacy)
            request.createEmptyDatabase(newDatabase)
            newDatabase.withConnection(::openReadWrite) { target ->
                copyLegacyData(legacy, target, listOf(request.now.toString(), request.sourceName, size, sha256))
                target.queryText("PRAGMA wal_checkpoint(TRUNCATE)")
            }
        }
        afterCopy(newDatabase)

        // A fresh connection to each file, so the check sees what actually reached the disk.
        val today = request.now.atZone(ZoneOffset.UTC).toLocalDate()
        sourceCopy.withConnection(::openImmutable) { legacy ->
            newDatabase.withConnection(::openReadOnly) { target -> verifyImport(legacy, target, today) }
        }
    }
}

internal class ImportDestination(
    val workDir: File,
    val liveDatabase: File,
    val snapshotDir: File,
    val createEmptyDatabase: suspend (File) -> Unit,
    val now: Instant,
    val appVersion: String,
    val backupPassword: () -> CharArray?,
)

/**
 * What every import shares: a private copy of the source with its hash, then [build], then the gate. [build] fills the
 * new database and returns the check of it. Only a clean check leads to a snapshot and the swap. Temporary files always go.
 */
internal suspend fun guardedImport(
    destination: ImportDestination,
    source: InputStream,
    afterCopy: (File) -> Unit,
    build: suspend (sourceCopy: File, newDatabase: File, size: Long, sha256: String) -> VerificationReport,
): ImportResult {
    val id = UUID.randomUUID()
    val sourceCopy = File(destination.workDir, "source-$id")
    val newDatabase = File(destination.workDir, "import-$id.db")
    try {
        destination.workDir.mkdirs()
        val digest = MessageDigest.getInstance("SHA-256")
        val size = DigestInputStream(source, digest).use { input ->
            sourceCopy.outputStream().use { output -> input.copyTo(output) }
        }
        val sha256 = digest.digest().joinToString("") { "%02x".format(it) }

        val report = build(sourceCopy, newDatabase, size, sha256)
        if (!report.matches) {
            throw ImportRefusedException(
                RefusalReason.VERIFICATION_FAILED,
                "${report.mismatches.size} differences between the source and the import",
                report,
            )
        }

        val snapshot = destination.liveDatabase.takeIf { it.exists() }?.let {
            BackupEngine(destination.liveDatabase, destination.snapshotDir, destination.workDir, destination.appVersion, { destination.now }, backupPassword = destination.backupPassword)
                .createBackup(BackupReason.BEFORE_IMPORT).file
        }
        swapInto(newDatabase, destination.liveDatabase)
        return ImportResult.Imported(report, sha256, size, snapshot)
    } catch (refusal: ImportRefusedException) {
        return ImportResult.Refused(refusal.reason, refusal.detail, refusal.report)
    } catch (error: SQLiteException) {
        // SQLite's messages name only tables, columns and constraints, not the values.
        return ImportResult.Refused(RefusalReason.INVALID_DATA, error.message ?: "SQLite refused the data")
    } catch (error: java.io.IOException) {
        return ImportResult.Refused(RefusalReason.COULD_NOT_WRITE, error.message ?: "Could not write a file")
    } catch (error: CancellationException) {
        throw error
    } catch (error: RuntimeException) {
        // Only the type: the message of an unexpected error could quote the data.
        return ImportResult.Refused(RefusalReason.INVALID_DATA, "Unexpected ${error::class.simpleName}")
    } finally {
        (listOf(sourceCopy, newDatabase) + sidecarsOf(sourceCopy) + sidecarsOf(newDatabase)).forEach { it.delete() }
    }
}
