package app.helsing85.finance.core.domain.report

import app.helsing85.finance.core.model.AccountId
import app.helsing85.finance.core.model.CategoryId
import app.helsing85.finance.core.model.Currency
import app.helsing85.finance.core.model.CurrencyCode
import app.helsing85.finance.core.model.ProjectId
import app.helsing85.finance.core.model.ScheduleId
import app.helsing85.finance.core.model.SplitId
import app.helsing85.finance.core.model.TransactionId
import app.helsing85.finance.core.model.TransactionStatus
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.YearMonth

/**
 * One thing a report counts: a transaction without splits, one split line, or the receiving side of a transfer.
 * A split's own total is never an entry, its lines are. A transfer is two entries, one on each account, so it adds
 * up to about nothing when both accounts count.
 *
 * [amountMinor] is in the account's currency, negative for money leaving it. [transferAccountId] is the account on
 * the other side when this entry is one side of a transfer; such an entry has no category. The receiving side takes
 * the payee and the project of what sent it, and its own status.
 */
data class ReportEntry(
    val transactionId: TransactionId,
    val splitId: SplitId?,
    val date: LocalDate,
    val accountId: AccountId,
    val amountMinor: Long,
    val categoryId: CategoryId?,
    val projectId: ProjectId?,
    val payee: String?,
    val memo: String?,
    val status: TransactionStatus,
    val transferAccountId: AccountId? = null,
    /** True for the receiving side of a transfer. */
    val received: Boolean = false,
    /** The schedule this is a future repetition of, or null for a stored transaction, whose [transactionId] it then is. */
    val scheduleId: ScheduleId? = null,
) {
    val isTransfer: Boolean get() = transferAccountId != null

    val isScheduled: Boolean get() = scheduleId != null
}

/** What reports need to know about accounts, categories, projects, currencies and rates. */
class ReportCatalog(
    val accountCurrencies: Map<AccountId, CurrencyCode>,
    val currencies: Map<CurrencyCode, Currency>,
    val categoryParents: Map<CategoryId, CategoryId?>,
    val projectParents: Map<ProjectId, ProjectId?>,
    val rates: RateTable,
) {
    fun currencyOf(account: AccountId): Currency {
        val code = accountCurrencies[account] ?: error("Unknown account ${account.value}")
        return currency(code)
    }

    fun currency(code: CurrencyCode): Currency = currencies[code] ?: error("Unknown currency $code")
}

/** What a summary report divides its entries by. */
sealed interface GroupKey {
    data class Category(val id: CategoryId) : GroupKey
    data object NoCategory : GroupKey
    data object Transfers : GroupKey
    data class Project(val id: ProjectId) : GroupKey
    data object NoProject : GroupKey
    data class Payee(val name: String) : GroupKey
    data object NoPayee : GroupKey
    data class Account(val id: AccountId) : GroupKey
    data class Currency(val code: CurrencyCode) : GroupKey
    data object Expenses : GroupKey
    data object Incomes : GroupKey
}

/** [totalMinor] is in the report's currency and keeps its sign. */
data class SummaryGroup(val key: GroupKey, val totalMinor: Long)

data class MonthTotal(val month: YearMonth, val totalMinor: Long)

/** The total of everything counted up to the end of [date]. */
data class BalancePoint(val date: LocalDate, val balanceMinor: Long)

/** An entry with its amount in the report's currency and the running total after it. */
data class ReportLine(val entry: ReportEntry, val amountMinor: Long, val runningMinor: Long)

/**
 * A worked-out report. Amounts are in [currency]'s minor units. Entries in another currency whose pair had no rate on
 * or before their date are left out, and [unconverted] counts them per currency, so a screen can say the result is
 * incomplete. The old app counted such amounts one to one instead.
 */
sealed interface ReportResult {
    val range: DateRange
    val currency: Currency
    val unconverted: Map<CurrencyCode, Int>

    /** Groups ordered by size, largest first. The shares of a donut are each group's part of [absoluteTotal]. */
    data class Summary(
        override val range: DateRange,
        override val currency: Currency,
        override val unconverted: Map<CurrencyCode, Int>,
        val groups: List<SummaryGroup>,
    ) : ReportResult {
        val totalMinor: Long get() = groups.fold(0L) { sum, group -> Math.addExact(sum, group.totalMinor) }
        val absoluteTotal: Long get() = groups.fold(0L) { sum, group -> Math.addExact(sum, Math.absExact(group.totalMinor)) }

        /** [group]'s share of the donut, from 0 to 1. Every group shares equally when all are zero, as nothing is bigger. */
        fun share(group: SummaryGroup): Double =
            if (absoluteTotal == 0L) 1.0 / groups.size else Math.abs(group.totalMinor).toDouble() / absoluteTotal
    }

    /** Every month the range touches, with the empty ones; [averageMinor] is over all of them. */
    data class Monthly(
        override val range: DateRange,
        override val currency: Currency,
        override val unconverted: Map<CurrencyCode, Int>,
        val months: List<MonthTotal>,
    ) : ReportResult {
        val totalMinor: Long get() = months.fold(0L) { sum, month -> Math.addExact(sum, month.totalMinor) }
        val averageMinor: Long
            get() = BigDecimal.valueOf(totalMinor).divide(BigDecimal.valueOf(months.size.toLong()), 0, RoundingMode.HALF_UP).longValueExact()
    }

    /**
     * The running total day by day. [openingMinor] is everything counted before the range starts, and [points] has one
     * point for each day in the range that has entries.
     */
    data class CashFlow(
        override val range: DateRange,
        override val currency: Currency,
        override val unconverted: Map<CurrencyCode, Int>,
        val openingMinor: Long,
        val points: List<BalancePoint>,
    ) : ReportResult {
        val closingMinor: Long get() = points.lastOrNull()?.balanceMinor ?: openingMinor
    }

    /** Lines by date, then by transaction, with a running total that starts from zero. */
    data class Transactions(
        override val range: DateRange,
        override val currency: Currency,
        override val unconverted: Map<CurrencyCode, Int>,
        val lines: List<ReportLine>,
    ) : ReportResult {
        val totalMinor: Long get() = lines.lastOrNull()?.runningMinor ?: 0L
    }
}

/** Works out reports from entries. It is pure, so it is tested without a database. */
object ReportEngine {
    fun run(definition: ReportDefinition, entries: List<ReportEntry>, catalog: ReportCatalog, today: LocalDate): ReportResult {
        val range = definition.period.range(today)
        val target = catalog.currency(definition.currency)
        val counter = Counter(definition.filter, catalog, target)
        return when (definition.type) {
            ReportType.CASH_FLOW -> cashFlow(entries, range, counter, today)
            ReportType.MONTHLY -> monthly(entries, range, counter)
            ReportType.TRANSACTIONS -> transactions(entries, range, counter)
            else -> summary(definition.type, entries, range, counter, catalog)
        }
    }

    private fun summary(type: ReportType, entries: List<ReportEntry>, range: DateRange, counter: Counter, catalog: ReportCatalog): ReportResult.Summary {
        val totals = LinkedHashMap<GroupKey, Long>()
        for (entry in entries) {
            if (entry.date !in range) continue
            val amount = counter.count(entry) ?: continue
            val key = groupOf(type, entry, catalog)
            totals[key] = Math.addExact(totals[key] ?: 0L, amount)
        }
        val groups = totals.map { (key, total) -> SummaryGroup(key, total) }
            .sortedWith(compareByDescending<SummaryGroup> { Math.abs(it.totalMinor) }.thenBy { it.key.toString() })
        return ReportResult.Summary(range, counter.target, counter.unconverted, groups)
    }

    private fun groupOf(type: ReportType, entry: ReportEntry, catalog: ReportCatalog): GroupKey = when (type) {
        ReportType.BY_CATEGORY, ReportType.BY_SUBCATEGORY -> {
            val id = entry.categoryId
            when {
                entry.isTransfer -> GroupKey.Transfers
                id == null -> GroupKey.NoCategory
                type == ReportType.BY_CATEGORY -> GroupKey.Category(catalog.categoryParents[id] ?: id)
                else -> GroupKey.Category(id)
            }
        }
        ReportType.BY_PROJECT, ReportType.BY_SUBPROJECT -> {
            val id = entry.projectId
            when {
                id == null -> GroupKey.NoProject
                type == ReportType.BY_PROJECT -> GroupKey.Project(catalog.projectParents[id] ?: id)
                else -> GroupKey.Project(id)
            }
        }
        ReportType.BY_PAYEE -> entry.payee?.takeIf { it.isNotEmpty() }?.let(GroupKey::Payee) ?: GroupKey.NoPayee
        ReportType.BY_ACCOUNT -> GroupKey.Account(entry.accountId)
        ReportType.BY_CURRENCY -> GroupKey.Currency(catalog.currencyOf(entry.accountId).code)
        ReportType.EXPENSE_INCOME -> if (entry.amountMinor >= 0) GroupKey.Incomes else GroupKey.Expenses
        else -> error("$type is not a summary")
    }

    private fun monthly(entries: List<ReportEntry>, range: DateRange, counter: Counter): ReportResult.Monthly {
        val totals = range.months.associateWithTo(LinkedHashMap()) { 0L }
        for (entry in entries) {
            if (entry.date !in range) continue
            val amount = counter.count(entry) ?: continue
            val month = YearMonth.from(entry.date)
            totals[month] = Math.addExact(totals.getValue(month), amount)
        }
        return ReportResult.Monthly(range, counter.target, counter.unconverted, totals.map { (month, total) -> MonthTotal(month, total) })
    }

    /** A scheduled repetition still waiting on or before [today] is expected tomorrow, as in the old app. */
    private fun cashFlow(entries: List<ReportEntry>, range: DateRange, counter: Counter, today: LocalDate): ReportResult.CashFlow {
        val tomorrow = today.plusDays(1)
        var opening = 0L
        val days = sortedMapOf<LocalDate, Long>()
        for (entry in entries) {
            val date = if (entry.isScheduled && entry.date < tomorrow) tomorrow else entry.date
            if (date > range.end) continue
            val amount = counter.count(entry) ?: continue
            if (date < range.start) {
                opening = Math.addExact(opening, amount)
            } else {
                days[date] = Math.addExact(days[date] ?: 0L, amount)
            }
        }
        var balance = opening
        val points = days.map { (date, amount) ->
            balance = Math.addExact(balance, amount)
            BalancePoint(date, balance)
        }
        return ReportResult.CashFlow(range, counter.target, counter.unconverted, opening, points)
    }

    private val LINE_ORDER = compareBy<ReportEntry>({ it.date }, { it.transactionId.value }, { it.splitId?.value ?: 0L }, { it.received })

    private fun transactions(entries: List<ReportEntry>, range: DateRange, counter: Counter): ReportResult.Transactions {
        var running = 0L
        val lines = entries.asSequence()
            .filter { it.date in range }
            .sortedWith(LINE_ORDER)
            .mapNotNull { entry ->
                val amount = counter.count(entry) ?: return@mapNotNull null
                running = Math.addExact(running, amount)
                ReportLine(entry, amount, running)
            }
            .toList()
        return ReportResult.Transactions(range, counter.target, counter.unconverted, lines)
    }

    /** Decides whether an entry counts, converts it, and keeps track of what could not be converted. */
    private class Counter(private val filter: ReportFilter, private val catalog: ReportCatalog, val target: Currency) {
        val unconverted = sortedMapOf<CurrencyCode, Int>(compareBy { it.value })

        /** The entry's amount in the report's currency, or null if it does not count. */
        fun count(entry: ReportEntry): Long? {
            if (!matches(entry, filter, catalog)) return null
            val source = catalog.currencyOf(entry.accountId)
            val converted = catalog.rates.convert(entry.amountMinor, source, target, entry.date)
            if (converted == null) unconverted[source.code] = (unconverted[source.code] ?: 0) + 1
            return converted
        }
    }

    /** Whether [entry] passes [filter], leaving dates aside. Void entries never count. */
    fun matches(entry: ReportEntry, filter: ReportFilter, catalog: ReportCatalog): Boolean {
        if (entry.status == TransactionStatus.VOID) return false
        if (!inReport(entry.accountId, filter, catalog)) return false
        if (filter.payees.isNotEmpty() && entry.payee.orEmpty() !in filter.payees) return false
        when (filter.transfers) {
            TransferMode.ONLY -> if (!entry.isTransfer) return false
            TransferMode.EXCLUDE -> {
                val other = entry.transferAccountId
                if (other == null) {
                    if (!categoryMatches(entry.categoryId, filter, catalog)) return false
                } else if (filter.choosesCategories || inside(other, filter, catalog)) {
                    return false
                }
            }
            TransferMode.ONLY_OUTSIDE -> {
                val other = entry.transferAccountId ?: return false
                if (inside(other, filter, catalog)) return false
            }
            TransferMode.NEVER -> if (entry.isTransfer || !categoryMatches(entry.categoryId, filter, catalog)) return false
            TransferMode.INCLUDE -> if (!entry.isTransfer && !categoryMatches(entry.categoryId, filter, catalog)) return false
        }
        if (filter.choosesProjects && !projectMatches(entry.projectId, filter, catalog)) return false
        return when (filter.sign) {
            SignFilter.ALL -> true
            SignFilter.EXPENSES -> entry.amountMinor < 0
            SignFilter.INCOMES -> entry.amountMinor >= 0
        }
    }

    /** Whether a transfer to or from [other] stays inside the report, so that its two sides add up to nothing there. */
    private fun inside(other: AccountId, filter: ReportFilter, catalog: ReportCatalog): Boolean =
        filter.insideAccounts?.let { other in it } ?: inReport(other, filter, catalog)

    /** The accounts that pass [filter]'s account and currency filters, all of them known to [catalog]. */
    fun accountsIn(filter: ReportFilter, catalog: ReportCatalog): Set<AccountId> =
        catalog.accountCurrencies.keys.filterTo(mutableSetOf()) { inReport(it, filter, catalog) }

    /** Whether [account] passes the report's account and currency filters. */
    private fun inReport(account: AccountId, filter: ReportFilter, catalog: ReportCatalog): Boolean =
        (filter.accounts.isEmpty() || account in filter.accounts) &&
            (filter.currencies.isEmpty() || catalog.currencyOf(account).code in filter.currencies)

    private fun categoryMatches(id: CategoryId?, filter: ReportFilter, catalog: ReportCatalog): Boolean {
        if (!filter.choosesCategories) return true
        if (id == null) return filter.noCategory
        val parent = catalog.categoryParents[id]
        return filter.categories.any { it.id == id || (it.withChildren && it.id == parent) }
    }

    private fun projectMatches(id: ProjectId?, filter: ReportFilter, catalog: ReportCatalog): Boolean {
        if (id == null) return filter.noProject
        val parent = catalog.projectParents[id]
        return filter.projects.any { it.id == id || (it.withChildren && it.id == parent) }
    }
}
