package app.helsing85.finance.feature.transactions

import app.helsing85.finance.core.database.SearchRow
import app.helsing85.finance.core.domain.report.DateRange
import app.helsing85.finance.core.domain.report.ReportPeriod
import app.helsing85.finance.core.model.TransactionStatus
import com.google.common.truth.Truth.assertThat
import java.time.LocalDate
import org.junit.Test

class SearchOptionsTest {
    private val today = LocalDate.of(2026, 3, 20)

    private fun row(
        id: Long,
        split: Long = 0,
        payee: String? = null,
        memo: String? = null,
        txnMemo: String? = null,
        category: String? = null,
        project: String? = null,
        amount: Long = -100,
        lines: Int = 0,
        currency: String = "PLN",
        exponent: Int = 2,
        date: LocalDate = LocalDate.of(2026, 3, 15),
        status: TransactionStatus = TransactionStatus.CLEARED,
        account: Long = 1,
    ) = SearchRow(id, split, account, "Account $account", currency, exponent, date, amount, status, payee, memo, txnMemo, category, project, lines)

    private fun keys(hits: List<SearchHit>?) = hits?.map { it.key }

    private fun find(rows: List<SearchRow>, query: String, options: SearchOptions, withAccounts: Boolean = true) =
        keys(searchResults(hitsOf(rows), query, options, today, withAccounts))

    @Test
    fun `chosen fields limit where words are looked for`() {
        val rows = listOf(
            row(1, payee = "Bakery", memo = "bread"),
            row(2, payee = "Shop", memo = "bakery order"),
            row(3, payee = "Shop", category = "Food:Bakery"),
            row(4, payee = "Shop", project = "Bakery"),
        )
        val all = SearchOptions()
        assertThat(find(rows, "bakery", all)).containsExactly("1 0", "2 0", "3 0", "4 0").inOrder()
        assertThat(find(rows, "bakery", all.copy(fields = setOf(SearchField.PAYEE)))).containsExactly("1 0")
        assertThat(find(rows, "bakery", all.copy(fields = setOf(SearchField.MEMO)))).containsExactly("2 0")
        assertThat(find(rows, "bakery", all.copy(fields = setOf(SearchField.CATEGORY)))).containsExactly("3 0")
        assertThat(find(rows, "bakery", all.copy(fields = setOf(SearchField.PROJECT)))).containsExactly("4 0")
        // Each word may be in a different chosen field.
        assertThat(find(rows, "shop order", all.copy(fields = setOf(SearchField.PAYEE, SearchField.MEMO)))).containsExactly("2 0")
        assertThat(find(rows, "shop order", all.copy(fields = setOf(SearchField.PAYEE)))).isEmpty()
    }

    @Test
    fun `a split line keeps needing a word of its own in a chosen field`() {
        val rows = listOf(
            row(4, payee = "Mixed", memo = "Trip", lines = 2),
            row(4, 1, payee = "Mixed", memo = "lunch", txnMemo = "Trip", category = "Food"),
            row(4, 2, payee = "Mixed", memo = "taxi", txnMemo = "Trip", category = "Travel"),
        )
        assertThat(find(rows, "mixed lunch", SearchOptions())).containsExactly("4 1")
        assertThat(find(rows, "mixed lunch", SearchOptions(fields = setOf(SearchField.PAYEE)))).isEmpty()
        assertThat(find(rows, "mixed food", SearchOptions(fields = setOf(SearchField.PAYEE, SearchField.CATEGORY)))).containsExactly("4 1")
        assertThat(find(rows, "mixed", SearchOptions(fields = setOf(SearchField.PAYEE)))).containsExactly("4 0")
    }

    @Test
    fun `the amount range is without sign, inclusive, and exact in every currency`() {
        val rows = listOf(
            row(1, amount = -10000),
            row(2, amount = 15050),
            row(3, amount = -20001),
            row(4, amount = -150, currency = "JPY", exponent = 0),
            row(5, amount = 150500, currency = "KWD", exponent = 3),
            row(6, amount = 9999),
        )
        val range = SearchOptions(amountFrom = "100", amountTo = "200")
        assertThat(find(rows, "", range)).containsExactly("1 0", "2 0", "4 0", "5 0").inOrder()
        // Yen has no decimals, so 150 is under 150.5.
        assertThat(find(rows, "", SearchOptions(amountFrom = "150,5"))).containsExactly("2 0", "3 0", "5 0").inOrder()
        assertThat(find(rows, "", SearchOptions(amountTo = "-100.00"))).containsExactly("1 0", "6 0").inOrder()
        // Within yen, 150.5 leaves out 150: the bound is not rounded to the currency.
        assertThat(find(rows, "", SearchOptions(amountFrom = "150.5", amountTo = "150.5"))).containsExactly("2 0", "5 0")
        assertThat(find(rows, "", SearchOptions(amountFrom = "1 000"))).isEmpty()
    }

    @Test
    fun `a bound that cannot be read is marked and does not limit`() {
        assertThat(parseBound("12,5")).isEqualTo("12.5".toBigDecimal())
        assertThat(parseBound("")).isNull()
        assertThat(badBound("abc")).isTrue()
        assertThat(badBound(" ")).isFalse()
        val rows = listOf(row(1), row(2, amount = 50000))
        assertThat(find(rows, "", SearchOptions(amountFrom = "abc"))).containsExactly("1 0", "2 0")
    }

    @Test
    fun `kinds, statuses and the period pick results`() {
        val rows = listOf(
            row(1, amount = -500, status = TransactionStatus.UNRECONCILED, date = LocalDate.of(2026, 2, 10)),
            row(2, amount = 700, status = TransactionStatus.RECONCILED),
            row(3, amount = -300).copy(targetAccountId = 2, targetAccountName = "Account 2", targetCurrencyCode = "PLN", targetExponent = 2, targetAmountMinor = 300, targetStatus = TransactionStatus.CLEARED),
            row(4, amount = -100, status = TransactionStatus.VOID, date = LocalDate.of(2025, 12, 31)),
        )
        assertThat(find(rows, "", SearchOptions(kinds = setOf(SearchKind.EXPENSE)))).containsExactly("1 0", "4 0")
        assertThat(find(rows, "", SearchOptions(kinds = setOf(SearchKind.INCOME, SearchKind.TRANSFER)))).containsExactly("2 0", "3 0")
        assertThat(find(rows, "", SearchOptions(statuses = setOf(TransactionStatus.VOID, TransactionStatus.RECONCILED)))).containsExactly("2 0", "4 0")
        assertThat(find(rows, "", SearchOptions(period = ReportPeriod.ThisMonth))).containsExactly("2 0", "3 0")
        assertThat(find(rows, "", SearchOptions(period = ReportPeriod.LastMonth))).containsExactly("1 0")
        assertThat(find(rows, "", SearchOptions(period = ReportPeriod.Custom(DateRange(LocalDate.of(2025, 12, 31), LocalDate.of(2026, 2, 10)))))).containsExactly("1 0", "4 0")
    }

    @Test
    fun `with no words, filters show whole transactions, and nothing at all shows the hint`() {
        val rows = listOf(
            row(4, payee = "Mixed", amount = -800, lines = 2),
            row(4, 1, payee = "Mixed", amount = -300, category = "Food"),
            row(4, 2, payee = "Mixed", amount = -500, category = "Fun"),
        )
        assertThat(find(rows, "", SearchOptions(kinds = setOf(SearchKind.EXPENSE)))).containsExactly("4 0")
        assertThat(find(rows, "  ", SearchOptions())).isNull()
        // Fields alone choose where words go, so they show nothing without words.
        assertThat(find(rows, "", SearchOptions(fields = setOf(SearchField.MEMO)))).isNull()
        // Accounts narrow only where the account filter is offered.
        assertThat(find(rows, "", SearchOptions(accounts = setOf(1)), withAccounts = false)).isNull()
        assertThat(find(rows, "", SearchOptions(accounts = setOf(1)))).containsExactly("4 0")
    }

    @Test
    fun `chosen accounts give what each of them lists, a transfer between them on both sides`() {
        val rows = listOf(
            row(1, payee = "Own"),
            row(2, payee = "Move", amount = -500).copy(targetAccountId = 2, targetAccountName = "Account 2", targetCurrencyCode = "EUR", targetExponent = 2, targetAmountMinor = 120, targetStatus = TransactionStatus.RECONCILED),
            row(3, payee = "Elsewhere", account = 3),
        )
        assertThat(keys(hitsOfAccounts(rows, setOf(2)))).containsExactly("2 0 in")
        assertThat(hitsOfAccounts(rows, setOf(2)).single().amountMinor).isEqualTo(120)
        assertThat(keys(hitsOfAccounts(rows, setOf(1, 2)))).containsExactly("1 0", "2 0", "2 0 in").inOrder()
        assertThat(keys(hitsOfAccounts(rows, setOf(3)))).containsExactly("3 0")
    }

    @Test
    fun `totals are exact sums per currency`() {
        val rows = listOf(row(1, amount = -12345), row(2, amount = 5), row(3, amount = -2000, currency = "EUR"), row(4, amount = -7, currency = "JPY", exponent = 0))
        assertThat(totalsOf(hitsOf(rows))).containsExactly(
            CurrencyTotal("PLN", 2, -12340), CurrencyTotal("EUR", 2, -2000), CurrencyTotal("JPY", 0, -7),
        ).inOrder()
    }

    @Test
    fun `the badge counts filters, and accounts only where offered`() {
        val options = SearchOptions(fields = setOf(SearchField.PAYEE), amountFrom = "1", amountTo = "2", accounts = setOf(1))
        assertThat(options.activeCount(withAccounts = true)).isEqualTo(3)
        assertThat(options.activeCount(withAccounts = false)).isEqualTo(2)
        assertThat(SearchOptions().activeCount(withAccounts = true)).isEqualTo(0)
    }
}
