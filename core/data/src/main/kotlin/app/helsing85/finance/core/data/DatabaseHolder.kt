package app.helsing85.finance.core.data

import app.helsing85.finance.core.database.TalarekDatabase
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Owns the one open database. An import or restore replaces the file, which needs the database closed, so screens
 * follow [database] and pick up the new one when it reopens. Everything that touches the file goes through the lock.
 */
class DatabaseHolder(
    private val dispatcher: CoroutineDispatcher,
    /** Opens the database file, first taking the snapshot a migration would need. */
    private val open: () -> TalarekDatabase,
) {
    private val lock = Mutex()
    private val current = MutableStateFlow<TalarekDatabase?>(null)

    /** Null only while the file is being replaced. */
    val database: StateFlow<TalarekDatabase?> = current.asStateFlow()

    suspend fun ensureOpen(): Unit = withContext(dispatcher) {
        lock.withLock { if (current.value == null) current.value = open() }
    }

    /** Runs [block] while the database is closed, then reopens it, even if [block] fails. */
    suspend fun <T> whileClosed(block: suspend () -> T): T = withContext(dispatcher) {
        lock.withLock {
            current.value?.close()
            current.value = null
            try {
                block()
            } finally {
                current.value = open()
            }
        }
    }

    /** Runs [block] on the open database, so that a save or a one-off read cannot meet a replacement halfway. */
    suspend fun <T> withDatabase(block: suspend (TalarekDatabase) -> T): T = withContext(dispatcher) {
        lock.withLock {
            val database = current.value ?: open().also { current.value = it }
            block(database)
        }
    }

    /** Runs [block] with the file in place and no replacement possible, such as for a backup. */
    suspend fun <T> whileInPlace(block: suspend () -> T): T = withContext(dispatcher) {
        lock.withLock { block() }
    }
}
