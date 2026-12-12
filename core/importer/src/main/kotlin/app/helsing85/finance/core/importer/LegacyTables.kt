package app.helsing85.finance.core.importer

import app.helsing85.finance.core.database.sql.*
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteStatement
import app.helsing85.finance.core.domain.legacyHundredthsToMinor
import app.helsing85.finance.core.model.Currency
import app.helsing85.finance.core.model.CurrencyCode
import app.helsing85.finance.core.model.TransactionStatus
import java.math.BigDecimal
import java.time.LocalDate
import java.time.format.DateTimeParseException
import java.util.Currency as JavaCurrency

/** The text form that core:database stores for a status. */
private fun storedStatus(status: TransactionStatus): String = when (status) {
    TransactionStatus.UNRECONCILED -> "U"
    TransactionStatus.CLEARED -> "C"
    TransactionStatus.RECONCILED -> "R"
    TransactionStatus.VOID -> "V"
}

/** The old app's reading of a status. */
internal fun parseLegacyStatus(text: String?): TransactionStatus = when (text?.uppercase()) {
    "?" -> TransactionStatus.VOID
    "R", "X" -> TransactionStatus.RECONCILED
    "C", "*" -> TransactionStatus.CLEARED
    else -> TransactionStatus.UNRECONCILED
}

/** The number of decimals of [code], or a refusal if it is not a currency with minor units. */
internal fun legacyCurrency(code: String): Currency {
    val exponent = try {
        JavaCurrency.getInstance(CurrencyCode(code).value).defaultFractionDigits
    } catch (error: IllegalArgumentException) {
        throw ImportRefusedException(RefusalReason.UNKNOWN_CURRENCY, "Unknown currency code", cause = error)
    }
    if (exponent !in 0..Currency.MAX_EXPONENT) refuse(RefusalReason.UNKNOWN_CURRENCY, "$code has no usable minor unit")
    return Currency(CurrencyCode(code), exponent)
}

internal class LegacyRow(private val statement: SQLiteStatement) {
    fun long(index: Int): Long = statement.getLong(index)

    fun longOrNull(index: Int): Long? = if (statement.isNull(index)) null else statement.getLong(index)

    fun text(index: Int): String = statement.getText(index)

    fun textOrNull(index: Int): String? = if (statement.isNull(index)) null else statement.getText(index)

    /** A reference: the old app treats 0 like NULL ("IDCategory > 0"). */
    fun idOrNull(index: Int): Long? = longOrNull(index)?.takeIf { it > 0 }

    fun nonEmptyTextOrNull(index: Int): String? = textOrNull(index)?.takeIf { it.isNotEmpty() }

    fun date(index: Int): String = try {
        LocalDate.parse(text(index)).toString()
    } catch (error: DateTimeParseException) {
        throw ImportRefusedException(RefusalReason.BAD_DATE, "A date is not a valid yyyy-MM-dd", cause = error)
    }

    fun status(index: Int): String = storedStatus(parseLegacyStatus(textOrNull(index)))

    fun statusOrNull(index: Int): String? = if (statement.isNull(index)) null else status(index)

    fun yes(index: Int): Boolean = textOrNull(index).equals("Y", ignoreCase = true)

    /** The rate as the shortest decimal that reads back as the same double, which is what the user typed or saw. */
    fun rate(index: Int): String = BigDecimal(statement.getDouble(index).toString()).toPlainString()

    fun minor(index: Int, currencyCode: String): Long = try {
        legacyHundredthsToMinor(long(index), legacyCurrency(currencyCode))
    } catch (error: ArithmeticException) {
        throw ImportRefusedException(
            RefusalReason.AMOUNT_NOT_REPRESENTABLE,
            "An amount in $currencyCode cannot be held exactly",
            cause = error,
        )
    }

    fun minorOrNull(index: Int, currencyIndex: Int): Long? =
        if (statement.isNull(index)) null else minor(index, text(currencyIndex))
}

/** One table of the new schema: where its rows come from and how each maps over. */
internal class TablePlan(
    val table: String,
    val columns: List<String>,
    val legacySql: String,
    val orderBy: String = "id",
    val map: LegacyRow.() -> List<Any?>,
) {
    val insertSql: String
        get() = "INSERT INTO $table (${columns.joinToString()}) VALUES (${columns.joinToString { "?" }})"

    val selectSql: String
        get() = "SELECT ${columns.joinToString { "CAST($it AS TEXT)" }} FROM $table ORDER BY $orderBy"
}

private const val NOT_TEMPLATE = "LEFT JOIN Schedules SC ON SC.IDTransaction = T.ID WHERE SC.ID IS NULL"

/** In insert order. Ids are kept. With a transaction's own children, templates go to the schedule tables. */
internal val TABLE_PLANS = listOf(
    TablePlan(
        "currency",
        listOf("code", "exponent"),
        """
        SELECT Currency FROM Accounts UNION SELECT Currency FROM Budgets
        UNION SELECT Currency FROM Reports WHERE IFNULL(Currency, '') <> ''
        UNION SELECT CurrencyFrom FROM Exchanges UNION SELECT CurrencyTo FROM Exchanges ORDER BY 1
        """,
        orderBy = "code",
    ) { listOf(text(0), legacyCurrency(text(0)).exponent) },
    TablePlan(
        "account",
        listOf("id", "position", "closed", "name", "type", "currency_code", "description"),
        "SELECT ID, Position, Closed, Name, Type, Currency, Description FROM Accounts ORDER BY ID",
    ) { listOf(long(0), long(1), yes(2), text(3), text(4), text(5), textOrNull(6)) },
    TablePlan(
        "account_group",
        listOf("id", "position", "name"),
        "SELECT ID, Position, Name FROM Groups ORDER BY ID",
    ) { listOf(long(0), long(1), text(2)) },
    TablePlan(
        "account_group_member",
        listOf("id", "group_id", "account_id"),
        "SELECT ID, IDGroup, IDAccount FROM GroupAccounts ORDER BY ID",
    ) { listOf(long(0), long(1), long(2)) },
    TablePlan(
        "category",
        listOf("id", "parent_id", "name", "color"),
        "SELECT ID, IDCategory, Name, Color FROM Categories ORDER BY ID",
    ) { listOf(long(0), idOrNull(1), text(2), long(3)) },
    TablePlan(
        "project",
        listOf("id", "parent_id", "name"),
        "SELECT ID, IDProject, Name FROM Projects ORDER BY ID",
    ) { listOf(long(0), idOrNull(1), text(2)) },
    TablePlan(
        "txn",
        listOf("id", "date", "account_id", "category_id", "project_id", "payee", "amount_minor", "memo", "status"),
        """
        SELECT T.ID, T.Date, T.IDAccount, T.IDCategory, T.IDProject, T.Payee, T.Amount, T.Memo, T.Status, A.Currency
        FROM Transactions T JOIN Accounts A ON A.ID = T.IDAccount $NOT_TEMPLATE ORDER BY T.ID
        """,
    ) {
        listOf(long(0), date(1), long(2), idOrNull(3), idOrNull(4), textOrNull(5), minor(6, text(9)), textOrNull(7), status(8))
    },
    TablePlan(
        "split",
        listOf("id", "txn_id", "category_id", "project_id", "amount_minor", "memo"),
        """
        SELECT S.ID, S.IDTransaction, S.IDCategory, S.IDProject, S.Amount, S.Memo, A.Currency
        FROM Splits S JOIN Transactions T ON T.ID = S.IDTransaction JOIN Accounts A ON A.ID = T.IDAccount
        $NOT_TEMPLATE ORDER BY S.ID
        """,
    ) { listOf(long(0), long(1), idOrNull(2), idOrNull(3), minor(4, text(6)), textOrNull(5)) },
    TablePlan(
        "transfer",
        listOf("id", "txn_id", "split_id", "target_account_id", "target_amount_minor", "status"),
        """
        SELECT X.ID, X.IDTransaction, X.IDSplit, X.IDAccount, X.Amount, X.Status, A.Currency
        FROM Transfers X JOIN Transactions T ON T.ID = X.IDTransaction JOIN Accounts A ON A.ID = X.IDAccount
        $NOT_TEMPLATE ORDER BY X.ID
        """,
    ) { listOf(long(0), long(1), idOrNull(2), long(3), minor(4, text(6)), status(5)) },
    TablePlan(
        "schedule",
        listOf(
            "id", "date", "account_id", "category_id", "project_id", "payee", "amount_minor", "memo", "status",
            "target_account_id", "target_amount_minor", "target_status", "pattern", "ends", "skipped", "notification_days",
        ),
        """
        SELECT SC.ID, T.Date, T.IDAccount, T.IDCategory, T.IDProject, T.Payee, T.Amount, T.Memo, T.Status, A.Currency,
            X.IDAccount, X.Amount, X.Status, B.Currency, SC.Pattern, SC.Ends, SC.Skipped, SC.Notification
        FROM Schedules SC JOIN Transactions T ON T.ID = SC.IDTransaction JOIN Accounts A ON A.ID = T.IDAccount
        LEFT JOIN Transfers X ON X.IDTransaction = T.ID AND IFNULL(X.IDSplit, 0) = 0
        LEFT JOIN Accounts B ON B.ID = X.IDAccount ORDER BY SC.ID
        """,
    ) {
        listOf(
            long(0), date(1), long(2), idOrNull(3), idOrNull(4), textOrNull(5), minor(6, text(9)), textOrNull(7), status(8),
            longOrNull(10), minorOrNull(11, 13), statusOrNull(12), text(14), textOrNull(15), textOrNull(16), longOrNull(17),
        )
    },
    TablePlan(
        "schedule_split",
        listOf(
            "id", "schedule_id", "category_id", "project_id", "amount_minor", "memo",
            "target_account_id", "target_amount_minor", "target_status",
        ),
        """
        SELECT S.ID, SC.ID, S.IDCategory, S.IDProject, S.Amount, S.Memo, A.Currency, X.IDAccount, X.Amount, X.Status, B.Currency
        FROM Splits S JOIN Schedules SC ON SC.IDTransaction = S.IDTransaction
        JOIN Transactions T ON T.ID = S.IDTransaction JOIN Accounts A ON A.ID = T.IDAccount
        LEFT JOIN Transfers X ON X.IDSplit = S.ID LEFT JOIN Accounts B ON B.ID = X.IDAccount ORDER BY S.ID
        """,
    ) {
        listOf(
            long(0), long(1), idOrNull(2), idOrNull(3), minor(4, text(6)), textOrNull(5),
            longOrNull(7), minorOrNull(8, 10), statusOrNull(9),
        )
    },
    TablePlan(
        "exchange_rate",
        listOf("id", "date", "from_code", "to_code", "rate"),
        "SELECT ID, Date, CurrencyFrom, CurrencyTo, Exchange FROM Exchanges ORDER BY ID",
    ) { listOf(long(0), date(1), text(2), text(3), rate(4)) },
    TablePlan(
        "budget",
        listOf("id", "name", "currency_code", "amount_minor", "date", "pattern", "ends", "description"),
        "SELECT ID, Name, Currency, Amount, Date, Pattern, Ends, Description FROM Budgets ORDER BY ID",
    ) { listOf(long(0), text(1), text(2), minor(3, text(2)), date(4), text(5), textOrNull(6), textOrNull(7)) },
    TablePlan(
        "budget_element",
        listOf("id", "budget_id", "element_id", "element", "include_sub_elements"),
        "SELECT ID, IDBudget, IDElement, Element, SubElements FROM BudgetElements ORDER BY ID",
    ) { listOf(long(0), long(1), long(2), text(3), yes(4)) },
    TablePlan(
        "report",
        listOf("id", "name", "type", "period", "sign", "currency_code"),
        "SELECT ID, Name, Type, Period, Sign, Currency FROM Reports ORDER BY ID",
    ) { listOf(long(0), text(1), textOrNull(2), text(3), textOrNull(4), nonEmptyTextOrNull(5)) },
    TablePlan(
        "report_id_element",
        listOf("id", "report_id", "element_id", "element", "include_sub_elements"),
        "SELECT ID, IDReport, IDElement, Element, SubElements FROM ReportIDElements ORDER BY ID",
    ) { listOf(long(0), long(1), long(2), text(3), yes(4)) },
    TablePlan(
        "report_text_element",
        listOf("id", "report_id", "text", "element"),
        "SELECT ID, IDReport, TextElement, Element FROM ReportTextElements ORDER BY ID",
    ) { listOf(long(0), long(1), text(2), text(3)) },
)

/** Copies every row into [target] in one transaction, and checks references before committing. */
internal fun copyLegacyData(legacy: SQLiteConnection, target: SQLiteConnection, importLog: List<Any?>) {
    target.execute("PRAGMA foreign_keys = ON")
    target.execute("BEGIN IMMEDIATE")
    try {
        target.execute("PRAGMA defer_foreign_keys = ON")
        TABLE_PLANS.forEach { plan ->
            target.prepare(plan.insertSql).use { insert ->
                legacy.forEachRow(plan.legacySql) { row ->
                    insert.reset()
                    insert.clearBindings()
                    insert.bind(LegacyRow(row).run(plan.map))
                    insert.step()
                }
            }
        }
        target.prepare(
            "INSERT INTO import_log (imported_at, source_name, source_size, source_sha256) VALUES (?, ?, ?, ?)",
        ).use { insert ->
            insert.bind(importLog)
            insert.step()
        }
        val broken = target.queryLong("SELECT COUNT(*) FROM pragma_foreign_key_check")
        if (broken > 0) refuse(RefusalReason.BROKEN_REFERENCES, "$broken rows refer to something that does not exist")
        target.execute("COMMIT")
    } catch (error: Exception) {
        target.execute("ROLLBACK")
        throw error
    }
}
