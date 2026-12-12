package app.helsing85.finance.core.designsystem

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.res.stringResource
import app.helsing85.finance.core.model.AccountPicking
import app.helsing85.finance.core.model.PickAccount

// Every account picker lists accounts alike: "Checking (PLN)", "Closed" under a closed one, and, with Settings → Pick
// accounts by group on, the accounts under their groups' headings with Other accounts last.

/** Accounts under one heading; with no [title] the list has no headings, as when picking by group is off. */
@Immutable
data class AccountSection(val title: String?, val accounts: List<PickAccount>)

/**
 * The accounts of [picking] as sections: with groups, one per group in the accounts list's order, then Other accounts
 * ([other]) for the rest, even when there is no group at all; without, one section without a heading. Empty sections
 * are left out, so a picker that leaves accounts out loses headings with nothing under them.
 */
fun accountSections(picking: AccountPicking, other: String): List<AccountSection> {
    if (picking.groups.isEmpty()) return listOf(AccountSection(null, picking.accounts)).filter { it.accounts.isNotEmpty() }
    val byId = picking.accounts.associateBy { it.id }
    val placed = picking.groups.flatMap { it.accountIds }.toSet()
    val named = picking.groups.filter { it.name != null }.map { AccountSection(it.name, it.accountIds.mapNotNull(byId::get)) }
    val rest = picking.groups.filter { it.name == null }.flatMap { it.accountIds }.mapNotNull(byId::get) +
        picking.accounts.filter { it.id !in placed }
    return (named + AccountSection(other, rest)).filter { it.accounts.isNotEmpty() }
}

@Composable
fun accountSections(picking: AccountPicking): List<AccountSection> = accountSections(picking, stringResource(R.string.choice_other_accounts))

/** "Checking (PLN)", as every picker names an account. */
val PickAccount.label: String get() = if (currencyCode.isEmpty()) name else "$name ($currencyCode)"

/** What a picker says under an account: that it is closed, or nothing. */
@Composable
fun accountHint(account: PickAccount): String? = if (account.closed) stringResource(R.string.choice_account_closed) else null

/** The accounts as choices of a [ChoiceDialog]; headings have negative ids, so they never meet an account's. */
@Composable
fun accountChoices(picking: AccountPicking): List<Choice> {
    val closed = stringResource(R.string.choice_account_closed)
    return accountSections(picking).withIndex().flatMap { (index, section) ->
        val heading = (-1L - index).takeIf { section.title != null }
        listOfNotNull(heading?.let { Choice(it, section.title!!, heading = true) }) +
            section.accounts.map { Choice(it.id, it.label, parentId = heading, hint = closed.takeIf { _ -> it.closed }) }
    }
}

/** The accounts as options of a [MultiChoiceDialog], keyed by their ids; a heading ticks its whole group. */
@Composable
fun accountOptions(picking: AccountPicking): List<MultiOption> {
    val closed = stringResource(R.string.choice_account_closed)
    return accountSections(picking).withIndex().flatMap { (index, section) ->
        val rows = section.accounts.map {
            MultiOption(it.id.toString(), it.label, indented = section.title != null, hint = closed.takeIf { _ -> it.closed })
        }
        listOfNotNull(section.title?.let { MultiOption("\u0000heading$index", it, members = rows.map(MultiOption::key)) }) + rows
    }
}
