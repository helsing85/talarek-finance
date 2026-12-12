package app.helsing85.finance.core.importer

import app.helsing85.finance.core.database.sql.*
import androidx.sqlite.SQLiteConnection

/** The only schema version this importer reads: the old app's last one. */
internal const val LEGACY_VERSION = 43L

private val EXPECTED_COLUMNS = mapOf(
    "Accounts" to setOf("ID", "Position", "Closed", "Name", "Type", "Currency", "Description"),
    "Categories" to setOf("ID", "IDCategory", "Name", "Color"),
    "Projects" to setOf("ID", "IDProject", "Name"),
    "Transactions" to setOf("ID", "Date", "IDAccount", "IDCategory", "IDProject", "Payee", "Amount", "Memo", "Status"),
    "Splits" to setOf("ID", "IDTransaction", "IDCategory", "IDProject", "Amount", "Memo"),
    "Transfers" to setOf("ID", "IDTransaction", "IDSplit", "IDAccount", "Amount", "Status"),
    "Schedules" to setOf("ID", "IDTransaction", "Pattern", "Skipped", "Ends", "Notification"),
    "Exchanges" to setOf("ID", "Date", "CurrencyFrom", "CurrencyTo", "Exchange"),
    "Budgets" to setOf("ID", "Name", "Currency", "Amount", "Date", "Pattern", "Ends", "Description"),
    "BudgetElements" to setOf("ID", "IDBudget", "IDElement", "Element", "SubElements"),
    "Reports" to setOf("ID", "Name", "Type", "Period", "Sign", "Currency"),
    "ReportIDElements" to setOf("ID", "IDReport", "IDElement", "Element", "SubElements"),
    "ReportTextElements" to setOf("ID", "IDReport", "TextElement", "Element"),
    "Groups" to setOf("ID", "Position", "Name"),
    "GroupAccounts" to setOf("ID", "IDGroup", "IDAccount"),
)

/** Each query counts rows the import could not carry over faithfully. */
private val DATA_CHECKS = listOf(
    "a transaction amount that is not an integer" to "SELECT COUNT(*) FROM Transactions WHERE typeof(Amount) <> 'integer'",
    "a split amount that is not an integer" to "SELECT COUNT(*) FROM Splits WHERE typeof(Amount) <> 'integer'",
    "a transfer amount that is not an integer" to "SELECT COUNT(*) FROM Transfers WHERE typeof(Amount) <> 'integer'",
    "a budget amount that is not an integer" to "SELECT COUNT(*) FROM Budgets WHERE typeof(Amount) <> 'integer'",
    "an exchange rate that is not a positive number" to
        "SELECT COUNT(*) FROM Exchanges WHERE typeof(Exchange) NOT IN ('real', 'integer') OR Exchange <= 0",
    "a budget without a currency" to "SELECT COUNT(*) FROM Budgets WHERE Currency IS NULL OR Currency = ''",
    "an account flag that is neither Y nor N" to "SELECT COUNT(*) FROM Accounts WHERE UPPER(Closed) NOT IN ('Y', 'N')",
    "a transaction whose account does not exist" to
        "SELECT COUNT(*) FROM Transactions WHERE IDAccount NOT IN (SELECT ID FROM Accounts)",
    "a split whose transaction does not exist" to
        "SELECT COUNT(*) FROM Splits WHERE IDTransaction NOT IN (SELECT ID FROM Transactions)",
    "a transfer whose transaction does not exist" to
        "SELECT COUNT(*) FROM Transfers WHERE IDTransaction NOT IN (SELECT ID FROM Transactions)",
    "a transfer whose target account does not exist" to
        "SELECT COUNT(*) FROM Transfers WHERE IDAccount NOT IN (SELECT ID FROM Accounts)",
    "a split transfer whose split is not in its transaction" to
        "SELECT COUNT(*) FROM Transfers X WHERE IFNULL(X.IDSplit, 0) > 0 AND NOT EXISTS " +
            "(SELECT 1 FROM Splits S WHERE S.ID = X.IDSplit AND S.IDTransaction = X.IDTransaction)",
    "a transaction or split with more than one transfer" to
        "SELECT COUNT(*) FROM (SELECT 1 FROM Transfers GROUP BY IDTransaction, IFNULL(IDSplit, 0) HAVING COUNT(*) > 1)",
    "a schedule whose template does not exist" to
        "SELECT COUNT(*) FROM Schedules WHERE IDTransaction NOT IN (SELECT ID FROM Transactions)",
    "a template with more than one schedule" to
        "SELECT COUNT(*) FROM (SELECT 1 FROM Schedules GROUP BY IDTransaction HAVING COUNT(*) > 1)",
)

/** Throws [ImportRefusedException] unless [legacy] is a sound database of the expected version and shape. */
internal fun checkLegacyDatabase(legacy: SQLiteConnection) {
    val integrity = try {
        legacy.queryText("PRAGMA integrity_check")
    } catch (error: Exception) {
        throw ImportRefusedException(RefusalReason.NOT_A_DATABASE, "SQLite cannot read the file", cause = error)
    }
    if (integrity != "ok") refuse(RefusalReason.DATABASE_DAMAGED, "SQLite's integrity check failed")

    val version = legacy.queryLong("PRAGMA user_version")
    if (version != LEGACY_VERSION) refuse(RefusalReason.UNSUPPORTED_VERSION, "Version $version, expected $LEGACY_VERSION")

    EXPECTED_COLUMNS.forEach { (table, expected) ->
        val found = mutableSetOf<String>()
        legacy.forEachRow("SELECT name FROM pragma_table_info('$table')") { found += it.getText(0) }
        val missing = expected - found
        if (missing.isNotEmpty()) refuse(RefusalReason.UNEXPECTED_STRUCTURE, "$table lacks ${missing.sorted()}")
    }

    DATA_CHECKS.forEach { (problem, sql) ->
        val count = legacy.queryLong(sql)
        if (count > 0) refuse(RefusalReason.INVALID_DATA, "$count rows have $problem")
    }
}
