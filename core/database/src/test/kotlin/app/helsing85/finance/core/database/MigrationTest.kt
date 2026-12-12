package app.helsing85.finance.core.database

import androidx.room3.Room
import androidx.room3.useReaderConnection
import androidx.sqlite.SQLiteException
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import com.google.common.truth.Truth.assertThat
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Each migration from a database as an older version made it: built here from that version's exported schema, its
 * tables STRICT as [StrictTables] makes them, then opened as the app opens it. Room checks the result against the
 * current schema and refuses to open on any difference.
 */
class MigrationTest {
    @get:Rule val folder = TemporaryFolder()

    private val schemas = File("schemas/app.helsing85.finance.core.database.TalarekDatabase")

    /** The JSON strings of every `"key": "..."` and of the setup queries, in order, unescaped. */
    private fun statements(json: String): List<String> {
        fun unescape(text: String) = text.replace("\\\"", "\"").replace("\\\\", "\\")
        val string = "\"((?:[^\"\\\\]|\\\\.)*)\""
        val creates = Regex("\"createSql\": $string").findAll(json).map { unescape(it.groupValues[1]) }.toList()
        val tables = Regex("\"tableName\": $string").findAll(json).map { it.groupValues[1] }.toList()
        val setup = json.substringAfter("\"setupQueries\": [").substringBefore("]")
        val setupQueries = Regex(string).findAll(setup).map { unescape(it.groupValues[1]) }.toList()
        // A table's createSql comes first, then its indices', all naming ${TABLE_NAME}.
        val result = mutableListOf<String>()
        var table = -1
        creates.forEach { sql ->
            if (sql.startsWith("CREATE TABLE")) table++
            val named = sql.replace("\${TABLE_NAME}", tables[table])
            result += if (sql.startsWith("CREATE TABLE")) "$named STRICT" else named
        }
        return result + setupQueries
    }

    private fun databaseOfVersion(version: Int, fill: (androidx.sqlite.SQLiteConnection) -> Unit = {}): File {
        val file = File(folder.root, "v$version.db")
        BundledSQLiteDriver().open(file.path).use { connection ->
            statements(File(schemas, "$version.json").readText()).forEach(connection::execSQL)
            fill(connection)
            connection.execSQL("PRAGMA user_version = $version")
        }
        return file
    }

    private fun open(file: File) = Room.databaseBuilder<TalarekDatabase>(file.path).talarekDefaults().build()

    @Test
    fun `version 1 becomes version 2 and keeps its saved reports`() = runBlocking {
        val file = databaseOfVersion(1) { connection ->
            connection.execSQL("INSERT INTO report (id, name, type, period) VALUES (7, 'Food', 'CashFlow', 'M0')")
        }
        val db = open(file)
        try {
            assertThat(db.reportDao().allSavedReports().map { it.id to it.name }).containsExactly(7L to "Food")
            db.reportDao().insert(ReportEntity(name = "Food", type = "PieByCategories", period = "M0"))
            assertThat(db.reportDao().allSavedReports()).hasSize(2)
            assertThrows(SQLiteException::class.java) {
                runBlocking { db.reportDao().insert(ReportEntity(name = "Food", type = "CashFlow", period = "Y0")) }
            }
            val (version, strictTables) = db.useReaderConnection { connection ->
                val version = connection.usePrepared("PRAGMA user_version") { it.step(); it.getLong(0) }
                val loose = connection.usePrepared(
                    "SELECT count(*) FROM pragma_table_list WHERE schema = 'main' AND type = 'table' AND strict = 0 " +
                        "AND name NOT LIKE 'sqlite_%' AND name <> 'room_master_table'",
                ) { it.step(); it.getLong(0) }
                version to (loose == 0L)
            }
            assertThat(version).isEqualTo(TALAREK_SCHEMA_VERSION.toLong())
            assertThat(strictTables).isTrue()
        } finally {
            db.close()
        }
    }
}
