package app.helsing85.finance.core.domain.budget

import app.helsing85.finance.core.domain.report.Choice
import app.helsing85.finance.core.domain.report.DateRange
import app.helsing85.finance.core.domain.report.DatedRate
import app.helsing85.finance.core.domain.report.RateTable
import app.helsing85.finance.core.domain.report.ReportCatalog
import app.helsing85.finance.core.domain.report.ReportEntry
import app.helsing85.finance.core.domain.report.ReportFilter
import app.helsing85.finance.core.domain.report.TransferMode
import app.helsing85.finance.core.domain.schedule.Ending
import app.helsing85.finance.core.domain.schedule.Repeat
import app.helsing85.finance.core.model.AccountId
import app.helsing85.finance.core.model.BudgetId
import app.helsing85.finance.core.model.CategoryId
import app.helsing85.finance.core.model.Currency
import app.helsing85.finance.core.model.CurrencyCode
import app.helsing85.finance.core.model.ProjectId
import app.helsing85.finance.core.model.ScheduleId
import app.helsing85.finance.core.model.SplitId
import app.helsing85.finance.core.model.TransactionId
import app.helsing85.finance.core.model.TransactionStatus
import com.google.common.truth.Truth.assertThat
import java.math.BigDecimal
import java.time.DayOfWeek
import java.time.LocalDate
import org.junit.Test

class BudgetTest {
    private val monday = DayOfWeek.MONDAY
    private val pln = CurrencyCode("PLN")
    private val eur = CurrencyCode("EUR")
    private val usd = CurrencyCode("USD")

    private fun date(text: String) = LocalDate.parse(text)

    private fun range(start: String, end: String) = DateRange(date(start), date(end))

    private fun budget(
        start: String = "2026-01-01",
        repeat: Repeat = Repeat.Months(1),
        ending: Ending = Ending.Never,
        filter: ReportFilter = ReportFilter(),
        currency: CurrencyCode = pln,
    ) = Budget(BudgetId(1), "Food", currency, -50_000, date(start), repeat, ending, filter = filter)

    private fun Budget.first(count: Int) = periods(monday).take(count).toList()

    @Test
    fun `a monthly budget runs from each date to the day before the next`() {
        assertThat(budget().first(3)).containsExactly(
            range("2026-01-01", "2026-01-31"),
            range("2026-02-01", "2026-02-28"),
            range("2026-03-01", "2026-03-31"),
        ).inOrder()
    }

    @Test
    fun `a yearly budget is twelve months`() {
        assertThat(budget(repeat = Repeat.Months(12)).first(2))
            .containsExactly(range("2026-01-01", "2026-12-31"), range("2027-01-01", "2027-12-31")).inOrder()
    }

    @Test
    fun `a budget from the 31st drifts like a schedule`() {
        assertThat(budget(start = "2026-01-31").first(3)).containsExactly(
            range("2026-01-31", "2026-02-27"),
            range("2026-02-28", "2026-03-27"),
            range("2026-03-28", "2026-04-27"),
        ).inOrder()
    }

    @Test
    fun `days and weeks`() {
        assertThat(budget(repeat = Repeat.Days(10)).first(2))
            .containsExactly(range("2026-01-01", "2026-01-10"), range("2026-01-11", "2026-01-20")).inOrder()
        assertThat(budget(repeat = Repeat.Weeks(2)).first(2))
            .containsExactly(range("2026-01-01", "2026-01-14"), range("2026-01-15", "2026-01-28")).inOrder()
    }

    @Test
    fun `an ending after a count allows that many periods, and at least one`() {
        assertThat(budget(ending = Ending.After(3)).periods(monday).toList()).hasSize(3)
        assertThat(budget(ending = Ending.After(1)).periods(monday).toList()).containsExactly(range("2026-01-01", "2026-01-31"))
        assertThat(budget(ending = Ending.After(0)).periods(monday).toList()).containsExactly(range("2026-01-01", "2026-01-31"))
    }

    @Test
    fun `an end date allows every period starting by then, without cutting the last`() {
        assertThat(budget(ending = Ending.On(date("2026-03-01"))).periods(monday).toList()).containsExactly(
            range("2026-01-01", "2026-01-31"),
            range("2026-02-01", "2026-02-28"),
            range("2026-03-01", "2026-03-31"),
        ).inOrder()
        assertThat(budget(ending = Ending.On(date("2026-02-28"))).periods(monday).toList()).hasSize(2)
        assertThat(budget(ending = Ending.On(date("2025-06-01"))).periods(monday).toList()).containsExactly(range("2026-01-01", "2026-01-31"))
    }

    @Test
    fun `a budget repeated once runs to its end date, and without one has no period`() {
        assertThat(budget(repeat = Repeat.Once, ending = Ending.On(date("2026-04-15"))).periods(monday).toList())
            .containsExactly(range("2026-01-01", "2026-04-15"))
        assertThat(budget(repeat = Repeat.Once).periods(monday).toList()).isEmpty()
        assertThat(budget(repeat = Repeat.Once, ending = Ending.After(3)).periods(monday).toList()).isEmpty()
        assertThat(budget(repeat = Repeat.Once, ending = Ending.On(date("2025-12-31"))).periods(monday).toList()).isEmpty()
    }

    @Test
    fun `views pick the periods sharing a day with their range`() {
        val monthly = budget()
        val today = date("2026-05-20")
        fun view(view: BudgetView) = view.periods(monthly, today, monday)
        assertThat(view(BudgetView.CURRENT)).containsExactly(range("2026-05-01", "2026-05-31"))
        assertThat(view(BudgetView.THIS_MONTH)).containsExactly(range("2026-05-01", "2026-05-31"))
        assertThat(view(BudgetView.LAST_MONTH)).containsExactly(range("2026-04-01", "2026-04-30"))
        assertThat(view(BudgetView.NEXT_MONTH)).containsExactly(range("2026-06-01", "2026-06-30"))
        assertThat(view(BudgetView.THIS_YEAR)).hasSize(12)
        assertThat(view(BudgetView.LAST_YEAR)).isEmpty()
        assertThat(view(BudgetView.NEXT_YEAR)).hasSize(12)
        assertThat(view(BudgetView.ALL)).hasSize(5)

        val yearly = budget(repeat = Repeat.Months(12), start = "2025-07-01")
        assertThat(BudgetView.THIS_YEAR.periods(yearly, today, monday))
            .containsExactly(range("2025-07-01", "2026-06-30"), range("2026-07-01", "2027-06-30")).inOrder()
    }

    @Test
    fun `all shows the first period of a budget that has not started`() {
        assertThat(BudgetView.ALL.periods(budget(start = "2027-01-01"), date("2026-05-20"), monday))
            .containsExactly(range("2027-01-01", "2027-01-31"))
        assertThat(BudgetView.CURRENT.periods(budget(start = "2027-01-01"), date("2026-05-20"), monday)).isEmpty()
    }

    @Test
    fun `views read their stored codes and fall back to the current periods`() {
        BudgetView.entries.forEach { assertThat(BudgetView.fromCode(it.code)).isEqualTo(it) }
        assertThat(BudgetView.fromCode("currentmonth")).isEqualTo(BudgetView.THIS_MONTH)
        assertThat(BudgetView.fromCode(null)).isEqualTo(BudgetView.CURRENT)
        assertThat(BudgetView.fromCode("Weekly")).isEqualTo(BudgetView.CURRENT)
    }

    // Spending

    private val checking = AccountId(1)
    private val savings = AccountId(2)
    private val euros = AccountId(3)
    private val dollars = AccountId(4)
    private val food = CategoryId(10)
    private val fruit = CategoryId(11)
    private val salary = CategoryId(20)
    private val home = ProjectId(30)
    private val kitchen = ProjectId(31)

    private val catalog = ReportCatalog(
        accountCurrencies = mapOf(checking to pln, savings to pln, euros to eur, dollars to usd),
        currencies = mapOf(pln to Currency(pln, 2), eur to Currency(eur, 2), usd to Currency(usd, 2)),
        categoryParents = mapOf(food to null, fruit to food, salary to null),
        projectParents = mapOf(home to null, kitchen to home),
        rates = RateTable(listOf(DatedRate(date("2026-02-01"), eur, pln, BigDecimal("4.30")))),
    )

    private var nextId = 1L

    private fun entry(
        day: String,
        amount: Long,
        category: CategoryId? = null,
        account: AccountId = checking,
        project: ProjectId? = null,
        status: TransactionStatus = TransactionStatus.UNRECONCILED,
        transferAccount: AccountId? = null,
        received: Boolean = false,
        split: Long? = null,
        schedule: Long? = null,
    ) = ReportEntry(
        TransactionId(nextId++), split?.let(::SplitId), date(day), account, amount, category, project, null, null, status,
        transferAccount, received, schedule?.let(::ScheduleId),
    )

    private fun spent(budget: Budget, entries: List<ReportEntry>, periods: List<DateRange> = budget.first(3)) =
        BudgetEngine.run(budget, periods, entries, catalog)

    @Test
    fun `everything but transfers counts in its period with no filter`() {
        val result = spent(
            budget(),
            listOf(
                entry("2026-01-05", -1_000, food),
                entry("2026-01-31", -2_000, salary),
                entry("2026-01-20", 300),
                entry("2026-02-01", -4_000, fruit, project = kitchen, split = 7),
                entry("2026-02-10", -8_000, transferAccount = savings),
                entry("2026-02-10", 8_000, account = savings, transferAccount = checking, received = true),
                entry("2025-12-31", -16_000, food),
                entry("2026-04-01", -32_000, food),
            ),
        )
        assertThat(result.periods.map { it.actualMinor }).containsExactly(-2_700L, -4_000L, 0L).inOrder()
        assertThat(result.unconverted).isEmpty()
    }

    @Test
    fun `a filter set to include transfers still leaves them out`() {
        val result = spent(
            budget(filter = ReportFilter(transfers = TransferMode.INCLUDE)),
            listOf(entry("2026-01-10", -8_000, transferAccount = savings), entry("2026-01-10", -100, food)),
        )
        assertThat(result.periods.first().actualMinor).isEqualTo(-100L)
    }

    @Test
    fun `categories count with their children when asked, and none chooses what has no category`() {
        val entries = listOf(
            entry("2026-01-02", -100, food),
            entry("2026-01-03", -200, fruit),
            entry("2026-01-04", -400, salary),
            entry("2026-01-05", -800),
        )
        fun spentOn(filter: ReportFilter) = spent(budget(filter = filter), entries).periods.first().actualMinor
        assertThat(spentOn(ReportFilter(categories = setOf(Choice(food))))).isEqualTo(-100L)
        assertThat(spentOn(ReportFilter(categories = setOf(Choice(food, withChildren = true))))).isEqualTo(-300L)
        assertThat(spentOn(ReportFilter(categories = setOf(Choice(salary)), noCategory = true))).isEqualTo(-1_200L)
    }

    @Test
    fun `accounts and projects narrow it down`() {
        val entries = listOf(
            entry("2026-01-02", -100, food, project = home),
            entry("2026-01-03", -200, food, project = kitchen),
            entry("2026-01-04", -400, food, account = savings),
        )
        fun spentOn(filter: ReportFilter) = spent(budget(filter = filter), entries).periods.first().actualMinor
        assertThat(spentOn(ReportFilter(accounts = setOf(savings)))).isEqualTo(-400L)
        assertThat(spentOn(ReportFilter(projects = setOf(Choice(home, withChildren = true))))).isEqualTo(-300L)
        assertThat(spentOn(ReportFilter(projects = setOf(Choice(kitchen)), noProject = true))).isEqualTo(-600L)
    }

    @Test
    fun `void entries never count, scheduled repetitions do`() {
        val result = spent(
            budget(),
            listOf(
                entry("2026-01-02", -100, food, status = TransactionStatus.VOID),
                entry("2026-01-03", -200, food, schedule = 5),
            ),
        )
        assertThat(result.periods.first().actualMinor).isEqualTo(-200L)
    }

    @Test
    fun `other currencies convert at the rate of the day, and without one are left out and counted`() {
        val result = spent(
            budget(),
            listOf(
                entry("2026-01-10", -1_000, food, account = euros),
                entry("2026-02-10", -1_000, food, account = euros),
                entry("2026-02-11", -1_000, food, account = dollars),
            ),
        )
        assertThat(result.periods.map { it.actualMinor }).containsExactly(0L, -4_300L, 0L).inOrder()
        assertThat(result.unconverted).containsExactly(eur, 1, usd, 1)
    }

    @Test
    fun `a budget in another currency converts the other way`() {
        val result = spent(budget(currency = eur), listOf(entry("2026-02-10", -4_300, food)))
        assertThat(result.periods[1].actualMinor).isEqualTo(-1_000L)
    }

    @Test
    fun `periods that are not neighbors leave the days between out`() {
        val periods = listOf(range("2026-01-01", "2026-01-31"), range("2026-03-01", "2026-03-31"))
        val result = spent(budget(), listOf(entry("2026-02-10", -100, food), entry("2026-03-10", -200, food)), periods)
        assertThat(result.periods.map { it.actualMinor }).containsExactly(0L, -200L).inOrder()
    }

    @Test
    fun `no periods, nothing counted`() {
        assertThat(spent(budget(), listOf(entry("2026-02-10", -100, food)), emptyList()).periods).isEmpty()
    }
}
