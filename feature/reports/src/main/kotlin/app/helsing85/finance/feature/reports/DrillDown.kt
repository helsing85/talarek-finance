package app.helsing85.finance.feature.reports

import app.helsing85.finance.core.domain.report.Choice
import app.helsing85.finance.core.domain.report.DateRange
import app.helsing85.finance.core.domain.report.GroupKey
import app.helsing85.finance.core.domain.report.ReportCatalog
import app.helsing85.finance.core.domain.report.ReportDefinition
import app.helsing85.finance.core.domain.report.ReportEngine
import app.helsing85.finance.core.domain.report.ReportFilter
import app.helsing85.finance.core.domain.report.ReportPeriod
import app.helsing85.finance.core.domain.report.ReportType
import app.helsing85.finance.core.domain.report.SignFilter
import app.helsing85.finance.core.domain.report.TransferMode
import java.time.YearMonth

/** A part of a report that can be looked into: a group of a summary, or a month of the monthly analysis. */
sealed interface DrillTarget {
    data class Group(val key: GroupKey) : DrillTarget
    data class Month(val month: YearMonth) : DrillTarget
}

/**
 * Drill-down, as in the old app. A tap opens the subcategories of a category or the subprojects of a project, and
 * otherwise the transactions; [drillChoices] lists what a long press offers. Either way the new report counts only
 * the target, and keeps everything else.
 */
object DrillDown {
    fun tapType(definition: ReportDefinition, target: DrillTarget): ReportType = when {
        target is DrillTarget.Group && target.key is GroupKey.Category && definition.type == ReportType.BY_CATEGORY -> ReportType.BY_SUBCATEGORY
        target is DrillTarget.Group && target.key is GroupKey.Project && definition.type == ReportType.BY_PROJECT -> ReportType.BY_SUBPROJECT
        else -> ReportType.TRANSACTIONS
    }

    /**
     * The reports a long press offers, leaving out those that would show a single group or the same report again.
     * Subcategories and subprojects are offered as on a budget's period, except for a row or report that has none to
     * divide: no category or project, transfers only, or already by subcategory or subproject.
     */
    fun drillChoices(definition: ReportDefinition, target: DrillTarget): List<ReportType> {
        val type = definition.type
        val filter = definition.filter
        val oneCategory = filter.categories.size + (if (filter.noCategory) 1 else 0) == 1 || filter.transfers.onlyTransfers
        val oneProject = filter.projects.size + (if (filter.noProject) 1 else 0) == 1
        val key = (target as? DrillTarget.Group)?.key
        return buildList {
            if (type != ReportType.BY_CATEGORY && type != ReportType.BY_SUBCATEGORY && !oneCategory) add(ReportType.BY_CATEGORY)
            val noCategories = filter.transfers.onlyTransfers || (filter.noCategory && filter.categories.isEmpty()) ||
                key == GroupKey.NoCategory || key == GroupKey.Transfers
            if (type != ReportType.BY_SUBCATEGORY && !noCategories) add(ReportType.BY_SUBCATEGORY)
            if (type != ReportType.BY_PROJECT && type != ReportType.BY_SUBPROJECT && !oneProject) add(ReportType.BY_PROJECT)
            val noProjects = (filter.noProject && filter.projects.isEmpty()) || key == GroupKey.NoProject
            if (type != ReportType.BY_SUBPROJECT && !noProjects) add(ReportType.BY_SUBPROJECT)
            if (type != ReportType.BY_PAYEE && filter.payees.size != 1) add(ReportType.BY_PAYEE)
            if (type != ReportType.BY_ACCOUNT && filter.accounts.size != 1) add(ReportType.BY_ACCOUNT)
            if (type != ReportType.BY_CURRENCY && filter.currencies.size != 1) add(ReportType.BY_CURRENCY)
            if (type != ReportType.EXPENSE_INCOME && filter.sign == SignFilter.ALL) add(ReportType.EXPENSE_INCOME)
            if (type != ReportType.MONTHLY) add(ReportType.MONTHLY)
            add(ReportType.TRANSACTIONS)
        }
    }

    /** [definition] limited to [target] and shown as [type]. A monthly analysis starts over with its own period. */
    fun drill(definition: ReportDefinition, target: DrillTarget, type: ReportType, catalog: ReportCatalog): ReportDefinition {
        val narrowed = when (target) {
            is DrillTarget.Month -> definition.copy(period = ReportPeriod.Custom(DateRange(target.month.atDay(1), target.month.atEndOfMonth())))
            is DrillTarget.Group -> definition.copy(filter = narrow(definition.filter, target.key, catalog))
        }
        val period = if (type == ReportType.MONTHLY || type == ReportType.CASH_FLOW) type.defaultPeriod else narrowed.period
        return narrowed.copy(type = type, period = period)
    }

    /** Narrowing the accounts would turn transfers between them into outside ones; keep the parent's inside instead. */
    private fun keepInside(filter: ReportFilter, catalog: ReportCatalog): ReportFilter = when {
        filter.insideAccounts != null -> filter
        filter.transfers == TransferMode.EXCLUDE || filter.transfers == TransferMode.ONLY_OUTSIDE ->
            filter.copy(insideAccounts = ReportEngine.accountsIn(filter, catalog))
        else -> filter
    }

    private val TransferMode.onlyTransfers: Boolean get() = this == TransferMode.ONLY || this == TransferMode.ONLY_OUTSIDE

    private fun narrow(filter: ReportFilter, key: GroupKey, catalog: ReportCatalog): ReportFilter = when (key) {
        is GroupKey.Category -> {
            // Children of this category chosen earlier stay chosen; otherwise it is the category with its children.
            val chosenChildren = filter.categories.filter { catalog.categoryParents[it.id] == key.id }.map { Choice(it.id) }.toSet()
            val categories = if (filter.categories.any { it.id == key.id } || chosenChildren.isEmpty()) {
                setOf(Choice(key.id, withChildren = true))
            } else {
                chosenChildren
            }
            filter.copy(categories = categories, noCategory = false, transfers = TransferMode.EXCLUDE)
        }
        GroupKey.NoCategory -> filter.copy(categories = emptySet(), noCategory = true, transfers = TransferMode.EXCLUDE)
        // Under Leave out the row holds only transfers with accounts outside the report, so its list does too.
        GroupKey.Transfers -> filter.copy(
            categories = emptySet(),
            noCategory = false,
            transfers = if (filter.transfers == TransferMode.EXCLUDE || filter.transfers == TransferMode.ONLY_OUTSIDE) TransferMode.ONLY_OUTSIDE else TransferMode.ONLY,
        )
        is GroupKey.Project -> {
            val chosenChildren = filter.projects.filter { catalog.projectParents[it.id] == key.id }.map { Choice(it.id) }.toSet()
            val projects = if (filter.projects.any { it.id == key.id } || chosenChildren.isEmpty()) {
                setOf(Choice(key.id, withChildren = true))
            } else {
                chosenChildren
            }
            filter.copy(projects = projects, noProject = false)
        }
        GroupKey.NoProject -> filter.copy(projects = emptySet(), noProject = true)
        is GroupKey.Payee -> filter.copy(payees = setOf(key.name))
        GroupKey.NoPayee -> filter.copy(payees = setOf(""))
        is GroupKey.Account -> keepInside(filter, catalog).copy(accounts = setOf(key.id))
        is GroupKey.Currency -> keepInside(filter, catalog).copy(currencies = setOf(key.code))
        GroupKey.Expenses -> filter.copy(sign = SignFilter.EXPENSES)
        GroupKey.Incomes -> filter.copy(sign = SignFilter.INCOMES)
    }
}
