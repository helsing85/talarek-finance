package app.helsing85.finance.core.domain.schedule

import app.helsing85.finance.core.model.AccountId
import app.helsing85.finance.core.model.ScheduleId
import app.helsing85.finance.core.model.Transaction
import app.helsing85.finance.core.model.TransactionId
import app.helsing85.finance.core.model.TransactionStatus.UNRECONCILED
import com.google.common.truth.Truth.assertThat
import java.time.DayOfWeek.MONDAY
import java.time.LocalDate
import org.junit.Test

class DueRemindersTest {
    private val today = LocalDate.of(2026, 11, 10)

    private fun schedule(id: Long, date: LocalDate, reminder: Int?, recurrence: Recurrence = Recurrence(Repeat.Months(1))) = Schedule(
        ScheduleId(id),
        Transaction(TransactionId.NEW, date, AccountId(1), null, null, "P$id", -100, null, UNRECONCILED),
        recurrence,
        reminder,
    )

    @Test
    fun `a reminder is due from its start until the repetition is dealt with`() {
        val due = dueReminders(
            listOf(
                schedule(1, today.plusDays(3), 3), // starts today
                schedule(2, today.plusDays(4), 3), // starts tomorrow
                schedule(3, today.minusDays(5), 0), // overdue, still due
                schedule(4, today, null), // no reminder
                schedule(5, today, 0), // on the day
            ),
            today, MONDAY,
        )
        assertThat(due.map { it.first.id.value }).containsExactly(3L, 5L, 1L).inOrder()
        assertThat(due.last().second).isEqualTo(Occurrence(today.plusDays(3), 1))
    }

    @Test
    fun `a skipped first repetition reminds of the next one`() {
        val skippedFirst = schedule(6, today.minusDays(1), 2, Recurrence(Repeat.Days(2), skipped = listOf(1)))
        val due = dueReminders(listOf(skippedFirst), today, MONDAY).single()
        assertThat(due.second).isEqualTo(Occurrence(today.plusDays(1), 2))
        assertThat(dueReminders(listOf(schedule(7, today, 0, Recurrence(Repeat.Once, Ending.After(0)))), today, MONDAY)).isEmpty()
    }
}
