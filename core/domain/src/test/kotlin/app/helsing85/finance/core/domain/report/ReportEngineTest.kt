package app.helsing85.finance.core.domain.report

import app.helsing85.finance.core.model.AccountId
import app.helsing85.finance.core.model.CategoryId
import app.helsing85.finance.core.model.Currency
import app.helsing85.finance.core.model.CurrencyCode
import app.helsing85.finance.core.model.ProjectId
import app.helsing85.finance.core.model.SplitId
import app.helsing85.finance.core.model.TransactionId
import app.helsing85.finance.core.model.TransactionStatus
import com.google.common.truth.Truth.assertThat
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth
import org.junit.Test

class ReportEngineTest {
    private val pln = CurrencyCode("PLN")
    private val eur = CurrencyCode("EUR")
    private val jpy = CurrencyCode("JPY")

    private val checking = AccountId(1)
    private val savings = AccountId(2)
    private val euros = AccountId(3)
    private val yen = AccountId(4)

    private val food = CategoryId(10)
    private val fruit = CategoryId(11)
    private val salary = CategoryId(20)
    private val home = ProjectId(30)
    private val kitchen = ProjectId(31)

    private val today = LocalDate.of(2026, 3, 15)

    private val catalog = ReportCatalog(
        accountCurrencies = mapOf(checking to pln, savings to pln, euros to eur, yen to jpy),
        currencies = mapOf(pln to Currency(pln, 2), eur to Currency(eur, 2), jpy to Currency(jpy, 0)),
        categoryParents = mapOf(food to null, fruit to food, salary to null),
        projectParents = mapOf(home to null, kitchen to home),
        rates = RateTable(
            listOf(
                DatedRate(LocalDate.of(2026, 1, 1), eur, pln, BigDecimal("4.25")),
                DatedRate(LocalDate.of(2026, 3, 1), eur, pln, BigDecimal("4.30")),
                DatedRate(LocalDate.of(2026, 3, 1), pln, jpy, BigDecimal("40")),
            ),
        ),
    )

    private var nextId = 1L

    private fun entry(
        date: String,
        account: AccountId,
        amount: Long,
        category: CategoryId? = null,
        project: ProjectId? = null,
        payee: String? = null,
        status: TransactionStatus = TransactionStatus.UNRECONCILED,
        transferAccount: AccountId? = null,
        received: Boolean = false,
        transaction: Long = nextId++,
        split: Long? = null,
    ) = ReportEntry(
        TransactionId(transaction), split?.let(::SplitId), LocalDate.parse(date), account, amount, category, project, payee,
        null, status, transferAccount, received,
    )

    /** Sends [amount] from [from] to [to] on [date]: two entries, one on each side. */
    private fun transfer(date: String, from: AccountId, to: AccountId, amount: Long, received: Long = amount, project: ProjectId? = null): List<ReportEntry> {
        val id = nextId++
        return listOf(
            entry(date, from, -amount, project = project, transferAccount = to, transaction = id),
            entry(date, to, received, project = project, transferAccount = from, received = true, transaction = id),
        )
    }

    private val march = listOf(
        entry("2026-03-02", checking, -1000, food, payee = "Shop"),
        entry("2026-03-03", checking, -250, fruit, kitchen, payee = "Market"),
        entry("2026-03-04", checking, 500_000, salary, payee = "Employer"),
        entry("2026-03-05", checking, -99_999, food, status = TransactionStatus.VOID),
        entry("2026-03-06", checking, -700, payee = ""),
    ) + transfer("2026-03-07", checking, savings, 20_000, project = home)

    private fun run(type: ReportType, entries: List<ReportEntry> = march, filter: ReportFilter = ReportFilter(), period: ReportPeriod = ReportPeriod.ThisMonth, currency: CurrencyCode = pln) =
        ReportEngine.run(ReportDefinition(type, period, filter, currency), entries, catalog, today)

    private fun summary(
        type: ReportType,
        entries: List<ReportEntry> = march,
        filter: ReportFilter = ReportFilter(),
        currency: CurrencyCode = pln,
        period: ReportPeriod = ReportPeriod.ThisMonth,
    ) = run(type, entries, filter, period, currency) as ReportResult.Summary

    private fun ReportResult.Summary.totals() = groups.associate { it.key to it.totalMinor }

    @Test
    fun `by category groups children under their parent, with transfers and no category apart`() {
        assertThat(summary(ReportType.BY_CATEGORY).totals()).containsExactly(
            GroupKey.Category(food), -1250L,
            GroupKey.Category(salary), 500_000L,
            GroupKey.NoCategory, -700L,
            GroupKey.Transfers, 0L,
        )
    }

    @Test
    fun `groups come largest first, by size whatever the sign`() {
        val keys = summary(ReportType.BY_CATEGORY).groups.map { it.key }
        assertThat(keys).containsExactly(GroupKey.Category(salary), GroupKey.Category(food), GroupKey.NoCategory, GroupKey.Transfers).inOrder()
    }

    @Test
    fun `by subcategory keeps each category apart`() {
        assertThat(summary(ReportType.BY_SUBCATEGORY).totals()).containsAtLeast(GroupKey.Category(food), -1000L, GroupKey.Category(fruit), -250L)
    }

    @Test
    fun `by project counts the transfer's project on both sides`() {
        assertThat(summary(ReportType.BY_PROJECT).totals()).containsExactly(GroupKey.Project(home), -250L, GroupKey.NoProject, 498_300L)
        assertThat(summary(ReportType.BY_SUBPROJECT).totals()).containsExactly(
            GroupKey.Project(kitchen), -250L,
            GroupKey.Project(home), 0L,
            GroupKey.NoProject, 498_300L,
        )
    }

    @Test
    fun `by payee treats an empty payee as none`() {
        val totals = summary(ReportType.BY_PAYEE).totals()
        assertThat(totals[GroupKey.NoPayee]).isEqualTo(-700L)
        assertThat(totals[GroupKey.Payee("Shop")]).isEqualTo(-1000L)
    }

    @Test
    fun `by account counts a transfer on each account`() {
        assertThat(summary(ReportType.BY_ACCOUNT).totals()).containsExactly(GroupKey.Account(checking), 478_050L, GroupKey.Account(savings), 20_000L)
    }

    @Test
    fun `expenses and incomes go by sign, with zero as income`() {
        val entries = march + entry("2026-03-10", checking, 0, food)
        assertThat(summary(ReportType.EXPENSE_INCOME, entries).totals()).containsExactly(GroupKey.Expenses, -21_950L, GroupKey.Incomes, 520_000L)
    }

    @Test
    fun `void entries never count, on either side of a transfer`() {
        val id = nextId++
        val entries = listOf(
            entry("2026-03-07", checking, -500, transferAccount = savings, transaction = id),
            entry("2026-03-07", savings, 500, transferAccount = checking, received = true, transaction = id, status = TransactionStatus.VOID),
        )
        assertThat(summary(ReportType.BY_ACCOUNT, entries).totals()).containsExactly(GroupKey.Account(checking), -500L)
    }

    @Test
    fun `the sign filter keeps expenses or incomes`() {
        val expenses = summary(ReportType.BY_ACCOUNT, filter = ReportFilter(sign = SignFilter.EXPENSES))
        assertThat(expenses.totalMinor).isEqualTo(-21_950L)
        val incomes = summary(ReportType.BY_ACCOUNT, filter = ReportFilter(sign = SignFilter.INCOMES))
        assertThat(incomes.totalMinor).isEqualTo(520_000L)
    }

    @Test
    fun `transfer modes include, exclude or keep only transfers`() {
        fun total(mode: TransferMode, categories: Set<Choice<CategoryId>> = emptySet()) =
            summary(ReportType.BY_ACCOUNT, filter = ReportFilter(transfers = mode, categories = categories)).totals()
        assertThat(total(TransferMode.INCLUDE)[GroupKey.Account(savings)]).isEqualTo(20_000L)
        assertThat(total(TransferMode.EXCLUDE)).doesNotContainKey(GroupKey.Account(savings))
        assertThat(total(TransferMode.ONLY)).containsExactly(GroupKey.Account(checking), -20_000L, GroupKey.Account(savings), 20_000L)
        assertThat(total(TransferMode.ONLY, setOf(Choice(food)))).containsExactly(GroupKey.Account(checking), -20_000L, GroupKey.Account(savings), 20_000L)
        assertThat(total(TransferMode.INCLUDE, setOf(Choice(salary)))).containsExactly(GroupKey.Account(checking), 480_000L, GroupKey.Account(savings), 20_000L)
        assertThat(total(TransferMode.EXCLUDE, setOf(Choice(salary)))).containsExactly(GroupKey.Account(checking), 500_000L)
    }

    @Test
    fun `leaving transfers out drops only those between the report's accounts`() {
        fun groups(filter: ReportFilter) = summary(ReportType.BY_CATEGORY, filter = filter).groups.associate { it.key to it.totalMinor }
        val checkingOnly = ReportFilter(accounts = setOf(checking), transfers = TransferMode.EXCLUDE)
        assertThat(groups(checkingOnly)[GroupKey.Transfers]).isEqualTo(-20_000L)
        assertThat(groups(checkingOnly.copy(accounts = setOf(checking, savings)))).doesNotContainKey(GroupKey.Transfers)
        assertThat(groups(checkingOnly.copy(accounts = emptySet()))).doesNotContainKey(GroupKey.Transfers)
        assertThat(groups(checkingOnly.copy(categories = setOf(Choice(salary))))).doesNotContainKey(GroupKey.Transfers)
        assertThat(groups(checkingOnly.copy(transfers = TransferMode.NEVER))).doesNotContainKey(GroupKey.Transfers)
        // A currency filter decides the same way: both sides in PLN are inside a PLN report.
        assertThat(groups(ReportFilter(currencies = setOf(pln), transfers = TransferMode.EXCLUDE))).doesNotContainKey(GroupKey.Transfers)
        val abroad = march + transfer("2026-03-08", checking, euros, 4_300, received = 1_000)
        val inPln = summary(ReportType.BY_CATEGORY, entries = abroad, filter = ReportFilter(currencies = setOf(pln), transfers = TransferMode.EXCLUDE))
        assertThat(inPln.groups.single { it.key == GroupKey.Transfers }.totalMinor).isEqualTo(-4_300L)
    }

    @Test
    fun `only with other accounts keeps what leaving out counted, and inside accounts can be given`() {
        fun groups(filter: ReportFilter) = summary(ReportType.BY_CATEGORY, filter = filter).groups.associate { it.key to it.totalMinor }
        val checkingOnly = ReportFilter(accounts = setOf(checking), transfers = TransferMode.ONLY_OUTSIDE)
        assertThat(groups(checkingOnly)).containsExactly(GroupKey.Transfers, -20_000L)
        assertThat(groups(checkingOnly.copy(categories = setOf(Choice(food))))).containsExactly(GroupKey.Transfers, -20_000L)
        assertThat(groups(checkingOnly.copy(accounts = emptySet()))).isEmpty()
        // Checking alone, but as part of a report of both: the transfer stays inside.
        val inside = setOf(checking, savings)
        assertThat(groups(checkingOnly.copy(insideAccounts = inside))).isEmpty()
        assertThat(groups(checkingOnly.copy(transfers = TransferMode.EXCLUDE, insideAccounts = inside))).doesNotContainKey(GroupKey.Transfers)
        assertThat(ReportEngine.accountsIn(ReportFilter(currencies = setOf(pln)), catalog)).containsExactly(checking, savings)
    }

    @Test
    fun `a chosen category takes its children only when asked`() {
        fun total(filter: ReportFilter) = summary(ReportType.BY_ACCOUNT, filter = filter.copy(transfers = TransferMode.EXCLUDE)).totalMinor
        assertThat(total(ReportFilter(categories = setOf(Choice(food))))).isEqualTo(-1000L)
        assertThat(total(ReportFilter(categories = setOf(Choice(food, withChildren = true))))).isEqualTo(-1250L)
        assertThat(total(ReportFilter(noCategory = true))).isEqualTo(-700L)
    }

    @Test
    fun `projects, payees, accounts and currencies filter too`() {
        fun total(filter: ReportFilter) = summary(ReportType.BY_ACCOUNT, filter = filter).totalMinor
        assertThat(total(ReportFilter(projects = setOf(Choice(home, withChildren = true))))).isEqualTo(-250L)
        assertThat(total(ReportFilter(projects = setOf(Choice(home))))).isEqualTo(0L)
        assertThat(total(ReportFilter(noProject = true))).isEqualTo(498_300L)
        assertThat(total(ReportFilter(payees = setOf("Shop", "")))).isEqualTo(-1700L)
        assertThat(total(ReportFilter(accounts = setOf(savings)))).isEqualTo(20_000L)
        assertThat(total(ReportFilter(currencies = setOf(eur)))).isEqualTo(0L)
    }

    @Test
    fun `converts with the newest rate on or before each day, in either direction`() {
        val entries = listOf(
            entry("2026-03-01", euros, -1000),
            entry("2026-02-28", euros, -1000),
            entry("2026-03-05", yen, 4001),
        )
        val februaryAndMarch = ReportPeriod.Custom(DateRange(LocalDate.of(2026, 2, 1), LocalDate.of(2026, 3, 31)))
        assertThat(summary(ReportType.BY_CURRENCY, entries, period = februaryAndMarch).totals()).containsExactly(
            GroupKey.Currency(eur), -8550L,
            // 4001 JPY at 40 JPY a zloty is 100.025 PLN, which rounds half up to 100.03.
            GroupKey.Currency(jpy), 10_003L,
        )
        assertThat(summary(ReportType.BY_CURRENCY, entries, currency = eur, period = februaryAndMarch).totals()[GroupKey.Currency(eur)]).isEqualTo(-2000L)
    }

    @Test
    fun `an amount without a rate is left out and counted`() {
        val entries = listOf(
            entry("2026-03-02", euros, -1000),
            entry("2026-03-09", euros, 5),
            entry("2026-03-02", checking, 100),
        )
        val result = summary(ReportType.BY_CURRENCY, entries, currency = jpy)
        assertThat(result.unconverted).containsExactly(eur, 2)
        assertThat(result.totals()).containsExactly(GroupKey.Currency(pln), 40L)
    }

    @Test
    fun `rounds every entry before adding, half away from zero`() {
        val entries = listOf(entry("2026-03-02", euros, -1), entry("2026-03-02", euros, -1), entry("2026-03-02", euros, 3))
        // 0.01 EUR is 0.043 PLN, which is 0.04 each time; 0.03 EUR is 0.129, which is 0.13.
        assertThat(summary(ReportType.BY_CURRENCY, entries).totalMinor).isEqualTo(5L)
    }

    @Test
    fun `the share of a group is its part of the absolute total`() {
        val result = summary(ReportType.EXPENSE_INCOME, listOf(entry("2026-03-02", checking, -100), entry("2026-03-02", checking, 300)))
        assertThat(result.groups.map(result::share)).containsExactly(0.75, 0.25).inOrder()
    }

    @Test
    fun `monthly analysis lists every month of the range, empty ones too, and averages over all`() {
        val entries = listOf(
            entry("2026-01-20", checking, -300),
            entry("2026-03-10", checking, -301),
            entry("2025-12-31", checking, -999),
        )
        val result = run(ReportType.MONTHLY, entries, period = ReportPeriod.Custom(DateRange(LocalDate.of(2026, 1, 15), LocalDate.of(2026, 4, 1)))) as ReportResult.Monthly
        assertThat(result.months).containsExactly(
            MonthTotal(YearMonth.of(2026, 1), -300),
            MonthTotal(YearMonth.of(2026, 2), 0),
            MonthTotal(YearMonth.of(2026, 3), -301),
            MonthTotal(YearMonth.of(2026, 4), 0),
        ).inOrder()
        assertThat(result.totalMinor).isEqualTo(-601L)
        assertThat(result.averageMinor).isEqualTo(-150L)
    }

    @Test
    fun `cash flow starts from everything before the range and adds day by day`() {
        val entries = listOf(
            entry("2020-05-01", checking, 10_000),
            entry("2026-03-01", checking, -100),
            entry("2026-03-01", checking, -200),
            entry("2026-03-20", checking, 50),
            entry("2026-04-30", checking, -1),
        )
        val period = ReportPeriod.Custom(DateRange(LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 31)))
        val result = run(ReportType.CASH_FLOW, entries, period = period) as ReportResult.CashFlow
        assertThat(result.openingMinor).isEqualTo(10_000L)
        assertThat(result.points).containsExactly(
            BalancePoint(LocalDate.of(2026, 3, 1), 9_700),
            BalancePoint(LocalDate.of(2026, 3, 20), 9_750),
        ).inOrder()
        assertThat(result.closingMinor).isEqualTo(9_750L)
    }

    @Test
    fun `the transactions list runs a total in date order`() {
        val result = run(ReportType.TRANSACTIONS, march.reversed()) as ReportResult.Transactions
        assertThat(result.lines.map { it.entry.date.dayOfMonth }).containsExactly(2, 3, 4, 6, 7, 7).inOrder()
        assertThat(result.lines.map { it.runningMinor }).containsExactly(-1000L, -1250L, 498_750L, 498_050L, 478_050L, 498_050L).inOrder()
        assertThat(result.lines.last().entry.received).isTrue()
    }

    @Test
    fun `split lines count apart, each with its own category`() {
        val entries = listOf(
            entry("2026-03-02", checking, -300, food, transaction = 99, split = 1),
            entry("2026-03-02", checking, -200, salary, transaction = 99, split = 2),
        )
        assertThat(summary(ReportType.BY_CATEGORY, entries).totals()).containsExactly(GroupKey.Category(food), -300L, GroupKey.Category(salary), -200L)
    }
}
