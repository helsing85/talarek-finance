package app.helsing85.finance.core.importer

import app.helsing85.finance.core.database.sql.*
import androidx.sqlite.SQLiteConnection
import app.helsing85.finance.core.domain.accountBalance
import app.helsing85.finance.core.model.AccountId
import app.helsing85.finance.core.model.toMinor
import java.math.BigDecimal
import java.security.MessageDigest
import java.time.LocalDate
import org.xml.sax.Attributes

/**
 * A second, separate reading of the XML that resolves nothing and builds no rows: it only counts elements and adds
 * up amounts per account name. That makes it independent of the parser and row planning it is here to check.
 */
private class BackupTally : BackupHandler() {
    class Movement(val account: String, val date: String, val amount: BigDecimal, val isVoid: Boolean)

    val counts = hashMapOf<String, Long>()
    val currencies = linkedMapOf<String, String>()
    val movements = mutableListOf<Movement>()
    val ownTotals = hashMapOf<String, BigDecimal>()
    val months = hashMapOf<String, Long>()

    private var account: String? = null
    private var date: String? = null
    private var rowAmount: BigDecimal? = null

    private fun count(key: String) {
        counts[key] = counts.getOrDefault(key, 0) + 1
    }

    private fun isVoid(status: String?) = status == "?"

    override fun onStart(path: String, attributes: Attributes) {
        when (path) {
            "accounts/account" -> {
                count("account")
                currencies[attributes.getValue("Name")] = attributes.getValue("Currency")
            }
            "groups/group" -> count("account_group")
            "groups/group/account" -> count("account_group_member")
            "projects/project" -> count("declared_project")
            "categories/category" -> count("declared_category")
            "budgets/budget" -> count("budget")
            "reports/report" -> count("report")
            "schedules/scheduler" -> {
                count("schedule")
                account = null
            }
            "schedules/scheduler/splits/split" -> count("schedule_split")
            "transactions/transaction" -> {
                count("txn")
                val name = attributes.getValue("Account")
                val day = attributes.getValue("Date")
                val amount = amount(attributes.getValue("Amount"))
                account = name
                date = day
                rowAmount = amount
                ownTotals[name] = ownTotals.getOrDefault(name, BigDecimal.ZERO) + amount
                months["$name/${day.take(7)}"] = months.getOrDefault("$name/${day.take(7)}", 0) + 1
                movements += Movement(name, day, amount, isVoid(attributes.getValue("Status")))
            }
            "transactions/transaction/splits/split" -> {
                count("split")
                rowAmount = amount(attributes.getValue("Amount"))
            }
            "transactions/transaction/transfer", "transactions/transaction/splits/split/transfer" -> {
                count("transfer")
                val target = attributes.getValue("Account")
                val amount = attributes.getValue("Amount")?.let(::amount) ?: rowAmount!!.negate()
                movements += Movement(target, date!!, amount, isVoid(attributes.getValue("Status")))
            }
            "schedules/scheduler/transfer", "schedules/scheduler/splits/split/transfer" -> count("template_transfer")
        }
    }
}

/** See [verifyImport]: the same idea, for a backup. Mismatches name only tables, account ids, months and codes. */
internal fun verifyBackupImport(
    xml: ByteArray,
    tables: List<PlannedTable>,
    target: SQLiteConnection,
    today: LocalDate,
): VerificationReport {
    val mismatches = mutableListOf<String>()
    val tally = BackupTally().also { parseBackupXml(xml, it) }

    val rowCounts = linkedMapOf<String, Long>()
    listOf("account", "account_group", "account_group_member", "txn", "split", "transfer", "schedule", "schedule_split", "budget", "report").forEach { table ->
        val expected = tally.counts.getOrDefault(table, 0)
        val found = target.queryLong("SELECT COUNT(*) FROM $table")
        rowCounts[table] = expected
        if (expected != found) mismatches += "Row count of $table: expected $expected, found $found"
    }
    // Rows may name categories and projects the lists left out, so these lists are a lower limit.
    listOf("category" to "declared_category", "project" to "declared_project").forEach { (table, key) ->
        val found = target.queryLong("SELECT COUNT(*) FROM $table")
        rowCounts[table] = found
        if (found < tally.counts.getOrDefault(key, 0)) mismatches += "Row count of $table is below what the backup lists"
    }
    val templateTransfers = target.queryLong("SELECT COUNT(*) FROM schedule WHERE target_account_id IS NOT NULL") +
        target.queryLong("SELECT COUNT(*) FROM schedule_split WHERE target_account_id IS NOT NULL")
    if (templateTransfers != tally.counts.getOrDefault("template_transfer", 0)) mismatches += "Template transfers differ"
    rowCounts["exchange_rate"] = target.queryLong("SELECT COUNT(*) FROM exchange_rate")

    tables.forEach { table ->
        val expected = MessageDigest.getInstance("SHA-256")
        table.rows.forEach { row ->
            expected.addRow(row.map { value -> if (value is Boolean) (if (value) "1" else "0") else value?.toString() })
        }
        val found = MessageDigest.getInstance("SHA-256")
        target.forEachRow(table.selectSql) { row ->
            found.addRow(table.columns.indices.map { if (row.isNull(it)) null else row.getText(it) })
        }
        if (!expected.digest().contentEquals(found.digest())) mismatches += "Row contents of ${table.table} differ"
    }

    val ids = hashMapOf<String, Long>()
    val exponents = hashMapOf<Long, app.helsing85.finance.core.model.Currency>()
    target.forEachRow("SELECT A.id, A.name, C.code FROM account A JOIN currency C ON C.code = A.currency_code") { row ->
        ids[row.getText(1)] = row.getLong(0)
        exponents[row.getLong(0)] = legacyCurrency(row.getText(2))
    }
    val transactions = loadTransactions(target)
    val dates = listOf(today, LocalDate.of(9999, 12, 31))
    tally.currencies.keys.forEach { name ->
        val id = ids[name]
        if (id == null) {
            mismatches += "An account in the backup is missing"
            return@forEach
        }
        dates.forEach { date ->
            val day = date.toString()
            val total = tally.movements
                .filter { it.account == name && it.date <= day && !it.isVoid }
                .fold(BigDecimal.ZERO) { sum, movement -> sum + movement.amount }
            val expected = exponents.getValue(id).toMinor(total)
            if (targetBalance(target, id, date) != expected) mismatches += "Balance of account $id on $date differs"
            if (accountBalance(AccountId(id), date, transactions) != expected) mismatches += "Domain balance of account $id on $date differs"
        }
    }

    compareMaps(
        "Transactions per account and month",
        tally.months.mapKeys { (key, _) ->
            val name = key.substringBeforeLast('/')
            "${ids[name]}/${key.substringAfterLast('/')}"
        },
        target.keyedLongs("SELECT account_id || '/' || SUBSTR(date, 1, 7), COUNT(*) FROM txn GROUP BY 1"),
        mismatches,
    )
    compareMaps(
        "Sum per account",
        tally.ownTotals.entries.associate { (name, total) -> "${ids[name]}" to exponents.getValue(ids.getValue(name)).toMinor(total) },
        target.keyedLongs("SELECT CAST(account_id AS TEXT), SUM(amount_minor) FROM txn GROUP BY 1"),
        mismatches,
    )
    if (target.queryText("PRAGMA integrity_check") != "ok") mismatches += "The new database failed its integrity check"
    if (target.queryLong("SELECT COUNT(*) FROM pragma_foreign_key_check") > 0) mismatches += "The new database has broken references"

    val currencies = hashMapOf<Long, String>()
    ids.forEach { (_, id) -> currencies[id] = exponents.getValue(id).code.value }
    return VerificationReport(rowCounts, tally.currencies.size, mismatches, ruleWarnings(transactions, currencies))
}
