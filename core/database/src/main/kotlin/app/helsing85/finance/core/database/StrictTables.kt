package app.helsing85.finance.core.database

import androidx.room3.RoomDatabase
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL

/**
 * Room has no way to declare a STRICT table, so this rebuilds Room's newly created, empty tables as STRICT,
 * from Room's own SQL. A STRICT table refuses a value of the wrong type, such as a fraction in a money column.
 *
 * It runs only when a database is created. Migrations that create or rebuild a table must write STRICT themselves.
 */
internal object StrictTables : RoomDatabase.Callback() {
    override suspend fun onCreate(connection: SQLiteConnection) {
        val tables = connection.schemaSql("table")
        val indices = connection.schemaSql("index")
        tables.keys.forEach { connection.execSQL("DROP TABLE `$it`") }
        tables.values.forEach { connection.execSQL("$it STRICT") }
        indices.values.forEach(connection::execSQL)
    }

    private fun SQLiteConnection.schemaSql(type: String): Map<String, String> {
        val found = linkedMapOf<String, String>()
        prepare(
            "SELECT name, sql FROM sqlite_master WHERE type = ? AND sql IS NOT NULL " +
                "AND name NOT LIKE 'sqlite\\_%' ESCAPE '\\' AND name <> 'room_master_table' ORDER BY rowid",
        ).use { statement ->
            statement.bindText(1, type)
            while (statement.step()) {
                found[statement.getText(0)] = statement.getText(1)
            }
        }
        return found
    }
}
