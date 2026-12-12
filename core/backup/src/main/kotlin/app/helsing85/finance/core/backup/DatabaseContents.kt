package app.helsing85.finance.core.backup

import androidx.sqlite.SQLITE_DATA_BLOB
import androidx.sqlite.SQLITE_DATA_FLOAT
import androidx.sqlite.SQLITE_DATA_INTEGER
import androidx.sqlite.SQLITE_DATA_NULL
import androidx.sqlite.SQLiteConnection
import app.helsing85.finance.core.database.sql.forEachRow
import app.helsing85.finance.core.database.sql.queryLong
import java.security.MessageDigest

internal fun SQLiteConnection.tableNames(): List<String> {
    val names = mutableListOf<String>()
    forEachRow("SELECT name FROM sqlite_master WHERE type = 'table' AND name <> 'android_metadata' ORDER BY name") {
        names += it.getText(0)
    }
    return names
}

internal fun SQLiteConnection.rowCounts(): Map<String, Long> =
    tableNames().filterNot { it.startsWith("sqlite_") || it == "room_master_table" }
        .associateWith { queryLong("SELECT COUNT(*) FROM `$it`") }

/** The same definition as `accountBalance` in core:domain, over all time. */
internal fun SQLiteConnection.allTimeBalances(): Map<String, Long> {
    val balances = linkedMapOf<String, Long>()
    forEachRow(
        """
        SELECT a.id,
          IFNULL((SELECT SUM(t.amount_minor) FROM txn t WHERE t.account_id = a.id AND t.status <> 'V'), 0)
          + IFNULL((SELECT SUM(x.target_amount_minor) FROM transfer x WHERE x.target_account_id = a.id AND x.status <> 'V'), 0)
        FROM account a ORDER BY a.id
        """,
    ) { balances[it.getLong(0).toString()] = it.getLong(1) }
    return balances
}

/** A digest of the schema and every row of every table, with each value's type, independent of file layout. */
internal fun SQLiteConnection.dataDigest(): String {
    val digest = MessageDigest.getInstance("SHA-256")
    fun add(text: String) {
        val bytes = text.toByteArray(Charsets.UTF_8)
        digest.update("${bytes.size}:".toByteArray(Charsets.US_ASCII))
        digest.update(bytes)
    }
    forEachRow(
        "SELECT type, name, IFNULL(sql, '') FROM sqlite_master WHERE name <> 'android_metadata' " +
            "AND name NOT LIKE 'sqlite_autoindex%' ORDER BY type, name",
    ) { row -> (0..2).forEach { add(row.getText(it)) } }
    add("version ${queryLong("PRAGMA user_version")}")
    tableNames().forEach { table ->
        add("table $table")
        forEachRow("SELECT * FROM `$table` ORDER BY rowid") { row ->
            for (column in 0 until row.getColumnCount()) {
                when (row.getColumnType(column)) {
                    SQLITE_DATA_NULL -> add("N")
                    SQLITE_DATA_INTEGER -> add("I${row.getLong(column)}")
                    SQLITE_DATA_FLOAT -> add("F${row.getDouble(column).toRawBits()}")
                    SQLITE_DATA_BLOB -> add("B${row.getBlob(column).joinToString("") { "%02x".format(it) }}")
                    else -> add("T${row.getText(column)}")
                }
            }
        }
    }
    return digest.digest().toHex()
}

internal fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
