package app.helsing85.finance.feature.reports.budgets

import androidx.compose.runtime.Immutable
import app.helsing85.finance.core.domain.AmountInput
import app.helsing85.finance.core.domain.budget.Budget
import app.helsing85.finance.core.domain.parseAmount
import app.helsing85.finance.core.domain.report.Choice
import app.helsing85.finance.core.domain.report.ReportFilter
import app.helsing85.finance.core.domain.report.TransferMode
import app.helsing85.finance.core.domain.schedule.Ending
import app.helsing85.finance.core.domain.schedule.Repeat
import app.helsing85.finance.core.model.AccountId
import app.helsing85.finance.core.model.BudgetId
import app.helsing85.finance.core.model.CategoryId
import app.helsing85.finance.core.model.Currency
import app.helsing85.finance.core.model.ProjectId
import app.helsing85.finance.core.model.toDecimal
import java.time.LocalDate

/** The units the editor offers, as the old app's: a budget repeats by days, weeks or months. */
enum class RepeatUnit { DAYS, WEEKS, MONTHS }

enum class EndKind { NEVER, AFTER, ON }

enum class DraftProblem { NAME_BLANK, NAME_TAKEN, AMOUNT_EMPTY, AMOUNT_INVALID, AMOUNT_ZERO, STEP_INVALID, COUNT_INVALID }

/**
 * A budget as the editor holds it, with typed numbers still as text. [stored] is the repeat a stored budget had: kept
 * as it was, weekdays and all, while the unit and step shown for it stay unchanged.
 */
@Immutable
data class BudgetDraft(
    val id: Long? = null,
    val name: String = "",
    val expense: Boolean = true,
    val amountText: String = "",
    val currency: Currency,
    val start: LocalDate,
    val unit: RepeatUnit = RepeatUnit.MONTHS,
    val stepText: String = "1",
    val stored: Repeat? = null,
    val endKind: EndKind = EndKind.NEVER,
    val countText: String = "1",
    val endDate: LocalDate = start,
    val description: String = "",
    val accounts: Set<AccountId> = emptySet(),
    val categories: Set<Choice<CategoryId>> = emptySet(),
    val noCategory: Boolean = false,
    val projects: Set<Choice<ProjectId>> = emptySet(),
    val noProject: Boolean = false,
) {
    val problems: Set<DraftProblem>
        get() = buildSet {
            if (name.isBlank()) add(DraftProblem.NAME_BLANK)
            when (val amount = parseAmount(amountText, currency)) {
                AmountInput.Empty -> add(DraftProblem.AMOUNT_EMPTY)
                is AmountInput.Valid -> if (amount.minor == 0L) add(DraftProblem.AMOUNT_ZERO)
                else -> add(DraftProblem.AMOUNT_INVALID)
            }
            if (step == null) add(DraftProblem.STEP_INVALID)
            if (endKind == EndKind.AFTER && count == null) add(DraftProblem.COUNT_INVALID)
        }

    private val step: Int? get() = stepText.trim().toIntOrNull()?.takeIf { it in 1..9999 }

    private val count: Int? get() = countText.trim().toIntOrNull()?.takeIf { it in 1..9999 }

    val repeat: Repeat?
        get() {
            val step = step ?: return null
            stored?.let { if (it.unitAndStep() == unit to step) return it }
            return when (unit) {
                RepeatUnit.DAYS -> Repeat.Days(step)
                RepeatUnit.WEEKS -> Repeat.Weeks(step)
                RepeatUnit.MONTHS -> Repeat.Months(step)
            }
        }

    /** The budget to save, or null while [problems] has anything. */
    fun toBudget(): Budget? {
        if (problems.isNotEmpty()) return null
        val minor = (parseAmount(amountText, currency) as AmountInput.Valid).minor
        return Budget(
            id = id?.let(::BudgetId) ?: BudgetId.NEW,
            name = name.trim(),
            currency = currency.code,
            plannedMinor = if (expense) -minor else minor,
            start = start,
            repeat = repeat!!,
            ending = when (endKind) {
                EndKind.NEVER -> Ending.Never
                EndKind.AFTER -> Ending.After(count!!)
                EndKind.ON -> Ending.On(endDate)
            },
            description = description.trim().takeIf { it.isNotEmpty() },
            filter = ReportFilter(
                accounts = accounts,
                categories = categories,
                noCategory = noCategory,
                projects = projects,
                noProject = noProject,
                transfers = TransferMode.NEVER,
            ),
        )
    }

    companion object {
        fun of(budget: Budget, currency: Currency): BudgetDraft {
            val (unit, step) = budget.repeat.unitAndStep()
            val ending = budget.ending
            return BudgetDraft(
                id = budget.id.value,
                name = budget.name,
                expense = budget.plannedMinor <= 0,
                amountText = app.helsing85.finance.core.domain.typedDecimal(currency.toDecimal(Math.abs(budget.plannedMinor))),
                currency = currency,
                start = budget.start,
                unit = unit,
                stepText = step.toString(),
                stored = budget.repeat,
                endKind = when (ending) {
                    Ending.Never -> EndKind.NEVER
                    is Ending.After -> EndKind.AFTER
                    is Ending.On -> EndKind.ON
                },
                countText = ((ending as? Ending.After)?.count ?: 1).toString(),
                endDate = (ending as? Ending.On)?.date ?: budget.start,
                description = budget.description.orEmpty(),
                accounts = budget.filter.accounts,
                categories = budget.filter.categories,
                noCategory = budget.filter.noCategory,
                projects = budget.filter.projects,
                noProject = budget.filter.noProject,
            )
        }

        /** A new expense budget, monthly from the first of this month. */
        fun new(currency: Currency, today: LocalDate) = BudgetDraft(currency = currency, start = today.withDayOfMonth(1))
    }
}

/** How the editor shows a stored repeat. Once has no unit of its own and shows as every month until changed. */
private fun Repeat.unitAndStep(): Pair<RepeatUnit, Int> = when (this) {
    Repeat.Once -> RepeatUnit.MONTHS to 1
    is Repeat.Days -> RepeatUnit.DAYS to step
    is Repeat.Weeks -> RepeatUnit.WEEKS to step
    is Repeat.Months -> RepeatUnit.MONTHS to step
}

