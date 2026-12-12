package app.helsing85.finance.feature.schedules

import app.helsing85.finance.core.data.EditorChoices
import app.helsing85.finance.core.database.AccountOverviewRow
import app.helsing85.finance.core.database.NamedChoiceRow
import app.helsing85.finance.core.domain.schedule.Ending
import app.helsing85.finance.core.domain.schedule.Recurrence
import app.helsing85.finance.core.domain.schedule.Repeat
import app.helsing85.finance.core.domain.schedule.Schedule
import app.helsing85.finance.core.model.AccountId
import app.helsing85.finance.core.model.CategoryId
import app.helsing85.finance.core.model.ScheduleId
import app.helsing85.finance.core.model.ProjectId
import app.helsing85.finance.core.model.Split
import app.helsing85.finance.core.model.SplitId
import app.helsing85.finance.core.model.Transaction
import app.helsing85.finance.core.model.TransactionId
import app.helsing85.finance.core.model.TransactionStatus.UNRECONCILED
import app.helsing85.finance.core.model.TransferLeg
import java.time.DayOfWeek
import java.time.LocalDate

/** Made-up schedules for screenshots and tests. */
object SampleSchedules {
    val today: LocalDate = LocalDate.of(2026, 11, 10)

    val choices = EditorChoices(
        accounts = listOf(
            AccountOverviewRow(1, 0, false, "Checking", "Bank", "PLN", 2, 0),
            AccountOverviewRow(2, 1, false, "Savings", "Bank", "PLN", 2, 0),
        ),
        categories = listOf(
            NamedChoiceRow(10, null, null, "Home", 0xFF3F51B5.toInt()),
            NamedChoiceRow(11, 10, "Home", "Rent", 0xFF3F51B5.toInt()),
            NamedChoiceRow(12, null, null, "Salary", 0xFF4CAF50.toInt()),
            NamedChoiceRow(13, null, null, "Subscriptions", 0xFFFF9800.toInt()),
        ),
        projects = listOf(NamedChoiceRow(20, null, null, "Flat", null)),
        payees = emptyList(),
        memos = emptyList(),
    )

    private fun schedule(id: Long, date: LocalDate, payee: String?, amount: Long, category: Long?, repeat: Repeat, ending: Ending = Ending.Never, reminder: Int? = null) =
        Schedule(
            ScheduleId(id),
            Transaction(TransactionId.NEW, date, AccountId(1), category?.let(::CategoryId), null, payee, amount, null, UNRECONCILED),
            Recurrence(repeat, ending),
            reminder,
        )

    val schedules = listOf(
        schedule(1, today.minusDays(3), "Electricity", -18_250, 10, Repeat.Months(2), reminder = 3),
        schedule(2, today, "Gym", -12_900, 13, Repeat.Months(1), Ending.After(4), reminder = 0),
        schedule(3, today.plusDays(5), "Landlord", -250_000, 11, Repeat.Months(1), reminder = 7)
            .let { it.copy(template = it.template.copy(projectId = ProjectId(20), memo = "Flat 4B")) },
        schedule(4, today.plusDays(20), "Employer", 820_000, 12, Repeat.Months(1)),
        schedule(5, today.plusDays(4), null, -50_000, null, Repeat.Weeks(2, setOf(DayOfWeek.MONDAY, DayOfWeek.FRIDAY)), Ending.On(LocalDate.of(2027, 6, 30)))
            .let { it.copy(template = it.template.copy(transfer = TransferLeg(AccountId(2), 50_000, UNRECONCILED))) },
        schedule(6, LocalDate.of(2027, 1, 15), "Insurance", -96_000, null, Repeat.Months(12), reminder = 14)
            .let {
                it.copy(
                    template = it.template.copy(
                        splits = listOf(Split(SplitId(1), CategoryId(10), null, -60_000, null, null), Split(SplitId(2), CategoryId(13), null, -36_000, null, null)),
                    ),
                )
            },
        schedule(7, LocalDate.of(2027, 4, 1), "Car tax", -40_000, null, Repeat.Once),
    )

    val state = SchedulesUiState.Ready(scheduleGroups(schedules, choices, today, DayOfWeek.MONDAY), today, firstAccountId = 1)
}
