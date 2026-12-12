package app.helsing85.finance.feature.reports

import app.helsing85.finance.core.data.ReportData
import app.helsing85.finance.core.data.ReportLabel
import app.helsing85.finance.core.data.ReportLabels
import app.helsing85.finance.core.domain.report.DatedRate
import app.helsing85.finance.core.domain.report.RateTable
import app.helsing85.finance.core.domain.report.ReportCatalog
import app.helsing85.finance.core.domain.report.ReportEntry
import app.helsing85.finance.core.model.AccountId
import app.helsing85.finance.core.model.CategoryId
import app.helsing85.finance.core.model.Currency
import app.helsing85.finance.core.model.CurrencyCode
import app.helsing85.finance.core.model.ProjectId
import app.helsing85.finance.core.model.ScheduleId
import app.helsing85.finance.core.model.TransactionId
import app.helsing85.finance.core.model.TransactionStatus
import java.math.BigDecimal
import java.time.LocalDate

/** Made-up data for report tests and screenshots: two PLN accounts and a EUR one, over the first months of 2026. */
object SampleReports {
    val today: LocalDate = LocalDate.of(2026, 3, 20)

    private val pln = CurrencyCode("PLN")
    private val eur = CurrencyCode("EUR")
    const val CHECKING = 1L
    const val SAVINGS = 2L
    const val TRAVEL = 3L
    const val FOOD = 10L
    const val GROCERIES = 11L
    const val RESTAURANTS = 12L
    const val HOME = 20L
    const val SALARY = 30L
    const val CAR = 40L
    const val RENOVATION = 50L

    private var next = 1L

    private fun entry(date: String, account: Long, amount: Long, category: Long? = null, payee: String? = null, project: Long? = null, other: Long? = null, received: Boolean = false, id: Long = next++) =
        ReportEntry(
            TransactionId(id), null, LocalDate.parse(date), AccountId(account), amount, category?.let(::CategoryId), project?.let(::ProjectId),
            payee, null, TransactionStatus.CLEARED, other?.let(::AccountId), received,
        )

    private fun month(month: Int, salary: Long, groceries: Long, restaurants: Long, home: Long, car: Long): List<ReportEntry> {
        val day = { d: Int -> "2026-%02d-%02d".format(month, d) }
        val transfer = next++
        return listOf(
            entry(day(1), CHECKING, salary, SALARY, "Employer"),
            entry(day(3), CHECKING, -groceries, GROCERIES, "Corner Shop"),
            entry(day(9), CHECKING, -restaurants, RESTAURANTS, "Pizzeria"),
            entry(day(10), CHECKING, -home, HOME, "Landlord", project = RENOVATION),
            entry(day(14), CHECKING, -car, CAR, "Fuel Station"),
            entry(day(15), CHECKING, -100_000, other = SAVINGS, id = transfer),
            entry(day(15), SAVINGS, 100_000, other = CHECKING, received = true, id = transfer),
            entry(day(18), TRAVEL, -4_500, RESTAURANTS, "Café"),
        )
    }

    val entries: List<ReportEntry> = listOf(entry("2025-12-01", CHECKING, 1_250_000, payee = "Opening balance")) +
        month(1, 820_000, 112_350, 23_400, 250_000, 41_200) +
        month(2, 820_000, 98_760, 31_800, 250_000, 38_900) +
        month(3, 845_000, 87_430, 12_600, 250_000, 44_100)

    private fun label(id: Long, name: String, parent: Long? = null, color: Int? = null) = id to ReportLabel(id, parent, name, color)

    val data = ReportData(
        entries,
        ReportCatalog(
            accountCurrencies = mapOf(AccountId(CHECKING) to pln, AccountId(SAVINGS) to pln, AccountId(TRAVEL) to eur),
            currencies = mapOf(pln to Currency(pln, 2), eur to Currency(eur, 2)),
            categoryParents = mapOf(CategoryId(FOOD) to null, CategoryId(GROCERIES) to CategoryId(FOOD), CategoryId(RESTAURANTS) to CategoryId(FOOD), CategoryId(HOME) to null, CategoryId(SALARY) to null, CategoryId(CAR) to null),
            projectParents = mapOf(ProjectId(RENOVATION) to null),
            rates = RateTable(listOf(DatedRate(LocalDate.of(2026, 1, 2), eur, pln, BigDecimal("4.2861")))),
        ),
        ReportLabels(
            accounts = mapOf(label(CHECKING, "Checking"), label(SAVINGS, "Savings"), label(TRAVEL, "Travel")),
            categories = mapOf(
                label(FOOD, "Food", color = 0xFF2E7D32.toInt()),
                label(GROCERIES, "Groceries", FOOD, 0xFF558B2F.toInt()),
                label(RESTAURANTS, "Restaurants", FOOD, 0xFF9E9D24.toInt()),
                label(HOME, "Home", color = 0xFFEF6C00.toInt()),
                label(SALARY, "Salary", color = 0xFF1565C0.toInt()),
                label(CAR, "Car", color = 0xFF1A237E.toInt()),
            ),
            projects = mapOf(label(RENOVATION, "Renovation")),
            payees = listOf("Café", "Corner Shop", "Employer", "Fuel Station", "Landlord", "Pizzeria"),
            currencies = listOf("EUR", "PLN"),
        ),
    )

    fun state(spec: ReportSpec): ReportUiState = reportUiState(data, spec, today)

    /** [data] with a memo on one line and two coming repetitions of a schedule, one of them overdue. */
    fun stateWithComing(spec: ReportSpec): ReportUiState {
        fun coming(date: String, schedule: Long, amount: Long, category: Long, payee: String) = ReportEntry(
            TransactionId(next++), null, LocalDate.parse(date), AccountId(CHECKING), amount, CategoryId(category), null,
            payee, null, TransactionStatus.UNRECONCILED, scheduleId = ScheduleId(schedule),
        )
        val withMemo = entries.map { if (it.payee == "Pizzeria" && it.date.monthValue == 3) it.copy(memo = "Birthday dinner") else it }
        val extra = listOf(coming("2026-03-19", 1, -18_250, HOME, "Electricity"), coming("2026-03-28", 2, -6_000, CAR, "Insurance"))
        return reportUiState(ReportData(withMemo + extra, data.catalog, data.labels), spec, today)
    }
}
