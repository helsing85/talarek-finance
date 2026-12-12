package app.helsing85.finance.feature.reports.budgets

import app.helsing85.finance.core.domain.budget.Budget
import app.helsing85.finance.core.domain.budget.BudgetView
import app.helsing85.finance.core.domain.report.Choice
import app.helsing85.finance.core.domain.report.ReportFilter
import app.helsing85.finance.core.domain.schedule.Repeat
import app.helsing85.finance.core.model.BudgetId
import app.helsing85.finance.core.model.CategoryId
import app.helsing85.finance.core.model.CurrencyCode
import app.helsing85.finance.feature.reports.SampleReports
import java.time.DayOfWeek
import java.time.LocalDate

/** Made-up budgets over the made-up report data. */
object SampleBudgets {
    private val pln = CurrencyCode("PLN")

    private fun budget(id: Long, name: String, planned: Long, repeat: Repeat, vararg categories: Long, withChildren: Boolean = false) = Budget(
        BudgetId(id), name, pln, planned, LocalDate.of(2026, 1, 1), repeat,
        filter = ReportFilter(categories = categories.map { Choice(CategoryId(it), withChildren) }.toSet()),
    )

    val budgets = listOf(
        budget(1, "Eating out", -25_000, Repeat.Months(1), SampleReports.RESTAURANTS),
        budget(2, "Food", -120_000, Repeat.Months(1), SampleReports.FOOD, withChildren = true),
        budget(3, "Salary", 9_600_000, Repeat.Months(12), SampleReports.SALARY),
    )

    fun state(view: BudgetView): BudgetsUiState.Ready = budgetsState(budgets, SampleReports.data, view, SampleReports.today, DayOfWeek.MONDAY)

    fun editor(budget: Budget? = budgets[1]): BudgetEditorUiState {
        val currency = SampleReports.data.catalog.currency(pln)
        val draft = budget?.let { BudgetDraft.of(it, currency) } ?: BudgetDraft.new(currency, SampleReports.today)
        return BudgetEditorUiState(draft, SampleReports.data.labels, SampleReports.data.catalog.currencies.values.sortedBy { it.code.value })
    }
}
