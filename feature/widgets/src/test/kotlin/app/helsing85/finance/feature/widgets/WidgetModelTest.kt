package app.helsing85.finance.feature.widgets

import app.helsing85.finance.core.database.AccountOverviewRow
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class WidgetModelTest {
    private fun account(id: Long, name: String, balance: Long = 0, closed: Boolean = false) =
        AccountOverviewRow(id, position = id.toInt(), closed = closed, name = name, type = "B", currencyCode = "PLN", exponent = 2, balanceMinor = balance)

    private val accounts = listOf(account(3, "Checking", 12_34), account(5, "Savings", -50), account(8, "Old", 0, closed = true))

    @Test
    fun `balance lines keep the account list's order and drop deleted accounts`() {
        val lines = balanceLines(accounts, setOf(8, 3, 99))
        assertThat(lines.map { it.accountId }).containsExactly(3L, 8L).inOrder()
        assertThat(lines.first()).isEqualTo(BalanceLine(3, "Checking", "PLN", 2, 12_34))
    }

    @Test
    fun `no chosen account leaves the balance widget empty`() {
        assertThat(balanceLines(accounts, emptySet())).isEmpty()
    }

    @Test
    fun `a new-transaction widget shows its account with the chosen color`() {
        assertThat(quickAddFace(accounts, 5, 0xFF123456.toInt())).isEqualTo(QuickAddFace.Account(5, "Savings", 0xFF123456.toInt()))
    }

    @Test
    fun `without a chosen color, neighbouring accounts get different colors`() {
        val first = quickAddFace(accounts, 3, null) as QuickAddFace.Account
        val second = quickAddFace(accounts, 5, null) as QuickAddFace.Account
        assertThat(first.color).isEqualTo(WIDGET_PALETTE[0])
        assertThat(second.color).isEqualTo(WIDGET_PALETTE[1])
    }

    @Test
    fun `the palette repeats after its last color`() {
        val many = (1L..WIDGET_PALETTE.size + 1L).map { account(it, "A$it") }
        assertThat(defaultWidgetColor(many, WIDGET_PALETTE.size + 1L)).isEqualTo(WIDGET_PALETTE[0])
    }

    @Test
    fun `a deleted account makes the widget a grey question mark`() {
        assertThat(quickAddFace(accounts, 42, 0xFF123456.toInt())).isEqualTo(QuickAddFace.Missing)
        assertThat(quickAddFace(accounts, null, null)).isEqualTo(QuickAddFace.Missing)
    }
}
