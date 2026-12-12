package app.helsing85.finance.core.importer

import app.helsing85.finance.core.database.sql.*
import java.io.File
import java.io.InputStream
import java.time.Instant
import java.time.ZoneOffset

class BackupImportRequest(
    /** A `.cdb` backup. It is only ever read, and only into a private copy. */
    val source: InputStream,
    val sourceName: String,
    /** Null if the user gave none: an encrypted backup is then refused with [RefusalReason.NEEDS_PASSWORD]. */
    val password: CharArray?,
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
 * Imports a `.cdb` backup, plain or encrypted, through the same gate as the raw importer: the current database is
 * replaced only if every check passes, with a snapshot first. A backup lacks some of what the raw database holds;
 * it imports what the backup has. The decrypted data stays in memory and is never written out as a file.
 */
suspend fun importLegacyBackup(request: BackupImportRequest): ImportResult = runBackupImport(request, afterCopy = {})

/** [afterCopy] lets a test damage the new database, to prove that verification stops the swap. */
internal suspend fun runBackupImport(request: BackupImportRequest, afterCopy: (File) -> Unit): ImportResult {
    val destination = ImportDestination(request.workDir, request.liveDatabase, request.snapshotDir, request.createEmptyDatabase, request.now, request.appVersion, request.backupPassword)
    return guardedImport(destination, request.source, afterCopy) { sourceCopy, newDatabase, size, sha256 ->
        val xml = openBackup(sourceCopy.readBytes(), request.password)
        val backup = BackupParser().also { parseBackupXml(xml, it) }.backup
        val tables = planBackupTables(backup)
        request.createEmptyDatabase(newDatabase)
        newDatabase.withConnection(::openReadWrite) { target ->
            writePlannedTables(target, tables, listOf(request.now.toString(), request.sourceName, size, sha256))
            target.queryText("PRAGMA wal_checkpoint(TRUNCATE)")
        }
        afterCopy(newDatabase)

        val today = request.now.atZone(ZoneOffset.UTC).toLocalDate()
        newDatabase.withConnection(::openReadOnly) { target -> verifyBackupImport(xml, tables, target, today) }
    }
}
