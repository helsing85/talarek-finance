package app.helsing85.finance.core.backup

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** The files SQLite and Room may keep next to a database. */
fun sidecarsOf(database: File): List<File> =
    listOf("-wal", "-shm", "-journal", ".lck").map { File(database.path + it) }

/**
 * Atomically replaces [live] with [replacement]. Sidecars of the old file must go first, because SQLite would
 * otherwise apply them to the new one. A snapshot read through them must already exist if [live] held anything.
 */
fun swapInto(replacement: File, live: File) {
    live.absoluteFile.parentFile?.mkdirs()
    sidecarsOf(live).forEach { it.delete() }
    Files.move(replacement.toPath(), live.toPath(), StandardCopyOption.ATOMIC_MOVE)
}
