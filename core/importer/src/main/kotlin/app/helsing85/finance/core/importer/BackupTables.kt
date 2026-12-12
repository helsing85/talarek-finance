package app.helsing85.finance.core.importer

import app.helsing85.finance.core.database.sql.*
import androidx.sqlite.SQLiteConnection
import app.helsing85.finance.core.model.Currency
import app.helsing85.finance.core.model.toMinor
import java.math.BigDecimal
import java.time.LocalDate
import java.time.format.DateTimeParseException

/** Rows for one table of the new schema, in the order they are compared. */
internal class PlannedTable(
    val table: String,
    val columns: List<String>,
    val rows: List<List<Any?>>,
    val orderBy: String = "id",
) {
    val insertSql: String
        get() = "INSERT INTO $table (${columns.joinToString()}) VALUES (${columns.joinToString { "?" }})"

    val selectSql: String
        get() = "SELECT ${columns.joinToString { "CAST($it AS TEXT)" }} FROM $table ORDER BY $orderBy"
}

/** Categories or projects, with parents created as needed. The old app's restore creates them the same way. */
private class Hierarchy(private val defaultColor: Int?) {
    class Node(val id: Long, val parentId: Long?, val name: String, var color: Int?)

    val nodes = mutableListOf<Node>()
    private val ids = hashMapOf<Pair<Long?, String>, Node>()

    /** `Parent:Child`. Further colons are joined with ", " and an empty trailing part is dropped, as the old app does. */
    fun resolve(path: String): Node {
        val parts = path.split(':').dropLastWhile { it.isEmpty() }
        if (parts.isEmpty()) refuse(RefusalReason.INVALID_DATA, "A category or project has an empty name")
        if (parts.size == 1) return node(null, parts[0])
        return node(node(null, parts[0]).id, parts.drop(1).joinToString(", "))
    }

    private fun node(parent: Long?, name: String): Node = ids.getOrPut(parent to name) {
        Node(nodes.size + 1L, parent, name, defaultColor).also(nodes::add)
    }
}

private const val STATUS_U = "U"

private fun stored(status: String?): String = when (parseLegacyStatus(status).name) {
    "VOID" -> "V"
    "RECONCILED" -> "R"
    "CLEARED" -> "C"
    else -> STATUS_U
}

private fun validDate(text: String): String = try {
    LocalDate.parse(text).toString()
} catch (error: DateTimeParseException) {
    throw ImportRefusedException(RefusalReason.BAD_DATE, "A date is not a valid yyyy-MM-dd", cause = error)
}

private fun minor(amount: BigDecimal, currency: Currency): Long = try {
    currency.toMinor(amount)
} catch (error: ArithmeticException) {
    throw ImportRefusedException(RefusalReason.AMOUNT_NOT_REPRESENTABLE, "An amount in ${currency.code} cannot be held exactly", cause = error)
}

private const val DEFAULT_COLOR = 0xFF808080.toInt()

/** Resolves names to ids, which are numbered in file order, and converts amounts to minor units. */
internal fun planBackupTables(backup: LegacyBackup): List<PlannedTable> {
    val codes = (backup.accounts.map { it.currency } + backup.budgets.map { it.currency } +
        backup.reports.map { it.currency?.takeIf(String::isNotEmpty) } + backup.rates.flatMap { listOf(it.from, it.to) })
    if (backup.budgets.any { it.currency.isNullOrEmpty() }) refuse(RefusalReason.INVALID_DATA, "A budget has no currency")
    if (backup.rates.any { it.from.isNullOrEmpty() || it.to.isNullOrEmpty() }) refuse(RefusalReason.INVALID_DATA, "A rate lacks a currency")
    val currencies = codes.filterNotNull().toSortedSet().associateWith(::legacyCurrency)

    val accountIds = hashMapOf<String, Long>()
    backup.accounts.forEachIndexed { index, account ->
        if (accountIds.put(account.name, index + 1L) != null) refuse(RefusalReason.INVALID_DATA, "Two accounts share a name")
    }
    val accountCurrency = backup.accounts.associate { it.name to currencies.getValue(it.currency) }
    fun accountId(name: String): Long = accountIds[name]
        ?: refuse(RefusalReason.BROKEN_REFERENCES, "A row refers to an account that is not in the backup")
    fun currencyOf(name: String): Currency = accountCurrency[name]
        ?: refuse(RefusalReason.BROKEN_REFERENCES, "A row refers to an account that is not in the backup")

    val categories = Hierarchy(DEFAULT_COLOR)
    backup.categories.forEach { named ->
        val node = categories.resolve(named.name)
        named.color?.let { node.color = it }
    }
    val projects = Hierarchy(null)
    backup.projects.forEach { projects.resolve(it.name) }

    val groupRows = backup.groups.mapIndexed { index, group -> listOf<Any?>(index + 1L, group.position, group.name) }
    val memberRows = mutableListOf<List<Any?>>()
    backup.groups.forEachIndexed { index, group ->
        group.accounts.forEach { memberRows += listOf<Any?>(memberRows.size + 1L, index + 1L, accountId(it)) }
    }

    val txnRows = mutableListOf<List<Any?>>()
    val splitRows = mutableListOf<List<Any?>>()
    val transferRows = mutableListOf<List<Any?>>()
    fun targetAmount(owner: BackupRow, transfer: BackupTransfer): Long =
        minor(transfer.amount ?: owner.amount.negate(), currencyOf(transfer.account))

    backup.transactions.forEachIndexed { index, entry ->
        val id = index + 1L
        val currency = currencyOf(entry.account)
        txnRows += listOf<Any?>(
            id, validDate(entry.date), accountId(entry.account),
            entry.category?.let { categories.resolve(it).id }, entry.project?.let { projects.resolve(it).id },
            entry.payee, minor(entry.amount, currency), entry.memo, stored(entry.status),
        )
        entry.transfer?.let { transfer ->
            transferRows += listOf<Any?>(
                transferRows.size + 1L, id, null, accountId(transfer.account), targetAmount(entry, transfer), stored(transfer.status),
            )
        }
        entry.splits.forEach { split ->
            val splitId = splitRows.size + 1L
            splitRows += listOf<Any?>(
                splitId, id, split.category?.let { categories.resolve(it).id }, split.project?.let { projects.resolve(it).id },
                minor(split.amount, currency), split.memo,
            )
            split.transfer?.let { transfer ->
                transferRows += listOf<Any?>(
                    transferRows.size + 1L, id, splitId, accountId(transfer.account), targetAmount(split, transfer), stored(transfer.status),
                )
            }
        }
    }

    val scheduleRows = mutableListOf<List<Any?>>()
    val scheduleSplitRows = mutableListOf<List<Any?>>()
    backup.schedules.forEachIndexed { index, entry ->
        val id = index + 1L
        val currency = currencyOf(entry.account)
        val transfer = entry.transfer
        scheduleRows += listOf<Any?>(
            id, validDate(entry.date), accountId(entry.account),
            entry.category?.let { categories.resolve(it).id }, entry.project?.let { projects.resolve(it).id },
            entry.payee, minor(entry.amount, currency), entry.memo, stored(entry.status),
            transfer?.let { accountId(it.account) }, transfer?.let { targetAmount(entry, it) }, transfer?.let { stored(it.status) },
            entry.pattern, entry.ends, entry.skipped, entry.notification,
        )
        entry.splits.forEach { split ->
            val target = split.transfer
            scheduleSplitRows += listOf<Any?>(
                scheduleSplitRows.size + 1L, id, split.category?.let { categories.resolve(it).id }, split.project?.let { projects.resolve(it).id },
                minor(split.amount, currency), split.memo,
                target?.let { accountId(it.account) }, target?.let { targetAmount(split, it) }, target?.let { stored(it.status) },
            )
        }
    }

    fun elementId(element: BackupElement): Long = element.fixedId ?: when (element.code) {
        "A" -> accountId(element.name!!)
        "C" -> categories.resolve(element.name!!).id
        else -> projects.resolve(element.name!!).id
    }

    val budgetRows = mutableListOf<List<Any?>>()
    val budgetElementRows = mutableListOf<List<Any?>>()
    backup.budgets.forEachIndexed { index, budget ->
        val id = index + 1L
        budgetRows += listOf<Any?>(
            id, budget.name, budget.currency, minor(budget.amount, currencies.getValue(budget.currency!!)), validDate(budget.date),
            budget.pattern ?: "O", budget.ends, budget.description,
        )
        budget.elements.forEach {
            budgetElementRows += listOf<Any?>(budgetElementRows.size + 1L, id, elementId(it), it.code, it.includeSubElements)
        }
    }

    val reportRows = mutableListOf<List<Any?>>()
    val reportIdRows = mutableListOf<List<Any?>>()
    val reportTextRows = mutableListOf<List<Any?>>()
    backup.reports.forEachIndexed { index, report ->
        val id = index + 1L
        reportRows += listOf<Any?>(id, report.name, report.type, report.period ?: "M0", report.sign, report.currency?.takeIf(String::isNotEmpty))
        report.elements.forEach {
            reportIdRows += listOf<Any?>(reportIdRows.size + 1L, id, elementId(it), it.code, it.includeSubElements)
        }
        if (report.excludeTransfers) reportIdRows += listOf<Any?>(reportIdRows.size + 1L, id, 1L, "T", false)
        report.textElements.forEach { (text, element) ->
            reportTextRows += listOf<Any?>(reportTextRows.size + 1L, id, text, element)
        }
    }

    // Built last, because the rows above can still add to the hierarchies.
    return listOf(
        PlannedTable("currency", listOf("code", "exponent"), currencies.map { (code, currency) -> listOf(code, currency.exponent) }, orderBy = "code"),
        PlannedTable(
            "account",
            listOf("id", "position", "closed", "name", "type", "currency_code", "description"),
            backup.accounts.mapIndexed { index, it -> listOf(index + 1L, it.position, it.closed, it.name, it.type, it.currency, it.description) },
        ),
        PlannedTable("account_group", listOf("id", "position", "name"), groupRows),
        PlannedTable("account_group_member", listOf("id", "group_id", "account_id"), memberRows),
        PlannedTable("category", listOf("id", "parent_id", "name", "color"), categories.nodes.map { listOf(it.id, it.parentId, it.name, it.color) }),
        PlannedTable("project", listOf("id", "parent_id", "name"), projects.nodes.map { listOf(it.id, it.parentId, it.name) }),
        PlannedTable("txn", listOf("id", "date", "account_id", "category_id", "project_id", "payee", "amount_minor", "memo", "status"), txnRows),
        PlannedTable("split", listOf("id", "txn_id", "category_id", "project_id", "amount_minor", "memo"), splitRows),
        PlannedTable("transfer", listOf("id", "txn_id", "split_id", "target_account_id", "target_amount_minor", "status"), transferRows),
        PlannedTable(
            "schedule",
            listOf(
                "id", "date", "account_id", "category_id", "project_id", "payee", "amount_minor", "memo", "status",
                "target_account_id", "target_amount_minor", "target_status", "pattern", "ends", "skipped", "notification_days",
            ),
            scheduleRows,
        ),
        PlannedTable(
            "schedule_split",
            listOf("id", "schedule_id", "category_id", "project_id", "amount_minor", "memo", "target_account_id", "target_amount_minor", "target_status"),
            scheduleSplitRows,
        ),
        PlannedTable(
            "exchange_rate",
            listOf("id", "date", "from_code", "to_code", "rate"),
            backup.rates.mapIndexed { index, it -> listOf(index + 1L, validDate(it.date), it.from, it.to, it.rate.toPlainString()) },
        ),
        PlannedTable("budget", listOf("id", "name", "currency_code", "amount_minor", "date", "pattern", "ends", "description"), budgetRows),
        PlannedTable("budget_element", listOf("id", "budget_id", "element_id", "element", "include_sub_elements"), budgetElementRows),
        PlannedTable("report", listOf("id", "name", "type", "period", "sign", "currency_code"), reportRows),
        PlannedTable("report_id_element", listOf("id", "report_id", "element_id", "element", "include_sub_elements"), reportIdRows),
        PlannedTable("report_text_element", listOf("id", "report_id", "text", "element"), reportTextRows),
    )
}

/** Writes [tables] in one transaction, and checks references before committing. */
internal fun writePlannedTables(target: SQLiteConnection, tables: List<PlannedTable>, importLog: List<Any?>) {
    target.execute("PRAGMA foreign_keys = ON")
    target.execute("BEGIN IMMEDIATE")
    try {
        target.execute("PRAGMA defer_foreign_keys = ON")
        tables.forEach { table ->
            target.prepare(table.insertSql).use { insert ->
                table.rows.forEach { row ->
                    insert.reset()
                    insert.clearBindings()
                    insert.bind(row)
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
