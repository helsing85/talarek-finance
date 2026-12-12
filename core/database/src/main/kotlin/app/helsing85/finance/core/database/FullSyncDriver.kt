package app.helsing85.finance.core.database

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteDriver
import androidx.sqlite.SQLiteStatement

/**
 * Keeps every connection at `synchronous=FULL`, so a commit survives a power cut. Room sets NORMAL on each
 * connection it opens in WAL mode and has no setting for it, so this replaces that one statement.
 * A test checks the result, and fails if Room ever sets it some other way.
 */
internal class FullSyncDriver(private val delegate: SQLiteDriver) : SQLiteDriver by delegate {
    override fun open(fileName: String): SQLiteConnection = FullSyncConnection(delegate.open(fileName))

    private class FullSyncConnection(private val delegate: SQLiteConnection) : SQLiteConnection by delegate {
        override fun prepare(sql: String): SQLiteStatement =
            delegate.prepare(if (SET_SYNCHRONOUS.matches(sql)) "PRAGMA synchronous = FULL" else sql)
    }

    private companion object {
        val SET_SYNCHRONOUS = Regex("""\s*PRAGMA\s+synchronous\s*=.*""", RegexOption.IGNORE_CASE)
    }
}
