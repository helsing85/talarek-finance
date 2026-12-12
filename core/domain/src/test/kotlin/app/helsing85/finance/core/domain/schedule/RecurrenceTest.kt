package app.helsing85.finance.core.domain.schedule

import app.helsing85.finance.core.domain.schedule.Recurrence.Advanced
import com.google.common.truth.Truth.assertThat
import java.time.DayOfWeek.FRIDAY
import java.time.DayOfWeek.MONDAY
import java.time.DayOfWeek.SATURDAY
import java.time.DayOfWeek.SUNDAY
import java.time.DayOfWeek.THURSDAY
import java.time.DayOfWeek.TUESDAY
import java.time.DayOfWeek.WEDNESDAY
import java.time.LocalDate
import org.junit.Test

class RecurrenceTest {
    private fun d(text: String) = LocalDate.parse(text)

    private fun Recurrence.dates(start: String, last: String = "2100-01-01", firstDay: java.time.DayOfWeek = MONDAY) =
        occurrences(d(start), firstDay).takeWhile { it.date <= d(last) }.map { it.date.toString() }.toList()

    // Pattern grammar

    @Test
    fun `reads every pattern form, ignoring case`() {
        assertThat(Repeat.fromCode("O")).isEqualTo(Repeat.Once)
        assertThat(Repeat.fromCode("o")).isEqualTo(Repeat.Once)
        assertThat(Repeat.fromCode("D90")).isEqualTo(Repeat.Days(90))
        assertThat(Repeat.fromCode("d3")).isEqualTo(Repeat.Days(3))
        assertThat(Repeat.fromCode("M1")).isEqualTo(Repeat.Months(1))
        assertThat(Repeat.fromCode("m12")).isEqualTo(Repeat.Months(12))
        assertThat(Repeat.fromCode("W2")).isEqualTo(Repeat.Weeks(2))
        assertThat(Repeat.fromCode("W1:Mo,Th")).isEqualTo(Repeat.Weeks(1, setOf(MONDAY, THURSDAY)))
        assertThat(Repeat.fromCode("w3:sa, SU")).isEqualTo(Repeat.Weeks(3, setOf(SATURDAY, SUNDAY)))
    }

    @Test
    fun `reads a step of 0 as 1`() {
        assertThat(Repeat.fromCode("D0")).isEqualTo(Repeat.Days(1))
        assertThat(Repeat.fromCode("M00")).isEqualTo(Repeat.Months(1))
        assertThat(Repeat.fromCode("W0:Fr")).isEqualTo(Repeat.Weeks(1, setOf(FRIDAY)))
    }

    @Test
    fun `reads anything else as once`() {
        for (code in listOf(null, "", "X", "D", "M", "W", "D-1", "M1.5", " M1", "M1 ", "Y1", "O1", "W1:", "D99999999999")) {
            assertThat(Repeat.fromCode(code)).isEqualTo(Repeat.Once)
        }
    }

    @Test
    fun `ignores unknown week days, leaving a plain weekly pattern when none is known`() {
        assertThat(Repeat.fromCode("W1:Mo,Xx,Monday")).isEqualTo(Repeat.Weeks(1, setOf(MONDAY)))
        assertThat(Repeat.fromCode("W2:xx")).isEqualTo(Repeat.Weeks(2))
        assertThat(Repeat.fromCode("W2:Mo:Tu")).isEqualTo(Repeat.Weeks(2, setOf(MONDAY)))
    }

    @Test
    fun `writes patterns as the old app does, days from Sunday`() {
        assertThat(Repeat.Once.code).isEqualTo("O")
        assertThat(Repeat.Days(90).code).isEqualTo("D90")
        assertThat(Repeat.Months(2).code).isEqualTo("M2")
        assertThat(Repeat.Weeks(1).code).isEqualTo("W1")
        assertThat(Repeat.Weeks(2, setOf(SATURDAY, MONDAY, SUNDAY)).code).isEqualTo("W2:Su,Mo,Sa")
        for (code in listOf("O", "D1", "D90", "M1", "M12", "W1", "W2:Mo,Th", "W1:Su,Mo,Tu,We,Th,Fr,Sa")) {
            assertThat(Repeat.fromCode(code).code).isEqualTo(code)
        }
    }

    @Test
    fun `reads and writes endings`() {
        assertThat(Ending.fromCode(null)).isEqualTo(Ending.Never)
        assertThat(Ending.fromCode("")).isEqualTo(Ending.Never)
        assertThat(Ending.fromCode("N")).isEqualTo(Ending.Never)
        assertThat(Ending.fromCode("A5")).isEqualTo(Ending.After(5))
        assertThat(Ending.fromCode("a0")).isEqualTo(Ending.After(0))
        assertThat(Ending.fromCode("D2027-03-31")).isEqualTo(Ending.On(d("2027-03-31")))
        assertThat(Ending.fromCode("d2027-03-31")).isEqualTo(Ending.On(d("2027-03-31")))
        assertThat(Ending.fromCode("D2027-02-30")).isEqualTo(Ending.Never)
        assertThat(Ending.fromCode("D2027-3-31")).isEqualTo(Ending.Never)
        assertThat(Ending.fromCode("A-1")).isEqualTo(Ending.Never)
        assertThat(Ending.After(5).code).isEqualTo("A5")
        assertThat(Ending.On(d("2027-03-31")).code).isEqualTo("D2027-03-31")
        assertThat(Ending.Never.code).isNull()
    }

    @Test
    fun `reads skipped repetitions in order, ignoring what is not a number`() {
        assertThat(Recurrence.fromCodes("M1", null, "5,2, 3").skipped).containsExactly(2, 3, 5).inOrder()
        assertThat(Recurrence.fromCodes("M1", null, "2,x,,4").skipped).containsExactly(2, 4).inOrder()
        assertThat(Recurrence.fromCodes("M1", null, null).skipped).isEmpty()
        assertThat(Recurrence.fromCodes("M1", null, "").skipped).isEmpty()
        assertThat(Recurrence(Repeat.Months(1), skipped = listOf(4, 2)).skippedCode).isEqualTo("2,4")
        assertThat(Recurrence(Repeat.Months(1)).skippedCode).isNull()
    }

    // Repetitions

    @Test
    fun `once happens on its date only`() {
        assertThat(Recurrence(Repeat.Once).dates("2026-11-10")).containsExactly("2026-11-10")
    }

    @Test
    fun `days and plain weeks add their step`() {
        assertThat(Recurrence(Repeat.Days(90)).dates("2026-01-01", "2026-12-31"))
            .containsExactly("2026-01-01", "2026-04-01", "2026-06-30", "2026-09-28", "2026-12-27").inOrder()
        assertThat(Recurrence(Repeat.Weeks(2)).dates("2026-11-04", "2026-12-02"))
            .containsExactly("2026-11-04", "2026-11-18", "2026-12-02").inOrder()
    }

    @Test
    fun `months add to the previous date, so a day past the 28th drifts`() {
        assertThat(Recurrence(Repeat.Months(1)).dates("2026-01-31", "2026-05-31"))
            .containsExactly("2026-01-31", "2026-02-28", "2026-03-28", "2026-04-28", "2026-05-28").inOrder()
        assertThat(Recurrence(Repeat.Months(2)).dates("2026-11-15", "2027-05-15"))
            .containsExactly("2026-11-15", "2027-01-15", "2027-03-15", "2027-05-15").inOrder()
        assertThat(Recurrence(Repeat.Months(12)).dates("2024-02-29", "2026-12-31"))
            .containsExactly("2024-02-29", "2025-02-28", "2026-02-28").inOrder()
    }

    @Test
    fun `weeks with days fall on those days, starting from the template's date`() {
        // 2026-11-04 is a Wednesday.
        assertThat(Recurrence(Repeat.fromCode("W1:Mo,Th")).dates("2026-11-04", "2026-11-17"))
            .containsExactly("2026-11-04", "2026-11-05", "2026-11-09", "2026-11-12", "2026-11-16").inOrder()
    }

    @Test
    fun `every second week skips the week between when the dates pass the first day of the week`() {
        val rule = Recurrence(Repeat.fromCode("W2:Mo,Th"))
        assertThat(rule.dates("2026-11-02", "2026-11-30", firstDay = MONDAY))
            .containsExactly("2026-11-02", "2026-11-05", "2026-11-16", "2026-11-19", "2026-11-30").inOrder()
        // With Sunday first, the week turns before Monday, so the jump comes at the same place here.
        assertThat(rule.dates("2026-11-02", "2026-11-30", firstDay = SUNDAY))
            .containsExactly("2026-11-02", "2026-11-05", "2026-11-16", "2026-11-19", "2026-11-30").inOrder()
    }

    @Test
    fun `the first day of the week decides which days share a week`() {
        // Sunday and Monday share a week when Sunday is first, but not when Monday is first.
        val rule = Recurrence(Repeat.fromCode("W2:Su,Mo"))
        assertThat(rule.dates("2026-11-01", "2026-11-30", firstDay = MONDAY))
            .containsExactly("2026-11-01", "2026-11-09", "2026-11-15", "2026-11-23", "2026-11-29").inOrder()
        assertThat(rule.dates("2026-11-01", "2026-11-30", firstDay = SUNDAY))
            .containsExactly("2026-11-01", "2026-11-02", "2026-11-15", "2026-11-16", "2026-11-29", "2026-11-30").inOrder()
    }

    @Test
    fun `a template on a day not listed still happens on its own date`() {
        // 2026-11-07 is a Saturday.
        assertThat(Recurrence(Repeat.fromCode("W1:Tu")).dates("2026-11-07", "2026-11-20"))
            .containsExactly("2026-11-07", "2026-11-10", "2026-11-17").inOrder()
    }

    @Test
    fun `every week with all days is every day`() {
        assertThat(Recurrence(Repeat.Weeks(3, setOf(SUNDAY, MONDAY, TUESDAY, WEDNESDAY, THURSDAY, FRIDAY, SATURDAY))).dates("2026-11-04", "2026-11-23", MONDAY))
            .containsExactly("2026-11-04", "2026-11-05", "2026-11-06", "2026-11-07", "2026-11-08", "2026-11-23").inOrder()
    }

    @Test
    fun `after n allows n repetitions, skipped ones included`() {
        assertThat(Recurrence(Repeat.Months(1), Ending.After(3)).dates("2026-11-10"))
            .containsExactly("2026-11-10", "2026-12-10", "2027-01-10").inOrder()
        assertThat(Recurrence(Repeat.Months(1), Ending.After(3), skipped = listOf(2)).dates("2026-11-10"))
            .containsExactly("2026-11-10", "2027-01-10").inOrder()
        assertThat(Recurrence(Repeat.Months(1), Ending.After(0)).dates("2026-11-10")).isEmpty()
    }

    @Test
    fun `an end date is the last day a repetition may fall on`() {
        assertThat(Recurrence(Repeat.Days(7), Ending.On(d("2026-11-24"))).dates("2026-11-10"))
            .containsExactly("2026-11-10", "2026-11-17", "2026-11-24").inOrder()
        assertThat(Recurrence(Repeat.Days(7), Ending.On(d("2026-11-23"))).dates("2026-11-10"))
            .containsExactly("2026-11-10", "2026-11-17").inOrder()
        assertThat(Recurrence(Repeat.Once, Ending.On(d("2026-11-09"))).dates("2026-11-10")).isEmpty()
    }

    @Test
    fun `skipped repetitions are left out but keep their numbers`() {
        val rule = Recurrence(Repeat.Months(1), skipped = listOf(1, 3))
        assertThat(rule.occurrences(d("2026-11-10"), MONDAY).take(3).toList()).containsExactly(
            Occurrence(d("2026-12-10"), 2),
            Occurrence(d("2027-02-10"), 4),
            Occurrence(d("2027-03-10"), 5),
        ).inOrder()
    }

    // Entering or skipping a repetition

    @Test
    fun `entering the first repetition moves the template on`() {
        val result = Recurrence(Repeat.Months(1)).consume(d("2026-11-10"), 1, MONDAY)
        assertThat(result).isEqualTo(Advanced.Moved(d("2026-12-10"), Recurrence(Repeat.Months(1))))
    }

    @Test
    fun `entering the first repetition passes over skipped ones and renumbers the rest`() {
        val rule = Recurrence(Repeat.Months(1), Ending.After(10), skipped = listOf(2, 3, 6))
        val result = rule.consume(d("2026-11-10"), 1, MONDAY)
        assertThat(result).isEqualTo(Advanced.Moved(d("2027-02-10"), Recurrence(Repeat.Months(1), Ending.After(7), listOf(3))))
        // The same dates are still ahead, apart from the one entered.
        assertThat(rule.dates("2026-11-10", "2027-12-31").drop(1))
            .isEqualTo((result as Advanced.Moved).recurrence.dates("2027-02-10", "2027-12-31"))
    }

    @Test
    fun `entering a later repetition only skips it`() {
        val rule = Recurrence(Repeat.Days(7), Ending.After(5), skipped = listOf(4))
        assertThat(rule.consume(d("2026-11-10"), 3, MONDAY))
            .isEqualTo(Advanced.Moved(d("2026-11-10"), Recurrence(Repeat.Days(7), Ending.After(5), listOf(3, 4))))
    }

    @Test
    fun `a schedule with nothing left finishes`() {
        assertThat(Recurrence(Repeat.Once).consume(d("2026-11-10"), 1, MONDAY)).isEqualTo(Advanced.Finished)
        assertThat(Recurrence(Repeat.Once).consume(d("2026-11-10"), 2, MONDAY)).isEqualTo(Advanced.Finished)
        assertThat(Recurrence(Repeat.Months(1), Ending.After(1)).consume(d("2026-11-10"), 1, MONDAY)).isEqualTo(Advanced.Finished)
        assertThat(Recurrence(Repeat.Months(1), Ending.After(3), listOf(2, 3)).consume(d("2026-11-10"), 1, MONDAY))
            .isEqualTo(Advanced.Finished)
        assertThat(Recurrence(Repeat.Months(1), Ending.On(d("2026-12-09"))).consume(d("2026-11-10"), 1, MONDAY))
            .isEqualTo(Advanced.Finished)
    }

    @Test
    fun `the last repetition before an end date is still there after moving`() {
        assertThat(Recurrence(Repeat.Months(1), Ending.On(d("2026-12-10"))).consume(d("2026-11-10"), 1, MONDAY))
            .isEqualTo(Advanced.Moved(d("2026-12-10"), Recurrence(Repeat.Months(1), Ending.On(d("2026-12-10")))))
    }

    @Test
    fun `entering repetitions one by one gives the dates the rule promised`() {
        val start = d("2026-11-02")
        val rule = Recurrence(Repeat.fromCode("W2:Mo,Th"), Ending.After(9), skipped = listOf(3, 4, 7))
        val promised = rule.occurrences(start, MONDAY).map { it.date }.toList()

        val entered = mutableListOf<LocalDate>()
        var state: Advanced = Advanced.Moved(start, rule)
        while (state is Advanced.Moved) {
            val next = state.recurrence.occurrences(state.date, MONDAY).first()
            entered += next.date
            state = state.recurrence.consume(state.date, next.repetition, MONDAY)
        }
        assertThat(entered).isEqualTo(promised)
        assertThat(promised).hasSize(6)
    }
}
