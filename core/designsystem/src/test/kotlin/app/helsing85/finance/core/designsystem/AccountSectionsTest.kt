package app.helsing85.finance.core.designsystem

import app.helsing85.finance.core.model.AccountPickGroup
import app.helsing85.finance.core.model.AccountPicking
import app.helsing85.finance.core.model.PickAccount
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class AccountSectionsTest {
    private val checking = PickAccount(1, "Checking", "PLN")
    private val savings = PickAccount(2, "Savings", "PLN")
    private val travel = PickAccount(3, "Travel", "EUR", closed = true)
    private val all = listOf(checking, savings, travel)

    @Test
    fun `without groups, one list in the order given and no heading`() {
        assertThat(accountSections(AccountPicking(all), "Other")).containsExactly(AccountSection(null, all))
    }

    @Test
    fun `with groups, each group's heading, then other accounts for the rest`() {
        val picking = AccountPicking(all, listOf(AccountPickGroup("Everyday", listOf(3, 1)), AccountPickGroup(null, listOf(2))))
        assertThat(accountSections(picking, "Other")).containsExactly(
            AccountSection("Everyday", listOf(travel, checking)),
            AccountSection("Other", listOf(savings)),
        ).inOrder()
    }

    @Test
    fun `with the setting on and no group at all, every account is under other accounts`() {
        val picking = AccountPicking(all, listOf(AccountPickGroup(null, listOf(1, 2, 3))))
        assertThat(accountSections(picking, "Other")).containsExactly(AccountSection("Other", all))
    }

    @Test
    fun `an account the groups do not hold goes under other accounts, and empty headings are left out`() {
        val picking = AccountPicking(listOf(checking, savings), listOf(AccountPickGroup("Trips", listOf(3)), AccountPickGroup("Everyday", listOf(1))))
        assertThat(accountSections(picking, "Other")).containsExactly(
            AccountSection("Everyday", listOf(checking)),
            AccountSection("Other", listOf(savings)),
        ).inOrder()
    }

    @Test
    fun `an account is named with its currency`() {
        assertThat(travel.label).isEqualTo("Travel (EUR)")
        assertThat(PickAccount(4, "Cash", "").label).isEqualTo("Cash")
    }
}
