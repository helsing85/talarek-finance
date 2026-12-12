package app.helsing85.finance.core.data

import app.helsing85.finance.core.database.AccountOverviewRow
import app.helsing85.finance.core.database.GroupMemberRow
import app.helsing85.finance.core.database.GroupRow
import app.helsing85.finance.core.model.AccountPickGroup
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class AccountPickGroupsTest {
    private fun account(id: Long) = AccountOverviewRow(id, id.toInt(), false, "A$id", "Bank", "PLN", 2, 0)

    @Test
    fun `accounts go under their first group in list order, and the rest last`() {
        val accounts = listOf(account(1), account(2), account(3), account(4))
        val groups = listOf(GroupRow(10, position = 2, name = "Savings"), GroupRow(20, position = 1, name = "Everyday"), GroupRow(30, position = 3, name = "Empty"))
        val members = listOf(GroupMemberRow(10, 2), GroupMemberRow(20, 1), GroupMemberRow(10, 1), GroupMemberRow(20, 3))
        assertThat(accountPickGroups(accounts, groups, members)).containsExactly(
            AccountPickGroup("Everyday", listOf(1L, 3L)),
            AccountPickGroup("Savings", listOf(2L)),
            AccountPickGroup(null, listOf(4L)),
        ).inOrder()
    }

    @Test
    fun `without groups every account is in the last heading`() {
        assertThat(accountPickGroups(listOf(account(1)), emptyList(), emptyList())).containsExactly(AccountPickGroup(null, listOf(1L)))
    }
}
