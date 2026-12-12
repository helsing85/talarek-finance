package app.helsing85.finance.core.data.demo

import app.helsing85.finance.core.data.AccountInput
import app.helsing85.finance.core.data.BudgetRepository
import app.helsing85.finance.core.data.BudgetSaveResult
import app.helsing85.finance.core.data.CATEGORY_PALETTE
import app.helsing85.finance.core.data.CatalogRepository
import app.helsing85.finance.core.data.CatalogResult
import app.helsing85.finance.core.data.DatabaseHolder
import app.helsing85.finance.core.data.HierarchyKind
import app.helsing85.finance.core.data.LedgerRepository
import app.helsing85.finance.core.data.SaveResult
import app.helsing85.finance.core.data.SavedReportRepository
import app.helsing85.finance.core.data.ScheduleRepository
import app.helsing85.finance.core.data.ScheduleSaveResult
import app.helsing85.finance.core.domain.budget.Budget
import app.helsing85.finance.core.domain.report.Choice
import app.helsing85.finance.core.domain.report.ReportDefinition
import app.helsing85.finance.core.domain.report.ReportFilter
import app.helsing85.finance.core.domain.report.ReportPeriod
import app.helsing85.finance.core.domain.report.ReportType
import app.helsing85.finance.core.domain.report.SignFilter
import app.helsing85.finance.core.domain.report.TransferMode
import app.helsing85.finance.core.domain.schedule.Ending
import app.helsing85.finance.core.domain.schedule.Recurrence
import app.helsing85.finance.core.domain.schedule.Repeat
import app.helsing85.finance.core.domain.schedule.Schedule
import app.helsing85.finance.core.model.AccountId
import app.helsing85.finance.core.model.BudgetId
import app.helsing85.finance.core.model.CategoryId
import app.helsing85.finance.core.model.Currency
import app.helsing85.finance.core.model.CurrencyCode
import app.helsing85.finance.core.model.ProjectId
import app.helsing85.finance.core.model.ScheduleId
import app.helsing85.finance.core.model.Split
import app.helsing85.finance.core.model.SplitId
import app.helsing85.finance.core.model.Transaction
import app.helsing85.finance.core.model.TransactionId
import app.helsing85.finance.core.model.TransactionStatus
import app.helsing85.finance.core.model.TransferLeg
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import kotlin.random.Random

/**
 * Fills an empty database with a made-up household's money for the help pages' screenshots: accounts in three groups
 * and three currencies, about a year and a half of transactions with splits, transfers and every status, schedules
 * with a reminder due, budgets over and under their plan, saved reports and exchange rates. Everything goes through the
 * repositories the app uses, so every row is one the app could have written. The same [today] and [names] always give
 * the same data.
 */
class DemoData(private val holder: DatabaseHolder, private val names: DemoNames, private val today: LocalDate) {
    private val catalog = CatalogRepository(holder)
    private val ledger = LedgerRepository(holder)
    private val schedules = ScheduleRepository(holder) { DayOfWeek.MONDAY }
    private val budgets = BudgetRepository(holder) { DayOfWeek.MONDAY }
    private val reports = SavedReportRepository(holder)
    private val random = Random(85)
    private val start: LocalDate = YearMonth.from(today).minusMonths(17).atDay(1)

    private val main = Currency(CurrencyCode(names.main), 2)
    private val foreign = Currency(CurrencyCode(names.foreign), 2)
    private val broker = Currency(CurrencyCode(names.broker), 2)

    private var current = AccountId(0)
    private var wallet = AccountId(0)
    private var card = AccountId(0)
    private var savings = AccountId(0)
    private var foreignAccount = AccountId(0)
    private var brokerage = AccountId(0)
    private var retirement = AccountId(0)
    private var loan = AccountId(0)
    private val categories = mutableMapOf<String, CategoryId>()
    private val projects = mutableMapOf<String, ProjectId>()

    /** The main currency's units per one unit of the other currency, on the first of each month. */
    private fun rate(currency: Currency, month: YearMonth): BigDecimal {
        val base = when (currency.code.value) {
            "EUR" -> if (names.main == "PLN") 4.27 else 1.0
            "USD" -> if (names.main == "PLN") 3.98 else 0.93
            "GBP" -> 1.17
            else -> 1.0
        }
        val wobble = 1 + 0.015 * kotlin.math.sin(month.monthValue + month.year * 0.7)
        return BigDecimal(base * wobble).setScale(4, RoundingMode.HALF_UP)
    }

    suspend fun fill() {
        accounts()
        hierarchy()
        rates()
        history()
        scheduleList()
        budgetList()
        reportList()
    }

    private fun done(result: CatalogResult): Long = (result as? CatalogResult.Done)?.id ?: error("Refused: $result")

    private suspend fun accounts() {
        val a = names.accounts
        val g = names.groups
        val everyday = done(catalog.saveGroup(null, g.everyday, 0, emptySet()))
        val saving = done(catalog.saveGroup(null, g.savings, 1, emptySet()))
        val debts = done(catalog.saveGroup(null, g.debts, 2, emptySet()))
        var position = 0
        suspend fun account(name: String, type: String, currency: Currency, group: Long, note: String? = null, opening: Long = 0, closed: Boolean = false) =
            AccountId(done(catalog.saveAccount(AccountInput(null, name, type, currency, note, closed, position++, setOf(group), opening, start.minusDays(1)))))
        current = account(a.current, "Bank", main, everyday, a.currentNote, money(5200.0))
        wallet = account(a.wallet, "Cash", main, everyday, opening = money(180.0))
        card = account(a.card, "CCard", main, everyday, a.cardNote)
        savings = account(a.savings, "Bank", main, saving, opening = money(14000.0))
        foreignAccount = account(a.foreign, "Bank", foreign, saving, opening = 85_000)
        brokerage = account(a.brokerage, "Invst", broker, saving, opening = 420_000)
        retirement = account(a.retirement, "Retir", main, saving, opening = money(23000.0))
        loan = account(a.loan, "Loan", main, debts, a.loanNote, money(-48000.0))
        val old = account(a.oldSavings, "Bank", main, saving, opening = money(3100.0))
        save(start.plusDays(20), old, null, null, money(-3100.0), names.memos.monthlySaving, transfer = savings)
        catalog.saveAccount(AccountInput(old.value, a.oldSavings, "Bank", main, null, true, position - 1, setOf(saving)))
    }

    private suspend fun hierarchy() {
        val c = names.categories
        val tree = listOf(
            c.income to listOf(c.salary, c.bonus, c.interest, c.dividends),
            c.home to listOf(c.rent, c.electricity, c.internet, c.repairs),
            c.food to listOf(c.groceries, c.eatingOut),
            c.transport to listOf(c.fuel, c.publicTransport, c.insurance, c.service),
            c.household to emptyList(),
            c.leisure to listOf(c.sport, c.cinema, c.travel),
            c.health to listOf(c.pharmacy),
            c.phone to emptyList(),
            c.gifts to emptyList(),
        )
        tree.forEachIndexed { index, (parent, children) ->
            val color = CATEGORY_PALETTE[listOf(0, 2, 3, 1, 7, 5, 8, 6, 4)[index]]
            val parentId = done(catalog.saveHierarchyItem(HierarchyKind.CATEGORY, null, parent, null, color))
            categories[parent] = CategoryId(parentId)
            children.forEach { categories[it] = CategoryId(done(catalog.saveHierarchyItem(HierarchyKind.CATEGORY, null, it, parentId))) }
        }
        val p = names.projects
        projects[p.holiday] = ProjectId(done(catalog.saveHierarchyItem(HierarchyKind.PROJECT, null, p.holiday, null)))
        val renovation = done(catalog.saveHierarchyItem(HierarchyKind.PROJECT, null, p.renovation, null))
        projects[p.renovation] = ProjectId(renovation)
        projects[p.kitchen] = ProjectId(done(catalog.saveHierarchyItem(HierarchyKind.PROJECT, null, p.kitchen, renovation)))
        projects[p.garden] = ProjectId(done(catalog.saveHierarchyItem(HierarchyKind.PROJECT, null, p.garden, renovation)))
    }

    private suspend fun rates() {
        var month = YearMonth.from(start).minusMonths(1)
        while (month <= YearMonth.from(today)) {
            catalog.saveRate(null, month.atDay(1), foreign, main, rate(foreign, month))
            catalog.saveRate(null, month.atDay(1), broker, main, rate(broker, month))
            month = month.plusMonths(1)
        }
    }

    /** [units] in the złoty household's terms, as minor units of the main currency. */
    private fun money(units: Double): Long = BigDecimal(units * names.scale).setScale(2, RoundingMode.HALF_UP).movePointRight(2).toLong()

    private fun around(units: Double, spread: Double = 0.25): Long = money(units * (1 + spread * (random.nextDouble() * 2 - 1)))

    private fun statusOn(date: LocalDate): TransactionStatus = when {
        date < today.minusDays(40) -> TransactionStatus.RECONCILED
        date < today.minusDays(6) -> TransactionStatus.CLEARED
        else -> TransactionStatus.UNRECONCILED
    }

    private fun cat(name: String) = categories.getValue(name)

    private suspend fun save(
        date: LocalDate,
        account: AccountId,
        payee: String?,
        category: CategoryId?,
        amount: Long,
        memo: String? = null,
        project: ProjectId? = null,
        transfer: AccountId? = null,
        received: Long? = null,
        splits: List<Split> = emptyList(),
        status: TransactionStatus = statusOn(date),
        ahead: Boolean = false,
    ) {
        if (date > today && !ahead) return
        val leg = transfer?.let { TransferLeg(it, received ?: -amount, status) }
        val transaction = Transaction(TransactionId.NEW, date, account, category, project, payee, amount, memo, status, splits, leg)
        val result = ledger.save(transaction)
        check(result is SaveResult.Saved) { "Refused on $date: $result" }
    }

    private fun line(category: CategoryId?, amount: Long, memo: String? = null, project: ProjectId? = null) =
        Split(SplitId(0), category, project, amount, memo, null)

    private suspend fun history() {
        val c = names.categories
        val p = names.payees
        val m = names.memos
        var month = YearMonth.from(start)
        val holidayMonth = YearMonth.from(today).minusMonths(5)
        while (month <= YearMonth.from(today)) {
            fun day(d: Int) = month.atDay(d.coerceAtMost(month.lengthOfMonth()))
            save(day(10), current, p.employer, cat(c.salary), money(9800.0))
            if (month.monthValue == 12 || month.monthValue == 6) save(day(20), current, p.employer, cat(c.bonus), money(2500.0))
            save(day(1), current, p.landlord, cat(c.rent), money(-2400.0))
            save(day(14), current, p.power, cat(c.electricity), -around(210.0, 0.3))
            save(day(18), current, p.isp, cat(c.internet), money(-79.0))
            save(day(22), current, p.mobile, cat(c.phone), money(-55.0))
            save(day(11), current, null, null, money(-1000.0), m.monthlySaving, transfer = savings)
            save(day(12), current, p.bank, null, money(-1200.0), m.loanInstalment, transfer = loan)
            save(day(3), current, p.bank, null, money(-800.0), m.cashMachine, transfer = wallet)
            save(day(28), savings, p.bank, cat(c.interest), around(40.0, 0.2))
            if (month.monthValue % 3 == 0) {
                val sent = money(-1500.0)
                val received = BigDecimal(-sent).divide(rate(foreign, month), 0, RoundingMode.HALF_UP).toLong()
                save(day(15), current, p.bank, null, sent, m.exchange, transfer = foreignAccount, received = received)
                save(day(25), brokerage, p.broker, cat(c.dividends), 3_000L + random.nextLong(2_500))
            }
            save(day(12), current, null, null, money(-600.0), null, transfer = retirement)

            var cardSpent = 0L
            repeat(12) {
                val date = day(1 + random.nextInt(28))
                val shop = p.supermarkets[random.nextInt(p.supermarkets.size)]
                val amount = -around(160.0, 0.6)
                if (it == 0) {
                    val household = -around(45.0, 0.4)
                    save(date, card, shop, null, amount + household, splits = listOf(line(cat(c.groceries), amount), line(cat(c.household), household)))
                    cardSpent += amount + household
                } else if (it % 4 == 0) {
                    save(date, wallet, shop, cat(c.groceries), amount)
                } else {
                    save(date, card, shop, cat(c.groceries), amount)
                    cardSpent += amount
                }
            }
            repeat(3) {
                val date = day(1 + random.nextInt(28))
                val amount = -around(if (month == YearMonth.from(today).minusMonths(1)) 190.0 else 110.0, 0.5)
                val memo = listOf(m.lunch, m.dinner, null)[it]
                save(date, card, p.restaurants[it % p.restaurants.size], cat(c.eatingOut), amount, memo)
                cardSpent += amount
            }
            repeat(2) {
                val amount = -around(260.0, 0.2)
                save(day(5 + it * 14), card, p.fuel[it], cat(c.fuel), amount)
                cardSpent += amount
            }
            save(day(2), wallet, p.transit, cat(c.publicTransport), money(-110.0))
            repeat(4) { save(day(3 + it * 7), wallet, p.restaurants[2], cat(c.eatingOut), -around(18.0, 0.3)) }
            save(day(6), card, p.gym, cat(c.sport), money(-139.0))
            cardSpent += money(-139.0)
            if (random.nextInt(3) == 0) save(day(19), wallet, p.cinema, cat(c.cinema), -around(70.0))
            if (random.nextInt(2) == 0) save(day(9), wallet, p.pharmacy, cat(c.pharmacy), -around(60.0, 0.5))
            if (month.monthValue == 4 || month.monthValue == 10) {
                val service = -around(650.0)
                save(day(8), card, p.garage, cat(c.service), service)
                cardSpent += service
            }
            if (month.monthValue == 3) save(day(16), current, p.insurer, cat(c.insurance), money(-1450.0))
            if (month.monthValue % 4 == 1) save(day(24), wallet, null, cat(c.gifts), -around(150.0), m.birthday)
            val next = month.plusMonths(1).atDay(4)
            if (cardSpent != 0L) save(next, current, p.bank, null, cardSpent, m.cardRepayment, transfer = card)

            if (month == holidayMonth) holiday(month)
            if (month >= YearMonth.from(today).minusMonths(3) && month < YearMonth.from(today)) renovation(month)
            month = month.plusMonths(1)
        }
        // A bill paid ahead, a refund, and a void cheque.
        save(today.plusDays(3), current, p.insurer, cat(c.insurance), money(-320.0), status = TransactionStatus.UNRECONCILED, ahead = true)
        save(today.minusDays(2), card, p.supermarkets[0], cat(c.groceries), money(35.0), m.returned)
        save(today.minusDays(9), current, p.garage, cat(c.service), money(-90.0), status = TransactionStatus.VOID)
    }

    private suspend fun holiday(month: YearMonth) {
        val c = names.categories
        val p = names.payees
        val project = projects.getValue(names.projects.holiday)
        save(month.atDay(2), card, p.airline, cat(c.travel), money(-2300.0), names.memos.flights, project)
        save(month.atDay(14), foreignAccount, p.hotel, cat(c.travel), -48_000, null, project)
        repeat(5) {
            save(month.atDay(15 + it), foreignAccount, p.restaurants[it % p.restaurants.size], cat(c.eatingOut), -(2_500L + random.nextLong(4_000)), null, project)
        }
        save(month.atDay(17), foreignAccount, p.fuel[0], cat(c.fuel), -7_400, null, project)
    }

    private suspend fun renovation(month: YearMonth) {
        val c = names.categories
        val p = names.payees
        val m = names.memos
        val kitchen = projects.getValue(names.projects.kitchen)
        val garden = projects.getValue(names.projects.garden)
        val paint = -around(380.0, 0.2)
        val tiles = -around(1200.0, 0.2)
        val seeds = -around(90.0, 0.3)
        save(
            month.atDay(7), current, p.diy, null, paint + tiles + seeds,
            splits = listOf(
                line(cat(c.repairs), paint, m.paint, kitchen),
                line(cat(c.repairs), tiles, m.tiles, kitchen),
                line(cat(c.household), seeds, m.seeds, garden),
            ),
        )
        save(month.atDay(21), card, p.furniture, cat(c.repairs), -around(900.0, 0.3), null, kitchen)
    }

    private suspend fun scheduleList() {
        val c = names.categories
        val p = names.payees
        val m = names.memos
        fun nextDay(d: Int): LocalDate {
            val here = YearMonth.from(today).atDay(d)
            return if (here > today) here else YearMonth.from(today).plusMonths(1).atDay(d)
        }
        suspend fun schedule(template: Transaction, recurrence: Recurrence, reminder: Int?) {
            val result = schedules.save(Schedule(ScheduleId.NEW, template, recurrence, reminder))
            check(result is ScheduleSaveResult.Saved) { "Refused: $result" }
        }
        fun template(date: LocalDate, account: AccountId, payee: String?, category: CategoryId?, amount: Long, memo: String? = null, transfer: AccountId? = null) =
            Transaction(
                TransactionId.NEW, date, account, category, null, payee, amount, memo, TransactionStatus.UNRECONCILED,
                transfer = transfer?.let { TransferLeg(it, -amount, TransactionStatus.UNRECONCILED) },
            )
        schedule(template(nextDay(1), current, p.landlord, cat(c.rent), money(-2400.0)), Recurrence(Repeat.Months(1)), 3)
        schedule(template(nextDay(10), current, p.employer, cat(c.salary), money(9800.0)), Recurrence(Repeat.Months(1)), null)
        schedule(template(today.minusDays(2), current, p.isp, cat(c.internet), money(-79.0)), Recurrence(Repeat.Months(1)), 2)
        schedule(template(nextDay(11), current, null, null, money(-1000.0), m.monthlySaving, savings), Recurrence(Repeat.Months(1)), null)
        schedule(template(today.plusDays(4), card, p.gym, cat(c.sport), money(-139.0)), Recurrence(Repeat.Weeks(2)), 1)
        schedule(template(today.plusDays(26), current, p.insurer, cat(c.insurance), money(-1450.0)), Recurrence(Repeat.Once), 7)
        schedule(template(nextDay(12), current, p.bank, null, money(-1200.0), m.loanInstalment, loan), Recurrence(Repeat.Months(1), Ending.After(40)), 2)
    }

    private suspend fun budgetList() {
        val c = names.categories
        val b = names.budgets
        val code = main.code
        val since = YearMonth.from(today).minusMonths(11).atDay(1)
        suspend fun budget(value: Budget) {
            val result = budgets.save(value)
            check(result is BudgetSaveResult.Saved) { "Refused: $result" }
        }
        budget(Budget(BudgetId.NEW, b.groceries, code, money(-1500.0), since, Repeat.Months(1), description = b.description, filter = ReportFilter(categories = setOf(Choice(cat(c.groceries))))))
        budget(Budget(BudgetId.NEW, b.eatingOut, code, money(-300.0), since, Repeat.Months(1), filter = ReportFilter(categories = setOf(Choice(cat(c.eatingOut))))))
        budget(Budget(BudgetId.NEW, b.car, code, money(-9000.0), today.withDayOfYear(1), Repeat.Months(12), filter = ReportFilter(categories = setOf(Choice(cat(c.transport), withChildren = true)))))
        val holidayMonth = YearMonth.from(today).minusMonths(5)
        budget(
            Budget(
                BudgetId.NEW, b.holiday, code, money(-6000.0), holidayMonth.atDay(1), Repeat.Once, Ending.On(holidayMonth.atEndOfMonth()),
                filter = ReportFilter(projects = setOf(Choice(projects.getValue(names.projects.holiday)))),
            ),
        )
    }

    private suspend fun reportList() {
        val r = names.reports
        val code = main.code
        val expenses = ReportFilter(sign = SignFilter.EXPENSES, transfers = TransferMode.NEVER)
        reports.save(null, r.expenses, ReportDefinition(ReportType.BY_CATEGORY, ReportPeriod.ThisMonth, expenses, code))
        reports.save(null, r.payees, ReportDefinition(ReportType.BY_PAYEE, ReportPeriod.LastMonth, expenses, code))
        reports.save(null, r.cashFlow, ReportDefinition(ReportType.CASH_FLOW, ReportType.CASH_FLOW.defaultPeriod, ReportFilter(), code))
        reports.save(null, r.monthly, ReportDefinition(ReportType.MONTHLY, ReportPeriod.ThisYear, ReportFilter(), code))
        reports.save(null, r.accounts, ReportDefinition(ReportType.BY_ACCOUNT, ReportPeriod.ThisYear, expenses, code))
        val holiday = ReportFilter(projects = setOf(Choice(projects.getValue(names.projects.holiday))))
        reports.save(null, r.holiday, ReportDefinition(ReportType.TRANSACTIONS, ReportPeriod.Days(-365, 0), holiday, code))
    }
}
