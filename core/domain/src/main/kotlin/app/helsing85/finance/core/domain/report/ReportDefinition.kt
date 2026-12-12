package app.helsing85.finance.core.domain.report

import app.helsing85.finance.core.model.AccountId
import app.helsing85.finance.core.model.CategoryId
import app.helsing85.finance.core.model.CurrencyCode
import app.helsing85.finance.core.model.ProjectId
import java.time.LocalDate
import java.time.YearMonth

/** The eleven kinds of report. [code] is the stored name, the same as in the old app's database and backups. */
enum class ReportType(val code: String) {
    BY_CATEGORY("PieByCategories"),
    BY_SUBCATEGORY("PieBySubCategories"),
    BY_PROJECT("PieByProjects"),
    BY_SUBPROJECT("PieBySubProjects"),
    BY_PAYEE("PieByPayees"),
    BY_ACCOUNT("PieByAccounts"),
    BY_CURRENCY("PieByCurrencies"),
    EXPENSE_INCOME("PieByExpenseIncome"),
    CASH_FLOW("CashFlow"),
    MONTHLY("MonthlyAnalysis"),
    TRANSACTIONS("TransactionsList"),
    ;

    /** True for the reports that divide entries into groups, shown as a donut. */
    val isSummary: Boolean get() = ordinal <= EXPENSE_INCOME.ordinal

    /** The period a new report of this type starts with. */
    val defaultPeriod: ReportPeriod
        get() = when (this) {
            CASH_FLOW -> ReportPeriod.Days(-35, 35)
            MONTHLY -> ReportPeriod.ThisYear
            else -> ReportPeriod.ThisMonth
        }

    companion object {
        /** Ignores case, and reads anything unknown as [BY_CATEGORY], as the old app does. */
        fun fromCode(code: String?): ReportType = entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: BY_CATEGORY
    }
}

/** An inclusive range of days. */
data class DateRange(val start: LocalDate, val end: LocalDate) {
    init {
        require(start <= end) { "A range must not end before it starts: $start..$end" }
    }

    operator fun contains(date: LocalDate): Boolean = date in start..end

    /** Every month the range touches, in order. */
    val months: List<YearMonth>
        get() = generateSequence(YearMonth.from(start)) { it.plusMonths(1) }.takeWhile { it <= YearMonth.from(end) }.toList()
}

/**
 * A report's dates. Calendar periods and [Days] follow today, so a saved report always shows a current period; only
 * [Custom] keeps fixed dates. [code] is the stored form, the same as the old app's.
 */
sealed interface ReportPeriod {
    fun range(today: LocalDate): DateRange

    val code: String

    data object ThisMonth : ReportPeriod {
        override fun range(today: LocalDate) = YearMonth.from(today).let { DateRange(it.atDay(1), it.atEndOfMonth()) }
        override val code = "M0"
    }

    data object LastMonth : ReportPeriod {
        override fun range(today: LocalDate) = YearMonth.from(today).minusMonths(1).let { DateRange(it.atDay(1), it.atEndOfMonth()) }
        override val code = "M-1"
    }

    data object ThisYear : ReportPeriod {
        override fun range(today: LocalDate) = DateRange(today.withDayOfYear(1), today.withMonth(12).withDayOfMonth(31))
        override val code = "Y0"
    }

    data object LastYear : ReportPeriod {
        override fun range(today: LocalDate) = today.minusYears(1).let { DateRange(it.withDayOfYear(1), it.withMonth(12).withDayOfMonth(31)) }
        override val code = "Y-1"
    }

    /** From [startOffset] to [endOffset] days after today; negative offsets are in the past. */
    data class Days(val startOffset: Int, val endOffset: Int) : ReportPeriod {
        init {
            require(startOffset <= endOffset) { "A range of days must not end before it starts: $startOffset..$endOffset" }
        }

        override fun range(today: LocalDate) = DateRange(today.plusDays(startOffset.toLong()), today.plusDays(endOffset.toLong()))
        override val code get() = "D$startOffset:$endOffset"
    }

    data class Custom(val dates: DateRange) : ReportPeriod {
        override fun range(today: LocalDate) = dates
        override val code get() = "C${dates.start}:${dates.end}"
    }

    companion object {
        private val CUSTOM = Regex("""(?i)C(\d{4}-\d{2}-\d{2}):(\d{4}-\d{2}-\d{2})""")
        private val DAYS = Regex("""(?i)D(-?\d+):(-?\d+)""")

        /** Reads a stored code. Anything unreadable, or a range ending before it starts, is [ThisMonth], as in the old app. */
        fun fromCode(code: String?): ReportPeriod {
            val text = code?.trim().orEmpty()
            when (text.uppercase()) {
                "M0" -> return ThisMonth
                "M-1" -> return LastMonth
                "Y0" -> return ThisYear
                "Y-1" -> return LastYear
            }
            CUSTOM.matchEntire(text)?.let { match ->
                val start = runCatching { LocalDate.parse(match.groupValues[1]) }.getOrNull()
                val end = runCatching { LocalDate.parse(match.groupValues[2]) }.getOrNull()
                if (start != null && end != null && start <= end) return Custom(DateRange(start, end))
            }
            DAYS.matchEntire(text)?.let { match ->
                val start = match.groupValues[1].toIntOrNull()
                val end = match.groupValues[2].toIntOrNull()
                if (start != null && end != null && start <= end) return Days(start, end)
            }
            return ThisMonth
        }
    }
}

enum class SignFilter(val code: String) {
    ALL("All"),
    EXPENSES("Expenses"),
    INCOMES("Incomes"),
    ;

    companion object {
        fun fromCode(code: String?): SignFilter = when {
            code.equals(EXPENSES.code, ignoreCase = true) -> EXPENSES
            code.equals(INCOMES.code, ignoreCase = true) -> INCOMES
            else -> ALL
        }
    }
}

/** How transfers between the user's accounts take part. Each transfer counts twice: once on each side. */
enum class TransferMode {
    /** Transfers count, even when categories are chosen. */
    INCLUDE,

    /**
     * Transfers between two of the report's accounts never count, since they add up to nothing there. A transfer to or
     * from an account outside the report counts as money in or out, but only while no categories are chosen.
     */
    EXCLUDE,

    /** Only transfers count, and chosen categories are ignored. */
    ONLY,

    /**
     * Only transfers to or from accounts outside the report count, the ones [EXCLUDE] keeps; chosen categories are
     * ignored. Tapping a report's Transfers row under [EXCLUDE] opens this.
     */
    ONLY_OUTSIDE,

    /** Transfers never count, whatever their other side. For budgets; report settings do not offer it. */
    NEVER,
}

/** A chosen category or project, with its children if [withChildren]. */
data class Choice<T>(val id: T, val withChildren: Boolean = false)

/**
 * What a report counts. An empty set means everything. [noCategory], [noProject] and an empty string in [payees]
 * choose the entries that have none.
 */
data class ReportFilter(
    val accounts: Set<AccountId> = emptySet(),
    val categories: Set<Choice<CategoryId>> = emptySet(),
    val noCategory: Boolean = false,
    val projects: Set<Choice<ProjectId>> = emptySet(),
    val noProject: Boolean = false,
    val payees: Set<String> = emptySet(),
    val currencies: Set<CurrencyCode> = emptySet(),
    val transfers: TransferMode = TransferMode.INCLUDE,
    val sign: SignFilter = SignFilter.ALL,
    /**
     * The accounts a transfer's other side must be in to be inside the report, for [TransferMode.EXCLUDE] and
     * [TransferMode.ONLY_OUTSIDE]. Null means those [accounts] and [currencies] choose. A report reached by tapping an
     * account or currency row keeps its parent report's, so that its transfers are the ones that row counted.
     */
    val insideAccounts: Set<AccountId>? = null,
) {
    val choosesCategories: Boolean get() = categories.isNotEmpty() || noCategory
    val choosesProjects: Boolean get() = projects.isNotEmpty() || noProject
}

/** Everything a report needs to be shown again: what it is, when, what it counts and in which currency. */
data class ReportDefinition(
    val type: ReportType,
    val period: ReportPeriod = type.defaultPeriod,
    val filter: ReportFilter = ReportFilter(),
    val currency: CurrencyCode,
)
