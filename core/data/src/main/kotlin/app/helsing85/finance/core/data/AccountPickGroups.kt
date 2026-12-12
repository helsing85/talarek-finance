package app.helsing85.finance.core.data

import app.helsing85.finance.core.database.AccountOverviewRow
import app.helsing85.finance.core.database.GroupMemberRow
import app.helsing85.finance.core.database.GroupRow
import app.helsing85.finance.core.model.AccountPickGroup
import app.helsing85.finance.core.model.AccountPicking
import app.helsing85.finance.core.model.PickAccount

/**
 * The account picker's headings, in the account list's group order. An account in several groups is listed under the
 * first, so it appears once; accounts in no group come last. Within a heading, accounts keep their list order.
 */
fun accountPickGroups(accounts: List<AccountOverviewRow>, groups: List<GroupRow>, members: List<GroupMemberRow>): List<AccountPickGroup> {
    val ordered = groups.sortedWith(compareBy({ it.position }, { it.name }))
    val rank = ordered.withIndex().associate { it.value.id to it.index }
    val home = members.filter { it.groupId in rank }.groupBy { it.accountId }
        .mapValues { (_, inGroups) -> inGroups.minBy { rank.getValue(it.groupId) }.groupId }
    val byGroup = accounts.groupBy { home[it.id] }
    return ordered.mapNotNull { group -> byGroup[group.id]?.let { AccountPickGroup(group.name, it.map(AccountOverviewRow::id)) } } +
        listOfNotNull(byGroup[null]?.let { AccountPickGroup(null, it.map(AccountOverviewRow::id)) })
}

fun AccountOverviewRow.toPick() = PickAccount(id, name, currencyCode, closed)

/**
 * What every account picker offers: [accounts] (all of the overview's unless a picker leaves some out) and, with
 * Settings → Pick accounts by group on ([byGroup]), their groups.
 */
fun AccountsOverview.picking(byGroup: Boolean, accounts: List<AccountOverviewRow> = this.accounts): AccountPicking =
    AccountPicking(accounts.map { it.toPick() }, if (byGroup) accountPickGroups(accounts, groups, members) else emptyList())
