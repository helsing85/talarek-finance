package app.helsing85.finance.feature.accounts

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

@Serializable
data object AccountsRouteKey : NavKey

/** Opens the account editor on [accountId], or on a new account when it is null. */
@Serializable
data class AccountEditorRouteKey(val accountId: Long? = null) : NavKey

/** Every account in one place, to edit, order and delete; from Settings. */
@Serializable
data object ManageAccountsRouteKey : NavKey

@Serializable
enum class CatalogKind { GROUPS, CATEGORIES, PROJECTS }

@Serializable
data class CatalogRouteKey(val kind: CatalogKind) : NavKey

@Serializable
data object PayeesRouteKey : NavKey

@Serializable
data object MemosRouteKey : NavKey

@Serializable
data object RatesRouteKey : NavKey
