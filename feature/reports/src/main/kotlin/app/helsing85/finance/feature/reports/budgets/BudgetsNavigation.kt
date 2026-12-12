package app.helsing85.finance.feature.reports.budgets

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

@Serializable
data object BudgetsRouteKey : NavKey

/** A new budget without [budgetId]. */
@Serializable
data class BudgetEditorRouteKey(val budgetId: Long? = null) : NavKey
