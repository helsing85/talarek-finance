package app.helsing85.finance.feature.accounts

import app.helsing85.finance.core.data.AccountsOverview
import app.helsing85.finance.core.database.AccountOverviewRow
import app.helsing85.finance.core.database.GroupMemberRow
import app.helsing85.finance.core.database.GroupRow
import app.helsing85.finance.core.domain.report.DatedRate
import app.helsing85.finance.core.domain.report.RateTable
import app.helsing85.finance.core.model.Currency
import app.helsing85.finance.core.model.CurrencyCode
import com.google.common.truth.Truth.assertThat
import java.math.BigDecimal
import java.time.LocalDate
import org.junit.Test

class AccountTotalsTest {
    private val today = LocalDate.of(2026, 11, 10)
    private val pln = CurrencyCode("PLN")
    private val eur = CurrencyCode("EUR")
    private val usd = CurrencyCode("USD")

    private fun account(id: Long, code: String, balance: Long, closed: Boolean = false) =
        AccountOverviewRow(id, id.toInt(), closed, "Account $id", "Bank", code, 2, balance)

    private val overview = AccountsOverview(
        accounts = listOf(
            account(1, "PLN", 100_000),
            account(2, "PLN", -20_000),
            account(3, "EUR", 10_000),
            account(4, "USD", 5_000),
            account(5, "EUR", 2_000, closed = true),
        ),
        groups = listOf(GroupRow(1, 0, "Everyday")),
        members = listOf(GroupMemberRow(1, 1), GroupMemberRow(1, 3)),
        rates = RateTable(listOf(DatedRate(LocalDate.of(2026, 11, 9), eur, pln, BigDecimal("4.30")))),
        currencies = listOf(pln, eur, usd).associateWith { Currency(it, 2) },
    )

    @Test
    fun `every total is in the default currency, the most used one unless chosen`() {
        val state = toUiState(overview, chosen = null, today) as AccountsUiState.Ready
        // PLN and EUR are used twice each, and the first code wins the tie.
        assertThat(state.total.currencyCode).isEqualTo("EUR")
        val plnState = toUiState(overview, chosen = pln, today) as AccountsUiState.Ready
        assertThat(plnState.total).isEqualTo(Total("PLN", 2, 100_000 - 20_000 + 43_000, missing = listOf("USD")))
        val everyday = plnState.sections.first { it.name == "Everyday" }
        assertThat(everyday.total).isEqualTo(Total("PLN", 2, 143_000))
        // The closed EUR account is in no group: it shows there, and its section's total leaves it out.
        val other = plnState.sections.single { it.name == null }
        assertThat(other.accounts.map { it.id to it.closed }).containsExactly(2L to false, 4L to false, 5L to true).inOrder()
        assertThat(other.total).isEqualTo(Total("PLN", 2, -20_000, missing = listOf("USD")))
        assertThat(plnState.currencies).containsExactly("EUR", "PLN", "USD").inOrder()
    }

    @Test
    fun `a chosen currency no account uses any more falls back to the most used`() {
        val state = toUiState(overview, chosen = CurrencyCode("CHF"), today) as AccountsUiState.Ready
        assertThat(state.total.currencyCode).isEqualTo("EUR")
        // 1000.00 + -200.00 PLN at 4.30 = 186.05 EUR, and the USD has no rate.
        assertThat(state.total.minor).isEqualTo(18_605 + 10_000)
        assertThat(state.total.missing).containsExactly("USD")
    }

    @Test
    fun `closed accounts can be hidden, and never count in the overall total`() {
        val shown = toUiState(overview, pln, today, showClosed = true) as AccountsUiState.Ready
        val hidden = toUiState(overview, pln, today, showClosed = false) as AccountsUiState.Ready
        assertThat(shown.sections.flatMap { it.accounts }.any { it.closed }).isTrue()
        assertThat(hidden.sections.flatMap { it.accounts }.none { it.closed }).isTrue()
        assertThat(hidden.hasClosed).isTrue()
        assertThat(hidden.total).isEqualTo(shown.total)
    }

    private val tabbed = AccountsOverview(
        accounts = listOf(
            account(1, "PLN", 100_000),
            account(2, "PLN", 20_000),
            account(3, "PLN", 3_000),
            account(4, "PLN", 400),
            account(5, "PLN", 50, closed = true),
            account(6, "PLN", 6, closed = true),
        ),
        groups = listOf(GroupRow(1, 0, "Everyday"), GroupRow(2, 1, "Savings"), GroupRow(3, 2, "Other")),
        // Account 2 is in two groups on two tabs; account 3 is in a group on no tab; account 4 in no group.
        members = listOf(GroupMemberRow(1, 1), GroupMemberRow(1, 2), GroupMemberRow(2, 2), GroupMemberRow(3, 3), GroupMemberRow(2, 5), GroupMemberRow(3, 6)),
        currencies = mapOf(pln to Currency(pln, 2)),
    )

    @Test
    fun `no tabs below two screens`() {
        val state = toUiState(tabbed, pln, today, mainScreens = listOf(app.helsing85.finance.core.platform.MainScreen("Only", listOf(1)))) as AccountsUiState.Ready
        assertThat(state.screens).isEmpty()
    }

    @Test
    fun `each tab shows its groups, and the first also what no tab names`() {
        val screens = listOf(app.helsing85.finance.core.platform.MainScreen("Daily", listOf(1)), app.helsing85.finance.core.platform.MainScreen("Saved", listOf(2)))
        val state = toUiState(tabbed, pln, today, mainScreens = screens, tab = 7) as AccountsUiState.Ready
        val (daily, saved) = state.screens
        assertThat(daily.sections.map { it.name to it.accounts.map { a -> a.id } }).containsExactly(
            "Everyday" to listOf(1L, 2L), "Other" to listOf(3L, 6L), null to listOf(4L),
        ).inOrder()
        // Closed accounts stay in their groups, on those groups' tabs.
        assertThat(saved.sections.map { it.name to it.accounts.map { a -> a.id } }).containsExactly("Savings" to listOf(2L, 5L)).inOrder()
        // Each account once per tab; account 2 counts on both tabs, and once in all.
        assertThat(daily.total.minor).isEqualTo(123_400L)
        assertThat(saved.total.minor).isEqualTo(20_000L)
        assertThat(state.total.minor).isEqualTo(123_400L)
        assertThat(state.tab).isEqualTo(1)
    }

    @Test
    fun `groups that no longer exist are ignored`() {
        val screens = listOf(app.helsing85.finance.core.platform.MainScreen("Gone", listOf(99)), app.helsing85.finance.core.platform.MainScreen("Saved", listOf(2)))
        val state = toUiState(tabbed, pln, today, mainScreens = screens) as AccountsUiState.Ready
        assertThat(state.screens[0].sections.mapNotNull { it.name }).containsExactly("Everyday", "Other").inOrder()
    }

    @Test
    fun `a bell marks open accounts with a reminder due, never closed ones`() {
        val state = toUiState(overview, chosen = null, today, reminderAccounts = setOf(1L, 5L)) as AccountsUiState.Ready
        val due = state.sections.flatMap { it.accounts }.filter { it.reminderDue }.map { it.id }.distinct()
        assertThat(due).containsExactly(1L)
    }
}
