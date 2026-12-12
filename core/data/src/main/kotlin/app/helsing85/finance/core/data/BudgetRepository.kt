package app.helsing85.finance.core.data

import androidx.room3.withWriteTransaction
import app.helsing85.finance.core.database.BudgetElementEntity
import app.helsing85.finance.core.database.BudgetEntity
import app.helsing85.finance.core.database.TalarekDatabase
import app.helsing85.finance.core.domain.budget.Budget
import app.helsing85.finance.core.domain.budget.BudgetEngine
import app.helsing85.finance.core.domain.budget.BudgetResult
import app.helsing85.finance.core.domain.budget.BudgetView
import app.helsing85.finance.core.domain.report.Choice
import app.helsing85.finance.core.domain.report.ReportFilter
import app.helsing85.finance.core.domain.report.TransferMode
import app.helsing85.finance.core.domain.schedule.Ending
import app.helsing85.finance.core.domain.schedule.Repeat
import app.helsing85.finance.core.model.AccountId
import app.helsing85.finance.core.model.BudgetId
import app.helsing85.finance.core.model.CategoryId
import app.helsing85.finance.core.model.CurrencyCode
import app.helsing85.finance.core.model.ProjectId
import java.time.DayOfWeek
import java.time.LocalDate
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest

/*
 * Budget elements keep the old app's encoding, so that budgets pass through its backups both ways: element A is an
 * account, C a category and P a project, each by id, with sub-elements for a category's or project's children;
 * category 0 and project 0 mean none. The old app ignores any other element, and so does Talarek. A category -1
 * (transfers) is kept as a chosen category that nothing has, since transfers never count in a budget.
 */
private const val ACCOUNT = "A"
private const val CATEGORY = "C"
private const val PROJECT = "P"
private const val NONE = 0L

enum class BudgetProblem {
    NAME_BLANK,

    /** Another budget has this name, compared without regard to case. */
    NAME_TAKEN,

    /** A budget of nothing would show every period as over or met; the old app refuses it too. */
    AMOUNT_ZERO,
}

sealed interface BudgetSaveResult {
    data class Saved(val id: BudgetId) : BudgetSaveResult

    /** Nothing was written. */
    data class Refused(val problem: BudgetProblem) : BudgetSaveResult
}

/** The element rows of [budget], before they get its id. */
fun encodeBudgetElements(budget: Budget): List<BudgetElementEntity> {
    val filter = budget.filter
    val rows = mutableListOf<BudgetElementEntity>()
    fun add(element: String, id: Long, withChildren: Boolean = false) {
        rows += BudgetElementEntity(budgetId = 0, elementId = id, element = element, includeSubElements = withChildren && id > 0)
    }
    filter.accounts.sortedBy { it.value }.forEach { add(ACCOUNT, it.value) }
    if (filter.noCategory) add(CATEGORY, NONE)
    filter.categories.sortedBy { it.id.value }.forEach { add(CATEGORY, it.id.value, it.withChildren) }
    if (filter.noProject) add(PROJECT, NONE)
    filter.projects.sortedBy { it.id.value }.forEach { add(PROJECT, it.id.value, it.withChildren) }
    return rows
}

/** A stored budget. [mainCurrency] stands in when none was stored; the old app could not show such a budget. */
fun decodeBudget(entity: BudgetEntity, elements: List<BudgetElementEntity>, mainCurrency: CurrencyCode): Budget {
    fun of(code: String) = elements.filter { it.element.equals(code, ignoreCase = true) }
    val categories = of(CATEGORY)
    val projects = of(PROJECT)
    return Budget(
        id = BudgetId(entity.id),
        name = entity.name,
        currency = entity.currencyCode?.let { runCatching { CurrencyCode(it) }.getOrNull() } ?: mainCurrency,
        plannedMinor = entity.amountMinor,
        start = entity.date,
        repeat = Repeat.fromCode(entity.pattern),
        ending = Ending.fromCode(entity.ends),
        description = entity.description,
        filter = ReportFilter(
            accounts = of(ACCOUNT).map { AccountId(it.elementId) }.toSet(),
            categories = categories.filter { it.elementId != NONE }.map { Choice(CategoryId(it.elementId), it.includeSubElements) }.toSet(),
            noCategory = categories.any { it.elementId == NONE },
            projects = projects.filter { it.elementId != NONE }.map { Choice(ProjectId(it.elementId), it.includeSubElements) }.toSet(),
            noProject = projects.any { it.elementId == NONE },
            transfers = TransferMode.NEVER,
        ),
    )
}

/**
 * Budgets, and what they counted. [firstDayOfWeek] decides weekly patterns with days, as for schedules.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class BudgetRepository(
    private val holder: DatabaseHolder,
    private val firstDayOfWeek: () -> DayOfWeek = ::localeWeekStart,
) {
    val weekStart: DayOfWeek get() = firstDayOfWeek()

    /** Every budget by name. */
    fun budgets(): Flow<List<Budget>> = holder.database.filterNotNull().flatMapLatest { db ->
        val dao = db.budgetDao()
        combine(dao.budgets(), dao.elements()) { budgets, elements ->
            val mainCurrency = db.mainCurrency()
            val byBudget = elements.groupBy { it.budgetId }
            budgets.map { decodeBudget(it, byBudget[it.id].orEmpty(), mainCurrency) }
        }
    }

    suspend fun budget(id: BudgetId): Budget? = holder.withDatabase { db ->
        val dao = db.budgetDao()
        dao.budget(id.value)?.let { decodeBudget(it, dao.elementsOf(it.id), db.mainCurrency()) }
    }

    /** Writes [budget] with its elements, all or nothing. [BudgetId.NEW] adds one. */
    suspend fun save(budget: Budget): BudgetSaveResult = holder.withDatabase { db ->
        db.withWriteTransaction {
            val dao = db.budgetDao()
            val name = budget.name.trim()
            when {
                name.isEmpty() -> return@withWriteTransaction BudgetSaveResult.Refused(BudgetProblem.NAME_BLANK)
                budget.plannedMinor == 0L -> return@withWriteTransaction BudgetSaveResult.Refused(BudgetProblem.AMOUNT_ZERO)
                dao.allBudgets().any { it.id != budget.id.value && it.name.equals(name, ignoreCase = true) } ->
                    return@withWriteTransaction BudgetSaveResult.Refused(BudgetProblem.NAME_TAKEN)
            }
            val entity = BudgetEntity(
                id = budget.id.value,
                name = name,
                currencyCode = budget.currency.value,
                amountMinor = budget.plannedMinor,
                date = budget.start,
                pattern = budget.repeat.code,
                ends = budget.ending.code,
                description = budget.description?.takeIf { it.isNotBlank() },
            )
            val id = if (budget.id != BudgetId.NEW && dao.budget(budget.id.value) != null) {
                dao.update(entity)
                dao.deleteElementsOf(budget.id.value)
                budget.id.value
            } else {
                dao.insert(entity.copy(id = 0))
            }
            dao.insertElements(encodeBudgetElements(budget).map { it.copy(budgetId = id) })
            BudgetSaveResult.Saved(BudgetId(id))
        }
    }

    suspend fun delete(id: BudgetId) {
        holder.withDatabase { db -> db.withWriteTransaction { db.budgetDao().delete(id.value) } }
    }
}

/** Works out [budgets] for [view] from [data], reading the scheduled repetitions once up to the latest period's end. */
fun results(budgets: List<Budget>, data: ReportData, view: BudgetView, today: LocalDate, firstDayOfWeek: DayOfWeek): List<BudgetResult> {
    val chosen = budgets.map { it to view.periods(it, today, firstDayOfWeek) }
    val last = chosen.mapNotNull { (_, periods) -> periods.lastOrNull()?.end }.maxOrNull() ?: return chosen.map { (budget, _) ->
        BudgetResult(budget, emptyList(), emptyMap())
    }
    val entries = data.entriesThrough(last)
    return chosen.map { (budget, periods) -> BudgetEngine.run(budget, periods, entries, data.catalog) }
}

private suspend fun TalarekDatabase.mainCurrency(): CurrencyCode = reportDao().mainCurrency()?.let(::CurrencyCode) ?: CurrencyCode("PLN")
