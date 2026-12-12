package app.helsing85.finance.feature.widgets

import app.helsing85.finance.core.database.AccountOverviewRow

/** One account on the balance widget, with its balance today in its own currency. */
data class BalanceLine(
    val accountId: Long,
    val name: String,
    val currencyCode: String,
    val exponent: Int,
    val balanceMinor: Long,
)

/**
 * The chosen accounts in the account list's order. A deleted account drops out; a closed one stays while chosen, since
 * someone chose it.
 */
fun balanceLines(accounts: List<AccountOverviewRow>, chosen: Set<Long>): List<BalanceLine> =
    accounts.filter { it.id in chosen }.map { BalanceLine(it.id, it.name, it.currencyCode, it.exponent, it.balanceMinor) }

/** What a new-transaction widget shows. */
sealed interface QuickAddFace {
    data class Account(val accountId: Long, val name: String, val color: Int) : QuickAddFace

    /** The account is gone: the widget turns grey, shows "?" and opens the account list. */
    data object Missing : QuickAddFace
}

/** Grey, for a widget whose account is gone. */
const val MISSING_ACCOUNT_COLOR: Int = 0xFF9E9E9E.toInt()

fun quickAddFace(accounts: List<AccountOverviewRow>, accountId: Long?, color: Int?): QuickAddFace {
    val account = accounts.firstOrNull { it.id == accountId } ?: return QuickAddFace.Missing
    return QuickAddFace.Account(account.id, account.name, color ?: defaultWidgetColor(accounts, account.id))
}

/**
 * The color a new-transaction widget starts with: the next palette color for each account in list order, so that
 * neighbouring accounts' widgets differ.
 */
fun defaultWidgetColor(accounts: List<AccountOverviewRow>, accountId: Long, palette: List<Int> = WIDGET_PALETTE): Int {
    val index = accounts.indexOfFirst { it.id == accountId }.coerceAtLeast(0)
    return palette[index % palette.size]
}

/** Strong colors that carry a white "+" well. */
val WIDGET_PALETTE: List<Int> = listOf(
    0xFF1E88E5, // blue
    0xFF43A047, // green
    0xFFE53935, // red
    0xFFFB8C00, // orange
    0xFF8E24AA, // purple
    0xFF00897B, // teal
    0xFF6D4C41, // brown
    0xFF3949AB, // indigo
    0xFFD81B60, // pink
    0xFF546E7A, // blue grey
).map { it.toInt() }
