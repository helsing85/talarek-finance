package app.helsing85.finance.core.model

/** Accounts under one heading of an account picker; a null [name] holds the accounts in no group (Other accounts). */
data class AccountPickGroup(val name: String?, val accountIds: List<Long>)

/** An account as a picker shows it: its name and currency, and whether it is closed. */
data class PickAccount(val id: Long, val name: String, val currencyCode: String, val closed: Boolean = false)

/**
 * What an account picker offers: the [accounts] in the accounts list's order, and, when Settings → Pick accounts by
 * group is on, the [groups] to list them under; empty [groups] means a plain list.
 */
data class AccountPicking(val accounts: List<PickAccount> = emptyList(), val groups: List<AccountPickGroup> = emptyList())
