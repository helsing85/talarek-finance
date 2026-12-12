package app.helsing85.finance.core.importer

import app.helsing85.finance.core.database.sql.*
import androidx.sqlite.SQLiteConnection
import app.helsing85.finance.core.domain.accountBalance
import app.helsing85.finance.core.domain.violationsOf
import app.helsing85.finance.core.model.AccountId
import app.helsing85.finance.core.model.CategoryId
import app.helsing85.finance.core.model.CurrencyCode
import app.helsing85.finance.core.model.ProjectId
import app.helsing85.finance.core.model.Split
import app.helsing85.finance.core.model.SplitId
import app.helsing85.finance.core.model.Transaction
import app.helsing85.finance.core.model.TransactionId
import app.helsing85.finance.core.model.TransactionStatus
import app.helsing85.finance.core.model.TransferLeg
import app.helsing85.finance.core.domain.TransactionViolation
import java.math.BigDecimal
import java.security.MessageDigest
import java.time.LocalDate

/**
 * Compares a finished import with its source. Row digests catch anything lost or changed while writing. The counts,
 * totals and balances are worked out from the source by separate queries, so they also catch a wrong row mapping.
 * Mismatches name only tables, account ids, months and codes.
 */
internal fun verifyImport(legacy: SQLiteConnection, target: SQLiteConnection, today: LocalDate): VerificationReport {
    val mismatches = mutableListOf<String>()
    val counts = compareCounts(legacy, target, mismatches)
    compareRows(legacy, target, mismatches)

    val currencies = accountCurrencies(legacy)
    val exponents = currencies.values.distinct().associateWith { legacyCurrency(it).exponent }
    fun scaled(hundredths: Long, code: String): Long = BigDecimal.valueOf(hundredths, 2)
        .movePointRight(exponents.getValue(code))
        .longValueExact()

    val transactions = loadTransactions(target)
    val dates = listOf(today, LocalDate.of(9999, 12, 31))
    currencies.forEach { (account, code) ->
        dates.forEach { date ->
            val expected = scaled(legacyBalance(legacy, account, date), code)
            val inTarget = targetBalance(target, account, date)
            val inDomain = accountBalance(AccountId(account), date, transactions)
            if (inTarget != expected) mismatches += "Balance of account $account on $date differs"
            if (inDomain != expected) mismatches += "Domain balance of account $account on $date differs"
        }
    }

    compareMaps(
        "Sum per currency",
        legacy.keyedLongs(
            """
            SELECT A.Currency, SUM(T.Amount) FROM Transactions T JOIN Accounts A ON A.ID = T.IDAccount
            LEFT JOIN Schedules SC ON SC.IDTransaction = T.ID WHERE SC.ID IS NULL GROUP BY 1
            """,
        ).mapValues { (code, sum) -> scaled(sum, code) },
        target.keyedLongs(
            "SELECT A.currency_code, SUM(T.amount_minor) FROM txn T JOIN account A ON A.id = T.account_id GROUP BY 1",
        ),
        mismatches,
    )
    compareMaps(
        "Transactions per account and month",
        legacy.keyedLongs(
            """
            SELECT T.IDAccount || '/' || SUBSTR(T.Date, 1, 7), COUNT(*) FROM Transactions T
            LEFT JOIN Schedules SC ON SC.IDTransaction = T.ID WHERE SC.ID IS NULL GROUP BY 1
            """,
        ),
        target.keyedLongs("SELECT account_id || '/' || SUBSTR(date, 1, 7), COUNT(*) FROM txn GROUP BY 1"),
        mismatches,
    )
    if (target.queryText("PRAGMA integrity_check") != "ok") mismatches += "The new database failed its integrity check"
    if (target.queryLong("SELECT COUNT(*) FROM pragma_foreign_key_check") > 0) mismatches += "The new database has broken references"

    return VerificationReport(
        rowCounts = counts,
        accountsChecked = currencies.size,
        mismatches = mismatches,
        ruleWarnings = ruleWarnings(transactions, currencies),
    )
}

private const val TEMPLATE_IDS = "(SELECT IDTransaction FROM Schedules)"

private val COUNT_CHECKS = listOf(
    Triple("account", "SELECT COUNT(*) FROM Accounts", "account"),
    Triple("account_group", "SELECT COUNT(*) FROM Groups", "account_group"),
    Triple("account_group_member", "SELECT COUNT(*) FROM GroupAccounts", "account_group_member"),
    Triple("category", "SELECT COUNT(*) FROM Categories", "category"),
    Triple("project", "SELECT COUNT(*) FROM Projects", "project"),
    Triple("txn", "SELECT COUNT(*) FROM Transactions WHERE ID NOT IN $TEMPLATE_IDS", "txn"),
    Triple("split", "SELECT COUNT(*) FROM Splits WHERE IDTransaction NOT IN $TEMPLATE_IDS", "split"),
    Triple("transfer", "SELECT COUNT(*) FROM Transfers WHERE IDTransaction NOT IN $TEMPLATE_IDS", "transfer"),
    Triple("schedule", "SELECT COUNT(*) FROM Schedules", "schedule"),
    Triple("schedule_split", "SELECT COUNT(*) FROM Splits WHERE IDTransaction IN $TEMPLATE_IDS", "schedule_split"),
    Triple("exchange_rate", "SELECT COUNT(*) FROM Exchanges", "exchange_rate"),
    Triple("budget", "SELECT COUNT(*) FROM Budgets", "budget"),
    Triple("budget_element", "SELECT COUNT(*) FROM BudgetElements", "budget_element"),
    Triple("report", "SELECT COUNT(*) FROM Reports", "report"),
    Triple("report_id_element", "SELECT COUNT(*) FROM ReportIDElements", "report_id_element"),
    Triple("report_text_element", "SELECT COUNT(*) FROM ReportTextElements", "report_text_element"),
)

private fun compareCounts(legacy: SQLiteConnection, target: SQLiteConnection, mismatches: MutableList<String>): Map<String, Long> {
    val counts = linkedMapOf<String, Long>()
    COUNT_CHECKS.forEach { (label, legacySql, table) ->
        val expected = legacy.queryLong(legacySql)
        val found = target.queryLong("SELECT COUNT(*) FROM $table")
        counts[label] = expected
        if (expected != found) mismatches += "Row count of $label: expected $expected, found $found"
    }
    val templateTransfers = legacy.queryLong("SELECT COUNT(*) FROM Transfers WHERE IDTransaction IN $TEMPLATE_IDS")
    val templateTargets = target.queryLong("SELECT COUNT(*) FROM schedule WHERE target_account_id IS NOT NULL") +
        target.queryLong("SELECT COUNT(*) FROM schedule_split WHERE target_account_id IS NOT NULL")
    if (templateTransfers != templateTargets) {
        mismatches += "Template transfers: expected $templateTransfers, found $templateTargets"
    }
    return counts
}

private fun compareRows(legacy: SQLiteConnection, target: SQLiteConnection, mismatches: MutableList<String>) {
    TABLE_PLANS.forEach { plan ->
        val expected = MessageDigest.getInstance("SHA-256")
        legacy.forEachRow(plan.legacySql) { row ->
            expected.addRow(LegacyRow(row).run(plan.map).map { value ->
                when (value) {
                    is Boolean -> if (value) "1" else "0"
                    else -> value?.toString()
                }
            })
        }
        val found = MessageDigest.getInstance("SHA-256")
        target.forEachRow(plan.selectSql) { row ->
            found.addRow(plan.columns.indices.map { if (row.isNull(it)) null else row.getText(it) })
        }
        if (!expected.digest().contentEquals(found.digest())) mismatches += "Row contents of ${plan.table} differ"
    }
}

/** Lengths keep ("ab", "c") and ("a", "bc") apart, and null apart from an empty string. */
internal fun MessageDigest.addRow(values: List<String?>) {
    values.forEach { value ->
        val bytes = value?.toByteArray(Charsets.UTF_8)
        update("${bytes?.size ?: -1}:".toByteArray(Charsets.US_ASCII))
        if (bytes != null) update(bytes)
    }
}

private fun accountCurrencies(legacy: SQLiteConnection): Map<Long, String> {
    val currencies = linkedMapOf<Long, String>()
    legacy.forEachRow("SELECT ID, Currency FROM Accounts ORDER BY ID") { currencies[it.getLong(0)] = it.getText(1) }
    return currencies
}

/** The old app's balance definition, applied to its own tables. */
private fun legacyBalance(legacy: SQLiteConnection, account: Long, date: LocalDate): Long = legacy.queryLong(
    """
    SELECT
        IFNULL((SELECT SUM(T.Amount) FROM Transactions T WHERE T.IDAccount = ?1 AND T.Date <= ?2
            AND IFNULL(T.Status, '') <> '?' AND T.ID NOT IN $TEMPLATE_IDS), 0)
      + IFNULL((SELECT SUM(X.Amount) FROM Transfers X JOIN Transactions T ON T.ID = X.IDTransaction
            WHERE X.IDAccount = ?1 AND T.Date <= ?2
            AND IFNULL(X.Status, '') <> '?' AND T.ID NOT IN $TEMPLATE_IDS), 0)
    """,
    listOf(account, date.toString()),
)

internal fun targetBalance(target: SQLiteConnection, account: Long, date: LocalDate): Long = target.queryLong(
    """
    SELECT
        IFNULL((SELECT SUM(amount_minor) FROM txn WHERE account_id = ?1 AND date <= ?2 AND status <> 'V'), 0)
      + IFNULL((SELECT SUM(x.target_amount_minor) FROM transfer x JOIN txn t ON t.id = x.txn_id
            WHERE x.target_account_id = ?1 AND t.date <= ?2 AND x.status <> 'V'), 0)
    """,
    listOf(account, date.toString()),
)

internal fun SQLiteConnection.keyedLongs(sql: String): Map<String, Long> {
    val values = linkedMapOf<String, Long>()
    forEachRow(sql) { values[it.getText(0)] = it.getLong(1) }
    return values
}

internal fun compareMaps(label: String, expected: Map<String, Long>, found: Map<String, Long>, mismatches: MutableList<String>) {
    (expected.keys + found.keys).filter { expected[it] != found[it] }.forEach { mismatches += "$label differs at $it" }
}

private fun storedStatusOf(text: String): TransactionStatus = when (text) {
    "U" -> TransactionStatus.UNRECONCILED
    "C" -> TransactionStatus.CLEARED
    "R" -> TransactionStatus.RECONCILED
    "V" -> TransactionStatus.VOID
    else -> error("Unknown stored status")
}

internal fun loadTransactions(target: SQLiteConnection): List<Transaction> {
    val splitLegs = hashMapOf<Long, TransferLeg>()
    val txnLegs = hashMapOf<Long, TransferLeg>()
    target.forEachRow("SELECT txn_id, split_id, target_account_id, target_amount_minor, status FROM transfer") { row ->
        val leg = TransferLeg(AccountId(row.getLong(2)), row.getLong(3), storedStatusOf(row.getText(4)))
        if (row.isNull(1)) txnLegs[row.getLong(0)] = leg else splitLegs[row.getLong(1)] = leg
    }
    val splits = hashMapOf<Long, MutableList<Split>>()
    target.forEachRow("SELECT id, txn_id, category_id, project_id, amount_minor FROM split ORDER BY id") { row ->
        val id = row.getLong(0)
        splits.getOrPut(row.getLong(1)) { mutableListOf() } += Split(
            SplitId(id),
            if (row.isNull(2)) null else CategoryId(row.getLong(2)),
            if (row.isNull(3)) null else ProjectId(row.getLong(3)),
            row.getLong(4),
            null,
            splitLegs[id],
        )
    }
    val transactions = ArrayList<Transaction>()
    target.forEachRow("SELECT id, date, account_id, category_id, project_id, amount_minor, status FROM txn ORDER BY id") { row ->
        val id = row.getLong(0)
        transactions += Transaction(
            TransactionId(id),
            LocalDate.parse(row.getText(1)),
            AccountId(row.getLong(2)),
            if (row.isNull(3)) null else CategoryId(row.getLong(3)),
            if (row.isNull(4)) null else ProjectId(row.getLong(4)),
            null,
            row.getLong(5),
            null,
            storedStatusOf(row.getText(6)),
            splits[id].orEmpty(),
            txnLegs[id],
        )
    }
    return transactions
}

internal fun ruleWarnings(transactions: List<Transaction>, currencies: Map<Long, String>): Map<TransactionViolation, Int> {
    val warnings = mutableMapOf<TransactionViolation, Int>()
    transactions.forEach { transaction ->
        violationsOf(transaction) { CurrencyCode(currencies.getValue(it.value)) }.forEach { violation ->
            warnings[violation] = warnings.getOrDefault(violation, 0) + 1
        }
    }
    return warnings
}
