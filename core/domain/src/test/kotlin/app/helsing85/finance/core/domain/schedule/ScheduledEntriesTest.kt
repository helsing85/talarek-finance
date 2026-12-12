package app.helsing85.finance.core.domain.schedule

import app.helsing85.finance.core.domain.report.DateRange
import app.helsing85.finance.core.domain.report.RateTable
import app.helsing85.finance.core.domain.report.ReportCatalog
import app.helsing85.finance.core.domain.report.ReportDefinition
import app.helsing85.finance.core.domain.report.ReportEngine
import app.helsing85.finance.core.domain.report.ReportEntry
import app.helsing85.finance.core.domain.report.ReportFilter
import app.helsing85.finance.core.domain.report.ReportPeriod
import app.helsing85.finance.core.domain.report.ReportResult
import app.helsing85.finance.core.domain.report.ReportType
import app.helsing85.finance.core.model.AccountId
import app.helsing85.finance.core.model.CategoryId
import app.helsing85.finance.core.model.Currency
import app.helsing85.finance.core.model.CurrencyCode
import app.helsing85.finance.core.model.ProjectId
import app.helsing85.finance.core.model.ScheduleId
import app.helsing85.finance.core.model.Split
import app.helsing85.finance.core.model.SplitId
import app.helsing85.finance.core.model.Transaction
import app.helsing85.finance.core.model.TransactionId
import app.helsing85.finance.core.model.TransactionStatus.CLEARED
import app.helsing85.finance.core.model.TransactionStatus.UNRECONCILED
import app.helsing85.finance.core.model.TransactionStatus.VOID
import app.helsing85.finance.core.model.TransferLeg
import com.google.common.truth.Truth.assertThat
import java.time.DayOfWeek.MONDAY
import java.time.LocalDate
import org.junit.Test

class ScheduledEntriesTest {
    private val pln = CurrencyCode("PLN")
    private val checking = AccountId(1)
    private val savings = AccountId(2)
    private val rent = CategoryId(10)
    private val home = ProjectId(20)
    private val flat = ProjectId(21)
    private val today = LocalDate.of(2026, 11, 10)

    private val catalog = ReportCatalog(
        accountCurrencies = mapOf(checking to pln, savings to pln),
        currencies = mapOf(pln to Currency(pln, 2)),
        categoryParents = mapOf(rent to null),
        projectParents = mapOf(home to null, flat to null),
        rates = RateTable(emptyList()),
    )

    private fun schedule(template: Transaction, repeat: Repeat = Repeat.Months(1), id: Long = 5) =
        Schedule(ScheduleId(id), template, Recurrence(repeat), reminderDays = null)

    private fun template(date: LocalDate, amount: Long = -1000) =
        Transaction(TransactionId.NEW, date, checking, rent, home, "Landlord", amount, "memo", UNRECONCILED)

    @Test
    fun `each repetition up to the last day gives an entry on its own date`() {
        val entries = schedule(template(LocalDate.of(2026, 11, 15))).reportEntries(LocalDate.of(2027, 1, 15), MONDAY)
        assertThat(entries.map { it.date.toString() }).containsExactly("2026-11-15", "2026-12-15", "2027-01-15").inOrder()
        assertThat(entries.first()).isEqualTo(
            ReportEntry(
                TransactionId.NEW, null, LocalDate.of(2026, 11, 15), checking, -1000, rent, home, "Landlord", "memo",
                UNRECONCILED, null, false, ScheduleId(5),
            ),
        )
        assertThat(entries.all { it.isScheduled }).isTrue()
    }

    @Test
    fun `split lines and transfers give the same entries as a stored transaction`() {
        val template = template(LocalDate.of(2026, 11, 15), -3000).copy(
            categoryId = null,
            splits = listOf(
                Split(SplitId(1), rent, null, -1000, "part", null),
                Split(SplitId(2), null, flat, -2000, "to savings", TransferLeg(savings, 2000, VOID)),
            ),
        )
        val entries = schedule(template, Repeat.Once).reportEntries(LocalDate.of(2026, 12, 31), MONDAY)
        assertThat(entries.map { listOf(it.splitId?.value, it.accountId.value, it.amountMinor, it.categoryId?.value, it.projectId?.value, it.memo, it.status, it.transferAccountId?.value, it.received) })
            .containsExactly(
                listOf(1L, 1L, -1000L, 10L, null, "part", UNRECONCILED, null, false),
                listOf(2L, 1L, -2000L, null, 21L, "to savings", UNRECONCILED, 2L, false),
                listOf(2L, 2L, 2000L, null, 21L, "to savings", VOID, 1L, true),
            ).inOrder()

        val plain = schedule(template(LocalDate.of(2026, 11, 15)).copy(categoryId = null, transfer = TransferLeg(savings, 1000, CLEARED)), Repeat.Once)
            .reportEntries(LocalDate.of(2026, 12, 31), MONDAY)
        assertThat(plain.map { listOf(it.accountId.value, it.amountMinor, it.projectId?.value, it.status, it.transferAccountId?.value, it.received) })
            .containsExactly(
                listOf(1L, -1000L, 20L, UNRECONCILED, 2L, false),
                listOf(2L, 1000L, 20L, CLEARED, 1L, true),
            ).inOrder()
    }

    @Test
    fun `a summary counts overdue repetitions on their own dates`() {
        val entries = schedule(template(LocalDate.of(2026, 10, 1))).reportEntries(LocalDate.of(2026, 11, 30), MONDAY)
        val october = ReportDefinition(ReportType.BY_CATEGORY, ReportPeriod.Custom(DateRange(LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 31))), ReportFilter(), pln)
        val result = ReportEngine.run(october, entries, catalog, today) as ReportResult.Summary
        assertThat(result.groups.single().totalMinor).isEqualTo(-1000)
    }

    @Test
    fun `cash flow expects repetitions waiting on or before today tomorrow`() {
        val stored = ReportEntry(TransactionId(1), null, LocalDate.of(2026, 11, 1), checking, 50_000, null, null, null, null, CLEARED)
        val scheduled = listOf(
            schedule(template(LocalDate.of(2026, 10, 25)), id = 5),
            schedule(template(today, -200), Repeat.Once, id = 6),
            schedule(template(today.plusDays(1), -30), Repeat.Once, id = 7),
            schedule(template(today.plusDays(3), -4), Repeat.Once, id = 8),
        ).flatMap { it.reportEntries(LocalDate.of(2026, 11, 30), MONDAY) }
        val period = ReportPeriod.Custom(DateRange(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30)))
        val result = ReportEngine.run(ReportDefinition(ReportType.CASH_FLOW, period, ReportFilter(), pln), listOf(stored) + scheduled, catalog, today)
            as ReportResult.CashFlow
        assertThat(result.openingMinor).isEqualTo(0)
        // 25 October is overdue and 25 November is not; today's and tomorrow's join it tomorrow.
        assertThat(result.points.map { it.date.toString() to it.balanceMinor }).containsExactly(
            "2026-11-01" to 50_000L,
            "2026-11-11" to 50_000L - 1000 - 200 - 30,
            "2026-11-13" to 50_000L - 1000 - 200 - 30 - 4,
            "2026-11-25" to 50_000L - 1000 - 200 - 30 - 4 - 1000,
        ).inOrder()
    }

    @Test
    fun `cash flow puts overdue repetitions before the range into the range`() {
        val scheduled = schedule(template(LocalDate.of(2026, 10, 25)), Repeat.Once).reportEntries(LocalDate.of(2026, 12, 31), MONDAY)
        val period = ReportPeriod.Custom(DateRange(LocalDate.of(2026, 11, 20), LocalDate.of(2026, 12, 31)))
        val result = ReportEngine.run(ReportDefinition(ReportType.CASH_FLOW, period, ReportFilter(), pln), scheduled, catalog, today)
            as ReportResult.CashFlow
        assertThat(result.openingMinor).isEqualTo(-1000)
        assertThat(result.points).isEmpty()
    }
}
