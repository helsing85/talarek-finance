/** Plain SQLite access for work that happens outside Room: imports, backups and their checks. */
package app.helsing85.finance.core.database.sql

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteStatement
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.driver.bundled.SQLITE_OPEN_READONLY
import androidx.sqlite.driver.bundled.SQLITE_OPEN_READWRITE
import androidx.sqlite.driver.bundled.SQLITE_OPEN_URI
import androidx.sqlite.execSQL
import java.io.File

/** Opens [file] so that SQLite can neither write to it nor create anything beside it. */
fun openImmutable(file: File): SQLiteConnection =
    BundledSQLiteDriver().open("${file.toURI()}?mode=ro&immutable=1", SQLITE_OPEN_READONLY or SQLITE_OPEN_URI)

fun openReadOnly(file: File): SQLiteConnection =
    BundledSQLiteDriver().open("${file.toURI()}?mode=ro", SQLITE_OPEN_READONLY or SQLITE_OPEN_URI)

fun openReadWrite(file: File): SQLiteConnection =
    BundledSQLiteDriver().open(file.path, SQLITE_OPEN_READWRITE).also { it.execSQL("PRAGMA busy_timeout = 30000") }

fun SQLiteStatement.bind(values: List<Any?>) {
    values.forEachIndexed { index, value ->
        val position = index + 1
        when (value) {
            null -> bindNull(position)
            is Long -> bindLong(position, value)
            is Int -> bindLong(position, value.toLong())
            is Boolean -> bindLong(position, if (value) 1 else 0)
            is String -> bindText(position, value)
            else -> error("Cannot bind a ${value::class.simpleName}")
        }
    }
}

inline fun SQLiteConnection.forEachRow(
    sql: String,
    arguments: List<Any?> = emptyList(),
    action: (SQLiteStatement) -> Unit,
) {
    prepare(sql).use { statement ->
        statement.bind(arguments)
        while (statement.step()) action(statement)
    }
}

fun SQLiteConnection.queryLong(sql: String, arguments: List<Any?> = emptyList()): Long =
    prepare(sql).use { statement ->
        statement.bind(arguments)
        check(statement.step()) { "The query returned no row" }
        if (statement.isNull(0)) 0L else statement.getLong(0)
    }

fun SQLiteConnection.queryText(sql: String): String? =
    prepare(sql).use { statement ->
        if (statement.step() && !statement.isNull(0)) statement.getText(0) else null
    }

fun SQLiteConnection.execute(sql: String) = execSQL(sql)

inline fun <T> File.withConnection(open: (File) -> SQLiteConnection, block: (SQLiteConnection) -> T): T {
    val connection = open(this)
    try {
        return block(connection)
    } finally {
        connection.close()
    }
}
