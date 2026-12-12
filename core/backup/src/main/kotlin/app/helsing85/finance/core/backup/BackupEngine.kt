package app.helsing85.finance.core.backup

import androidx.sqlite.SQLiteException
import app.helsing85.finance.core.database.TALAREK_SCHEMA_VERSION
import app.helsing85.finance.core.database.sql.openImmutable
import app.helsing85.finance.core.database.sql.openReadWrite
import app.helsing85.finance.core.database.sql.queryLong
import app.helsing85.finance.core.database.sql.queryText
import app.helsing85.finance.core.database.sql.withConnection
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** Why a backup could not be made or read. Details hold only counts and table names, never names, payees or memos. */
enum class BackupProblem {
    NOT_A_BACKUP,
    DAMAGED,
    NEWER_THAN_THIS_APP,
    DOES_NOT_MATCH_ITS_MANIFEST,
    NEEDS_PASSWORD,
    WRONG_PASSWORD_OR_DAMAGED,
    COULD_NOT_WRITE,
}

class BackupException(val problem: BackupProblem, detail: String, cause: Throwable? = null) :
    IOException("$problem: $detail", cause)

/** A backup file. Its [manifest] is null if the file cannot be read or is encrypted; see [BackupEngine.unlockManifest]. */
class BackupFile(val file: File, val manifest: BackupManifest?, val isEncrypted: Boolean)

sealed interface RestoreResult {
    /**
     * [safetySnapshot] holds the database that was replaced, or is null if there was none. [settings] is the
     * backup's settings as the app wrote them, or null for a backup without any.
     */
    data class Restored(val manifest: BackupManifest, val safetySnapshot: File?, val settings: String? = null) : RestoreResult

    /** Nothing changed: the current database is exactly as it was. */
    data class Refused(val problem: BackupProblem, val detail: String) : RestoreResult
}

private const val FORMAT = 1
private const val MANIFEST_ENTRY = "manifest.json"
private const val DATABASE_ENTRY = "talarek.db"

/** The app's settings, as text the app writes and reads; no secrets. Readers that do not know it skip it. */
private const val SETTINGS_ENTRY = "settings.json"
private const val MAX_SETTINGS_BYTES = 1 shl 20
const val BACKUP_EXTENSION = "talarek"

private val json = Json { prettyPrint = true }
private val FILE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss-SSS")

/**
 * Makes, checks and restores Talarek's own backups: a ZIP of a `VACUUM INTO` copy of the database and a manifest.
 * A backup appears under its final name only after it has been read back and checked.
 * Backups are deleted only by the user: one by one, or by the retention the user turns on ([backupsBeyond]).
 */
class BackupEngine(
    private val liveDatabase: File,
    private val backupDir: File,
    /** Private scratch space on the same filesystem as [liveDatabase], so that a restore's rename is atomic. */
    private val workDir: File,
    private val appVersion: String,
    private val now: () -> Instant = Instant::now,
    private val zone: ZoneId = ZoneId.systemDefault(),
    private val currentSchemaVersion: Int = TALAREK_SCHEMA_VERSION,
    /** Asked each time: if it gives a password, new backups are encrypted with it. By default they are not. */
    private val backupPassword: () -> CharArray? = { null },
    private val keyIterations: Int = BackupEncryption.DEFAULT_ITERATIONS,
    /** Asked for each backup: the settings to store beside the database, or null for none. */
    private val settings: () -> String? = { null },
) {
    /** Works while the app has the database open: it copies one consistent moment, including what is still in the WAL. */
    @Throws(BackupException::class)
    fun createBackup(reason: BackupReason): BackupFile = writeBackup(reason, skipIfUnchanged = false)!!

    /** Like [createBackup], but returns null if the data is the same as in the newest backup. */
    @Throws(BackupException::class)
    fun createBackupIfChanged(reason: BackupReason): BackupFile? = writeBackup(reason, skipIfUnchanged = true)

    private fun writeBackup(reason: BackupReason, skipIfUnchanged: Boolean): BackupFile? {
        val id = UUID.randomUUID()
        val copy = File(workDir, "backup-$id.db")
        val partial = File(backupDir, "$id.$BACKUP_EXTENSION.part")
        try {
            workDir.mkdirs()
            if (!backupDir.isDirectory && !backupDir.mkdirs()) problem(BackupProblem.COULD_NOT_WRITE, "Could not create the backup folder")
            liveDatabase.withConnection(::openReadWrite) { live ->
                live.prepare("VACUUM INTO ?").use { statement ->
                    statement.bindText(1, copy.path)
                    statement.step()
                }
            }
            val manifest = describe(copy, reason)
            if (skipIfUnchanged && newestManifest()?.dataSha256 == manifest.dataSha256) return null

            ZipOutputStream(partial.outputStream().buffered()).use { zip ->
                zip.setLevel(Deflater.BEST_COMPRESSION)
                zip.putNextEntry(ZipEntry(MANIFEST_ENTRY))
                zip.write(json.encodeToString(BackupManifest.serializer(), manifest).toByteArray(Charsets.UTF_8))
                zip.closeEntry()
                zip.putNextEntry(ZipEntry(DATABASE_ENTRY))
                copy.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
                settings()?.let { text ->
                    zip.putNextEntry(ZipEntry(SETTINGS_ENTRY))
                    zip.write(text.toByteArray(Charsets.UTF_8))
                    zip.closeEntry()
                }
            }
            val password = backupPassword()
            if (password != null) partial.writeBytes(BackupEncryption.encrypt(partial.readBytes(), password, keyIterations))
            // Read back what reached the disk, by the same check a restore uses.
            checkBackupFile(partial, password)

            val target = uniqueBackupFile(reason)
            Files.move(partial.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
            return BackupFile(target, manifest, password != null)
        } catch (error: BackupException) {
            throw error
        } catch (error: IOException) {
            throw BackupException(BackupProblem.COULD_NOT_WRITE, "Could not write the backup", error)
        } catch (error: SQLiteException) {
            // A missing database or a full disk. SQLite's messages name no values.
            throw BackupException(BackupProblem.COULD_NOT_WRITE, error.message ?: "SQLite could not copy the database", error)
        } finally {
            copy.delete()
            sidecarsOf(copy).forEach(File::delete)
            partial.delete()
        }
    }

    /** The newest backup's manifest, or null if it cannot be read, in which case a new backup is the safe choice. */
    private fun newestManifest(): BackupManifest? {
        val newest = backupDir.listFiles { file -> file.isFile && file.extension == BACKUP_EXTENSION }.orEmpty().maxByOrNull { it.name }
        return newest?.let { unlockManifest(it, backupPassword()) }
    }

    /**
     * Oldest first. A file that cannot be read is still listed, so that it stays visible to the user. An encrypted
     * file's manifest is left locked, because deriving each key takes seconds on a phone.
     */
    fun listBackups(): List<BackupFile> =
        backupDir.listFiles { file -> file.isFile && file.extension == BACKUP_EXTENSION }.orEmpty()
            .sortedBy { it.name }
            .map { file ->
                val encrypted = runCatching { isEncryptedFile(file) }.getOrDefault(false)
                BackupFile(file, if (encrypted) null else runCatching { readManifest(file, null) }.getOrNull(), encrypted)
            }

    /** Reads an encrypted backup's manifest, which takes seconds. Returns null if [password] does not open it. */
    fun unlockManifest(backup: File, password: CharArray?): BackupManifest? =
        runCatching { readManifest(backup, password) }.getOrNull()

    /**
     * Replaces the current database with a backup, after checking the backup in full and taking a snapshot of the
     * current database. The database must be closed. On any problem, nothing changes. An encrypted backup uses
     * [password], or else the current backup password.
     */
    fun restore(source: InputStream, password: CharArray? = null): RestoreResult {
        val id = UUID.randomUUID()
        val sourceCopy = File(workDir, "restore-$id.$BACKUP_EXTENSION")
        val database = File(workDir, "restore-$id.db")
        return try {
            workDir.mkdirs()
            source.use { input -> sourceCopy.outputStream().use { input.copyTo(it) } }
            var settings: String? = null
            val manifest = checkBackupFile(sourceCopy, password ?: backupPassword(), database) { settings = it }
            val snapshot = if (liveDatabase.exists()) createBackup(BackupReason.BEFORE_RESTORE).file else null
            swapInto(database, liveDatabase)
            RestoreResult.Restored(manifest, snapshot, settings)
        } catch (error: BackupException) {
            RestoreResult.Refused(error.problem, error.message.orEmpty())
        } catch (error: IOException) {
            RestoreResult.Refused(BackupProblem.COULD_NOT_WRITE, "Could not write a file")
        } finally {
            sourceCopy.delete()
            database.delete()
            sidecarsOf(database).forEach(File::delete)
        }
    }

    /** Call before opening the database with Room: takes the snapshot a migration requires, if one is coming. */
    @Throws(BackupException::class)
    fun snapshotBeforeMigration(): BackupFile? {
        if (!liveDatabase.exists()) return null
        val version = try {
            liveDatabase.withConnection(::openReadWrite) { it.queryLong("PRAGMA user_version") }
        } catch (error: Exception) {
            throw BackupException(BackupProblem.DAMAGED, "The current database cannot be read", error)
        }
        return if (version in 1 until currentSchemaVersion) createBackup(BackupReason.BEFORE_MIGRATION) else null
    }

    /**
     * Copies to [mirror] every backup it lacks, checking each copy, except those in [copiedBefore]: a backup goes there
     * once, and one the user deleted there stays deleted. It never deletes a finished backup there.
     */
    fun mirrorBackups(mirror: BackupMirror, copiedBefore: Set<String> = emptySet()): MirrorResult {
        val present = mirror.list()
        var copied = 0
        val failed = mutableListOf<String>()
        val names = listBackups().map { it.file.name }
        names.filter { it !in present && it !in copiedBefore }.forEach { name ->
            try {
                copyToMirror(File(backupDir, name), mirror)
                copied++
            } catch (error: IOException) {
                failed += name
            }
        }
        return MirrorResult(copied, failed, names.filter { it !in failed }.toSet())
    }

    /**
     * Deletes one finished backup in this app's folder, at the user's request. Refuses anything else, so that a
     * stray path cannot reach other files. Returns whether it is gone.
     */
    fun deleteBackup(file: File): Boolean {
        val inFolder = file.parentFile?.canonicalFile == backupDir.canonicalFile && file.extension == BACKUP_EXTENSION
        require(inFolder) { "Not one of Talarek's backups" }
        return file.delete() || !file.exists()
    }

    /** Deletes what [backupsBeyond] picks for keeping [keep] of each kind. Returns the names deleted. */
    fun applyRetention(keep: Int): List<String> {
        val doomed = backupsBeyond(listBackups().map { it.file.name }, keep)
        return doomed.filter { deleteBackup(File(backupDir, it)) }
    }

    private fun copyToMirror(file: File, mirror: BackupMirror) {
        val partial = "${file.name}.part"
        try {
            mirror.openWrite(partial).use { output -> file.inputStream().use { it.copyTo(output) } }
            val written = mirror.openRead(partial).use(::sha256)
            if (written != file.inputStream().use(::sha256)) throw IOException("The copy differs from the backup")
            mirror.rename(partial, file.name)
        } catch (error: IOException) {
            runCatching { mirror.delete(partial) }
            throw error
        }
    }

    private fun uniqueBackupFile(reason: BackupReason): File {
        val time = FILE_TIME.format(now().atZone(zone))
        return generateSequence(0) { it + 1 }
            .map { number ->
                val suffix = if (number == 0) "" else " $number"
                File(backupDir, "Talarek Backup $time ${reason.label}$suffix.$BACKUP_EXTENSION")
            }
            .first { !it.exists() }
    }

    private fun describe(database: File, reason: BackupReason): BackupManifest =
        database.withConnection(::openImmutable) { connection ->
            if (connection.queryText("PRAGMA integrity_check") != "ok") problem(BackupProblem.DAMAGED, "The copy failed its integrity check")
            if (connection.queryLong("SELECT COUNT(*) FROM pragma_foreign_key_check") > 0) problem(BackupProblem.DAMAGED, "The copy has broken references")
            BackupManifest(
                format = FORMAT,
                schemaVersion = connection.queryLong("PRAGMA user_version").toInt(),
                appVersion = appVersion,
                createdAt = now().toString(),
                reason = reason,
                fileSha256 = database.inputStream().use(::sha256),
                dataSha256 = connection.dataDigest(),
                rowCounts = connection.rowCounts(),
                balances = connection.allTimeBalances(),
            )
        }

    /** Checks everything a restore relies on. Extracts the database to [keepDatabaseAt], or to a temporary file. */
    private fun checkBackupFile(
        file: File,
        password: CharArray?,
        keepDatabaseAt: File? = null,
        onSettings: (String) -> Unit = {},
    ): BackupManifest {
        val database = keepDatabaseAt ?: File(workDir, "check-${UUID.randomUUID()}.db")
        try {
            val manifest = readBackup(file, password, database, onSettings)
            if (manifest.format > FORMAT) problem(BackupProblem.NEWER_THAN_THIS_APP, "Format ${manifest.format}")
            if (manifest.schemaVersion > currentSchemaVersion) problem(BackupProblem.NEWER_THAN_THIS_APP, "Schema ${manifest.schemaVersion}")
            if (database.inputStream().use(::sha256) != manifest.fileSha256) problem(BackupProblem.DOES_NOT_MATCH_ITS_MANIFEST, "The file's hash differs")
            try {
                database.withConnection(::openImmutable) { connection ->
                    if (connection.queryText("PRAGMA integrity_check") != "ok") problem(BackupProblem.DAMAGED, "It failed its integrity check")
                    if (connection.queryLong("SELECT COUNT(*) FROM pragma_foreign_key_check") > 0) problem(BackupProblem.DAMAGED, "It has broken references")
                    if (connection.queryLong("PRAGMA user_version").toInt() != manifest.schemaVersion) problem(BackupProblem.DOES_NOT_MATCH_ITS_MANIFEST, "The schema version differs")
                    if (connection.dataDigest() != manifest.dataSha256) problem(BackupProblem.DOES_NOT_MATCH_ITS_MANIFEST, "The data differs")
                    if (connection.rowCounts() != manifest.rowCounts) problem(BackupProblem.DOES_NOT_MATCH_ITS_MANIFEST, "The row counts differ")
                    if (connection.allTimeBalances() != manifest.balances) problem(BackupProblem.DOES_NOT_MATCH_ITS_MANIFEST, "The balances differ")
                }
            } catch (error: BackupException) {
                throw error
            } catch (error: RuntimeException) {
                throw BackupException(BackupProblem.DAMAGED, "SQLite cannot read it", error)
            }
            return manifest
        } finally {
            if (keepDatabaseAt == null) database.delete()
        }
    }
}

/** [mirrored] names every backup now known to be in the mirror: copied now or before, or already there. */
class MirrorResult(val copied: Int, val failed: List<String>, val mirrored: Set<String> = emptySet())

/** The kinds of backup that retention counts apart: the user's own, the automatic ones, and safety snapshots. */
enum class BackupKind { MANUAL, AUTOMATIC, SNAPSHOT }

/** A backup's kind, from the reason that ends its name; null for a name Talarek did not give. */
fun backupKindOf(name: String): BackupKind? {
    if (!name.startsWith("Talarek Backup ") || !name.endsWith(".$BACKUP_EXTENSION")) return null
    // "Talarek Backup <time> <reason>[ <number>].talarek"
    val rest = name.removePrefix("Talarek Backup ").removeSuffix(".$BACKUP_EXTENSION").substringAfter(' ', "")
    val reason = BackupReason.entries.firstOrNull { rest == it.label || rest.startsWith(it.label + " ") } ?: return null
    return when (reason) {
        BackupReason.MANUAL -> BackupKind.MANUAL
        BackupReason.AUTOMATIC -> BackupKind.AUTOMATIC
        else -> BackupKind.SNAPSHOT
    }
}

/**
 * When a backup was made, from the local time in its name, in milliseconds; null for a name Talarek did not give.
 * Used instead of the file's time, which Android sets to 1970 on a file it restores.
 */
fun backupTimeOf(name: String, zone: ZoneId = ZoneId.systemDefault()): Long? {
    if (backupKindOf(name) == null) return null
    val time = name.removePrefix("Talarek Backup ").substringBefore(' ')
    return runCatching { LocalDateTime.parse(time, FILE_TIME).atZone(zone).toInstant().toEpochMilli() }.getOrNull()
}

/**
 * Retention, which the user turns on: the backups to delete so that each kind keeps its newest [keep]. Counting is by
 * number, never by age, so old backups stay while no newer ones are made. Names Talarek did not give are never picked;
 * [keep] below 1 picks nothing. Names sort by time, as the time follows the same prefix in each.
 */
fun backupsBeyond(names: List<String>, keep: Int): List<String> {
    if (keep < 1) return emptyList()
    return names.groupBy(::backupKindOf).filterKeys { it != null }.values
        .flatMap { same -> same.sortedDescending().drop(keep) }
        .sorted()
}

/** Writes a backup's database to [target], without checking it. For tests and tools. */
fun extractBackupDatabase(backup: File, target: File, password: CharArray? = null) {
    readBackup(backup, password, target)
}

private fun isEncryptedFile(file: File): Boolean {
    val start = ByteArray(BackupEncryption.magicSize)
    val read = file.inputStream().use { it.read(start) }
    return read == start.size && BackupEncryption.isEncrypted(start)
}

private fun readManifest(file: File, password: CharArray?): BackupManifest = readBackup(file, password, database = null)

/** Decrypts if needed, then reads only the entries it knows, so a file's own paths are never used. */
private fun readBackup(file: File, password: CharArray?, database: File?, onSettings: (String) -> Unit = {}): BackupManifest {
    val input: InputStream = if (isEncryptedFile(file)) {
        if (password == null) problem(BackupProblem.NEEDS_PASSWORD, "The backup is encrypted")
        ByteArrayInputStream(BackupEncryption.decrypt(file.readBytes(), password))
    } else {
        FileInputStream(file).buffered()
    }
    var manifest: BackupManifest? = null
    var hasDatabase = false
    try {
        ZipInputStream(input).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                when (entry.name) {
                    MANIFEST_ENTRY -> {
                        manifest = json.decodeFromString(BackupManifest.serializer(), zip.readBytes().toString(Charsets.UTF_8))
                        if (database == null) return manifest
                    }
                    DATABASE_ENTRY -> {
                        database?.outputStream()?.use { zip.copyTo(it) }
                        hasDatabase = true
                    }
                    // Small, and only text: anything longer than this is not the app's.
                    SETTINGS_ENTRY -> readCapped(zip, MAX_SETTINGS_BYTES)?.let { onSettings(it.toString(Charsets.UTF_8)) }
                }
            }
        }
    } catch (error: ZipException) {
        throw BackupException(BackupProblem.DAMAGED, "The file is damaged", error)
    } catch (error: java.io.EOFException) {
        throw BackupException(BackupProblem.DAMAGED, "The file is cut short", error)
    } catch (error: SerializationException) {
        throw BackupException(BackupProblem.NOT_A_BACKUP, "Its manifest cannot be read", error)
    } catch (error: IllegalArgumentException) {
        throw BackupException(BackupProblem.NOT_A_BACKUP, "Its manifest cannot be read", error)
    }
    if (manifest == null || !hasDatabase) problem(BackupProblem.NOT_A_BACKUP, "It is not a Talarek backup")
    return manifest
}

private fun sha256(input: InputStream): String {
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(64 * 1024)
    while (true) {
        val read = input.read(buffer)
        if (read < 0) break
        digest.update(buffer, 0, read)
    }
    return digest.digest().toHex()
}

private fun problem(problem: BackupProblem, detail: String): Nothing = throw BackupException(problem, detail)

/** All of [input], or null if it holds [cap] bytes or more. Android before 13 has no readNBytes. */
private fun readCapped(input: InputStream, cap: Int): ByteArray? {
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) {
        val read = input.read(buffer)
        if (read < 0) return out.toByteArray()
        out.write(buffer, 0, read)
        if (out.size() >= cap) return null
    }
}
