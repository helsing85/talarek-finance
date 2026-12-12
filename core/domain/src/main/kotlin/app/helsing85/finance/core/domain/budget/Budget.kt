package app.helsing85.finance.core.domain.budget

import app.helsing85.finance.core.domain.report.DateRange
import app.helsing85.finance.core.domain.report.ReportCatalog
import app.helsing85.finance.core.domain.report.ReportEngine
import app.helsing85.finance.core.domain.report.ReportEntry
import app.helsing85.finance.core.domain.report.ReportFilter
import app.helsing85.finance.core.domain.report.TransferMode
import app.helsing85.finance.core.domain.schedule.Ending
import app.helsing85.finance.core.domain.schedule.Repeat
import app.helsing85.finance.core.domain.schedule.next
import app.helsing85.finance.core.model.BudgetId
import app.helsing85.finance.core.model.CurrencyCode
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth

/**
 * A planned amount for each period of a repeating rule. [plannedMinor] is in [currency]'s minor units and keeps the
 * old app's sign: negative for an expense budget, positive for an income one. [filter] chooses what counts, by
 * account, category and project only; transfers never count, as in the old app.
 */
data class Budget(
    val id: BudgetId,
    val name: String,
    val currency: CurrencyCode,
    val plannedMinor: Long,
    val start: LocalDate,
    val repeat: Repeat,
    val ending: Ending = Ending.Never,
    val description: String? = null,
    val filter: ReportFilter = ReportFilter(),
) {
    /** What spending counts: [filter] with transfers left out, whatever it says about them. */
    val countedFilter: ReportFilter get() = filter.copy(transfers = TransferMode.NEVER, payees = emptySet(), currencies = emptySet())

    /**
     * Every period in order, each from one repetition of the rule to the day before the next. Endless unless [ending]
     * stops it, so callers take what they need.
     *
     * As in the old app, the first period always exists for a repeating budget; [Ending.After] allows that many
     * periods, at least one; and [Ending.On] allows each period starting on or before its date, without cutting the
     * last one short. A budget repeated [Repeat.Once] has one period up to the end date, or none without one.
     */
    fun periods(firstDayOfWeek: DayOfWeek): Sequence<DateRange> = sequence {
        if (repeat == Repeat.Once) {
            val end = (ending as? Ending.On)?.date ?: return@sequence
            if (end >= start) yield(DateRange(start, end))
            return@sequence
        }
        var from = start
        var number = 1
        while (true) {
            val next = repeat.next(from, firstDayOfWeek) ?: return@sequence
            yield(DateRange(from, next.minusDays(1)))
            number++
            val ended = when (ending) {
                Ending.Never -> false
                is Ending.After -> ending.count < number
                is Ending.On -> ending.date < next
            }
            if (ended) return@sequence
            from = next
        }
    }

    /** The periods that share at least a day with [range]. */
    fun periodsIn(range: DateRange, firstDayOfWeek: DayOfWeek): List<DateRange> =
        periods(firstDayOfWeek).takeWhile { it.start <= range.end }.filter { it.end >= range.start }.toList()
}

/** What the budget list shows: the old app's filter, by the periods it picks. [code] is the stored setting. */
enum class BudgetView(val code: String) {
    /** Every period up to today; a budget that has not started shows its first. */
    ALL("All"),

    /** The periods holding today. */
    CURRENT("Actual"),
    THIS_MONTH("CurrentMonth"),
    THIS_YEAR("CurrentYear"),
    LAST_MONTH("LastMonth"),
    LAST_YEAR("LastYear"),
    NEXT_MONTH("NextMonth"),
    NEXT_YEAR("NextYear"),
    ;

    /** The periods of [budget] to show on [today]. */
    fun periods(budget: Budget, today: LocalDate, firstDayOfWeek: DayOfWeek): List<DateRange> = when (this) {
        ALL -> budget.periods(firstDayOfWeek).takeWhile { it.start <= today }.toList()
            .ifEmpty { listOfNotNull(budget.periods(firstDayOfWeek).firstOrNull()) }
        else -> budget.periodsIn(range(today), firstDayOfWeek)
    }

    private fun range(today: LocalDate): DateRange {
        val month = YearMonth.from(today)
        fun month(offset: Long) = month.plusMonths(offset).let { DateRange(it.atDay(1), it.atEndOfMonth()) }
        fun year(offset: Long) = today.plusYears(offset).let { DateRange(it.withDayOfYear(1), it.withMonth(12).withDayOfMonth(31)) }
        return when (this) {
            CURRENT -> DateRange(today, today)
            THIS_MONTH -> month(0)
            LAST_MONTH -> month(-1)
            NEXT_MONTH -> month(1)
            THIS_YEAR -> year(0)
            LAST_YEAR -> year(-1)
            NEXT_YEAR -> year(1)
            ALL -> error("All has no single range")
        }
    }

    companion object {
        /** Anything unknown is [CURRENT], the old app's default. */
        fun fromCode(code: String?): BudgetView = entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: CURRENT
    }
}

/** One period of a budget with what counted in it, in the budget's currency. */
data class BudgetPeriod(val range: DateRange, val actualMinor: Long)

/**
 * A budget's chosen periods worked out. [unconverted] counts per currency the entries left out for want of a rate, as
 * in reports; the old app counted them one to one.
 */
data class BudgetResult(val budget: Budget, val periods: List<BudgetPeriod>, val unconverted: Map<CurrencyCode, Int>)

object BudgetEngine {
    /**
     * What counts in each of [periods], which must be in order and must not overlap. [entries] must include the
     * scheduled repetitions up to the last period's end. Void entries never count; the old app counted them.
     */
    fun run(budget: Budget, periods: List<DateRange>, entries: List<ReportEntry>, catalog: ReportCatalog): BudgetResult {
        val totals = LongArray(periods.size)
        val unconverted = sortedMapOf<CurrencyCode, Int>(compareBy { it.value })
        if (periods.isNotEmpty()) {
            val first = periods.first().start
            val last = periods.last().end
            val target = catalog.currency(budget.currency)
            val filter = budget.countedFilter
            for (entry in entries) {
                if (entry.date < first || entry.date > last) continue
                val index = periodOf(periods, entry.date)
                if (index < 0) continue
                if (!ReportEngine.matches(entry, filter, catalog)) continue
                val source = catalog.currencyOf(entry.accountId)
                val converted = catalog.rates.convert(entry.amountMinor, source, target, entry.date)
                if (converted == null) {
                    unconverted[source.code] = (unconverted[source.code] ?: 0) + 1
                } else {
                    totals[index] = Math.addExact(totals[index], converted)
                }
            }
        }
        return BudgetResult(budget, periods.mapIndexed { i, range -> BudgetPeriod(range, totals[i]) }, unconverted)
    }

    /** The index of the period holding [date], or -1 when it falls between them. */
    private fun periodOf(periods: List<DateRange>, date: LocalDate): Int {
        var low = 0
        var high = periods.size - 1
        while (low <= high) {
            val middle = (low + high) ushr 1
            val range = periods[middle]
            when {
                date < range.start -> high = middle - 1
                date > range.end -> low = middle + 1
                else -> return middle
            }
        }
        return -1
    }
}
