package app.helsing85.finance.feature.reports.budgets

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.helsing85.finance.core.data.BudgetRepository
import app.helsing85.finance.core.data.ReportData
import app.helsing85.finance.core.data.ReportRepository
import app.helsing85.finance.core.data.results
import app.helsing85.finance.core.domain.budget.Budget
import app.helsing85.finance.core.domain.budget.BudgetView
import app.helsing85.finance.core.domain.report.DateRange
import app.helsing85.finance.core.domain.report.ReportDefinition
import app.helsing85.finance.core.domain.report.ReportPeriod
import app.helsing85.finance.core.domain.report.ReportType
import app.helsing85.finance.core.domain.schedule.Repeat
import app.helsing85.finance.core.model.BudgetId
import app.helsing85.finance.feature.reports.ReportSpec
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.DayOfWeek
import java.time.LocalDate
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@Immutable
data class PeriodRow(val range: DateRange, val actualMinor: Long, val holdsToday: Boolean)

/** A budget with the periods the chosen view shows. [budget] is kept to open its reports. */
@Immutable
data class BudgetCard(
    val budget: Budget,
    val exponent: Int,
    val periods: List<PeriodRow>,
    /** Currencies of entries left out for want of a rate. */
    val unconverted: List<String>,
) {
    val id: Long get() = budget.id.value
    val name: String get() = budget.name
    val currency: String get() = budget.currency.value
    val plannedMinor: Long get() = budget.plannedMinor
    val repeat: Repeat get() = budget.repeat

    /** The report of [type] over [period], counting what the budget counts. */
    fun report(period: DateRange, type: ReportType): ReportSpec =
        ReportSpec.of(ReportDefinition(type, ReportPeriod.Custom(period), budget.countedFilter, budget.currency))
}

sealed interface BudgetsUiState {
    data object Loading : BudgetsUiState

    /** [cards] leaves out budgets with no period in [view]; [budgetCount] counts them all. */
    @Immutable
    data class Ready(val view: BudgetView, val cards: List<BudgetCard>, val budgetCount: Int) : BudgetsUiState
}

@HiltViewModel
class BudgetsViewModel @Inject constructor(
    private val budgets: BudgetRepository,
    reports: ReportRepository,
) : ViewModel() {
    /** Always the current periods at first, as the user asked (2026-11-20); another view is a choice for this visit only. */
    private val view = kotlinx.coroutines.flow.MutableStateFlow(BudgetView.CURRENT)

    val state: StateFlow<BudgetsUiState> = combine(budgets.budgets(), reports.data(), view) { list, data, view ->
        budgetsState(list, data, view, LocalDate.now(), budgets.weekStart)
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), BudgetsUiState.Loading)

    fun choose(view: BudgetView) {
        this.view.value = view
    }

    fun delete(id: Long) {
        viewModelScope.launch { budgets.delete(BudgetId(id)) }
    }
}

internal fun budgetsState(list: List<Budget>, data: ReportData, view: BudgetView, today: LocalDate, weekStart: DayOfWeek): BudgetsUiState.Ready {
    val cards = results(list, data, view, today, weekStart).filter { it.periods.isNotEmpty() }.map { result ->
        BudgetCard(
            budget = result.budget,
            exponent = data.catalog.currencies[result.budget.currency]?.exponent ?: 2,
            periods = result.periods.map { PeriodRow(it.range, it.actualMinor, today in it.range) },
            unconverted = result.unconverted.keys.map { it.value },
        )
    }
    return BudgetsUiState.Ready(view, cards, list.size)
}

/** How a period stands against its plan, read the same way for expense and income budgets. */
internal data class Standing(
    /** What counted, with the plan's sign taken off: spending is positive in an expense budget. */
    val shownMinor: Long,
    val plannedMinor: Long,
    /** From 0 to 1, for the bar. */
    val progress: Float,
    /** How far from the plan, never negative. */
    val gapMinor: Long,
    /** An expense budget went past its plan. */
    val over: Boolean,
    /** An income budget reached its plan. */
    val reached: Boolean,
)

internal fun standing(actualMinor: Long, plannedMinor: Long): Standing {
    val sign = if (plannedMinor < 0) -1 else 1
    val shown = actualMinor * sign
    val planned = plannedMinor * sign
    val progress = if (planned == 0L) 0f else (shown.toDouble() / planned).coerceIn(0.0, 1.0).toFloat()
    val expense = plannedMinor < 0
    return Standing(
        shownMinor = shown,
        plannedMinor = planned,
        progress = progress,
        gapMinor = Math.abs(planned - shown),
        over = expense && shown > planned,
        reached = !expense && shown >= planned,
    )
}
