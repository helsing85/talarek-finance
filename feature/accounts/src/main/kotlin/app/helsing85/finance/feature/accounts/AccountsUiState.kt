package app.helsing85.finance.feature.accounts

import androidx.compose.runtime.Immutable

@Immutable
data class AccountItem(
    val id: Long,
    val name: String,
    val type: String,
    val currencyCode: String,
    val exponent: Int,
    val balanceMinor: Long,
    /** Shown under the name, as in the old app; blank shows nothing. */
    val description: String? = null,
    /** Shown dimmed in its groups, and never counted in a total. */
    val closed: Boolean = false,
    /** A schedule entered from it has a reminder that has started; a bell on its icon. Never on a closed account. */
    val reminderDue: Boolean = false,
)

/** A total in the default currency. [missing] names currencies left out for want of a rate into it. */
@Immutable
data class Total(val currencyCode: String, val exponent: Int, val minor: Long, val missing: List<String> = emptyList())

/** A list section. A null [name] means accounts in no group. Its total counts its open accounts only. */
@Immutable
data class AccountSection(
    val name: String?,
    val accounts: List<AccountItem>,
    val total: Total,
)

/** One tab of the accounts list: its sections and the total of its open accounts, each counted once. */
@Immutable
data class AccountScreen(val name: String, val sections: List<AccountSection>, val total: Total)

sealed interface AccountsUiState {
    data object Loading : AccountsUiState

    data object Empty : AccountsUiState

    @Immutable
    data class Ready(
        val sections: List<AccountSection>,
        val total: Total,
        /** Every currency an account uses, to choose the default from. */
        val currencies: List<String> = listOf(total.currencyCode),
        val showClosed: Boolean = true,
        /** Whether there are closed accounts to show or hide at all. */
        val hasClosed: Boolean = false,
        /** The tabs, with two or more main screens set; otherwise empty, and [sections] is the whole list. */
        val screens: List<AccountScreen> = emptyList(),
        /** The tab shown, kept between starts. */
        val tab: Int = 0,
    ) : AccountsUiState
}
