package app.helsing85.finance.core.data

import app.helsing85.finance.core.domain.schedule.Ending
import app.helsing85.finance.core.domain.schedule.Recurrence
import app.helsing85.finance.core.domain.schedule.Repeat
import com.google.common.truth.Truth.assertThat
import java.time.DayOfWeek.MONDAY
import java.time.DayOfWeek.THURSDAY
import java.time.LocalDate
import org.junit.Test

class ScheduleDraftTest {
    private val date = LocalDate.of(2026, 11, 10)

    private fun ready(draft: ScheduleDraft, on: LocalDate = date) = checkScheduleDraft(draft, on) as ScheduleDraftCheck.Ready

    private fun problems(draft: ScheduleDraft) = (checkScheduleDraft(draft, date) as ScheduleDraftCheck.Problems).fields

    @Test
    fun `every stored rule comes back from its form unchanged`() {
        val rules = listOf(
            Recurrence(Repeat.Once),
            Recurrence(Repeat.Days(90)),
            Recurrence(Repeat.Weeks(2, setOf(MONDAY, THURSDAY)), Ending.After(5), listOf(2, 4)),
            Recurrence(Repeat.Weeks(1)),
            Recurrence(Repeat.Months(1), Ending.On(LocalDate.of(2027, 6, 30))),
        )
        for (rule in rules) for (reminder in listOf(null, 0, 3)) {
            val back = ready(scheduleDraftOf(rule, reminder, date))
            assertThat(back.recurrence).isEqualTo(rule)
            assertThat(back.reminderDays).isEqualTo(reminder)
        }
    }

    @Test
    fun `skipped repetitions are dropped once the date or the pattern changes`() {
        val draft = scheduleDraftOf(Recurrence(Repeat.Months(1), skipped = listOf(2)), null, date)
        assertThat(ready(draft).recurrence.skipped).containsExactly(2)
        assertThat(ready(draft, date.plusDays(1)).recurrence.skipped).isEmpty()
        assertThat(ready(draft.copy(stepText = "2")).recurrence.skipped).isEmpty()
        assertThat(ready(draft.copy(repeatKind = RepeatKind.DAYS)).recurrence.skipped).isEmpty()
    }

    @Test
    fun `once needs no step and has no ending`() {
        val check = ready(ScheduleDraft(repeatKind = RepeatKind.ONCE, stepText = "", endKind = EndKind.AFTER, countText = ""))
        assertThat(check.recurrence).isEqualTo(Recurrence(Repeat.Once))
    }

    @Test
    fun `a step and a count must be whole numbers in range`() {
        assertThat(problems(ScheduleDraft(stepText = ""))).containsExactly(ScheduleField.STEP, ScheduleProblem.REQUIRED)
        assertThat(problems(ScheduleDraft(stepText = "1.5"))).containsExactly(ScheduleField.STEP, ScheduleProblem.NOT_A_NUMBER)
        assertThat(problems(ScheduleDraft(stepText = "0"))).containsExactly(ScheduleField.STEP, ScheduleProblem.TOO_SMALL)
        assertThat(problems(ScheduleDraft(stepText = "1000"))).containsExactly(ScheduleField.STEP, ScheduleProblem.TOO_LARGE)
        assertThat(problems(ScheduleDraft(stepText = "99999999999"))).containsExactly(ScheduleField.STEP, ScheduleProblem.TOO_LARGE)
        assertThat(problems(ScheduleDraft(endKind = EndKind.AFTER, countText = "-1"))).containsExactly(ScheduleField.COUNT, ScheduleProblem.NOT_A_NUMBER)
        assertThat(problems(ScheduleDraft(endKind = EndKind.AFTER, countText = "0"))).containsExactly(ScheduleField.COUNT, ScheduleProblem.TOO_SMALL)
        assertThat(ready(ScheduleDraft(stepText = " 3 ", endKind = EndKind.AFTER, countText = "12")).recurrence)
            .isEqualTo(Recurrence(Repeat.Months(3), Ending.After(12)))
    }

    @Test
    fun `an end date is needed, and not before the first date`() {
        assertThat(problems(ScheduleDraft(endKind = EndKind.ON))).containsExactly(ScheduleField.END_DATE, ScheduleProblem.REQUIRED)
        assertThat(problems(ScheduleDraft(endKind = EndKind.ON, endDate = date.minusDays(1))))
            .containsExactly(ScheduleField.END_DATE, ScheduleProblem.BEFORE_START)
        assertThat(ready(ScheduleDraft(endKind = EndKind.ON, endDate = date)).recurrence.ending).isEqualTo(Ending.On(date))
    }
}
