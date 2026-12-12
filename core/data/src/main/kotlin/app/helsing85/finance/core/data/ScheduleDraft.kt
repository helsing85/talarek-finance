package app.helsing85.finance.core.data

import app.helsing85.finance.core.domain.schedule.Ending
import app.helsing85.finance.core.domain.schedule.Recurrence
import app.helsing85.finance.core.domain.schedule.Repeat
import java.time.DayOfWeek
import java.time.LocalDate

enum class RepeatKind { ONCE, DAYS, WEEKS, MONTHS }

enum class EndKind { NEVER, AFTER, ON }

enum class ScheduleField { STEP, COUNT, END_DATE }

enum class ScheduleProblem { REQUIRED, NOT_A_NUMBER, TOO_SMALL, TOO_LARGE, BEFORE_START }

/**
 * The repeat, ending and reminder of a schedule as its form holds them. [stepText] and [countText] are what was typed.
 * [skipped] and [skippedFor] come from the stored schedule: skipped repetitions are counted from its date and pattern,
 * so they are kept only while both stay as they were.
 */
data class ScheduleDraft(
    val repeatKind: RepeatKind = RepeatKind.MONTHS,
    val stepText: String = "1",
    val weekDays: Set<DayOfWeek> = emptySet(),
    val endKind: EndKind = EndKind.NEVER,
    val countText: String = "",
    val endDate: LocalDate? = null,
    /** Days before a repetition to remind, 0 on the day, or null for no reminder. */
    val reminderDays: Int? = null,
    val skipped: List<Int> = emptyList(),
    val skippedFor: Pair<LocalDate, Repeat>? = null,
)

sealed interface ScheduleDraftCheck {
    data class Ready(val recurrence: Recurrence, val reminderDays: Int?) : ScheduleDraftCheck

    data class Problems(val fields: Map<ScheduleField, ScheduleProblem>) : ScheduleDraftCheck
}

/** The longest step and count a form accepts; more would mean a typing mistake. */
const val MAX_STEP = 999
const val MAX_COUNT = 9999

/** The most days before a repetition a reminder can start; the old app offered up to 14, a form takes up to a year. */
const val MAX_REMINDER_DAYS = 365

fun scheduleDraftOf(recurrence: Recurrence, reminderDays: Int?, date: LocalDate): ScheduleDraft {
    val repeat = recurrence.repeat
    return ScheduleDraft(
        repeatKind = when (repeat) {
            Repeat.Once -> RepeatKind.ONCE
            is Repeat.Days -> RepeatKind.DAYS
            is Repeat.Weeks -> RepeatKind.WEEKS
            is Repeat.Months -> RepeatKind.MONTHS
        },
        stepText = when (repeat) {
            Repeat.Once -> "1"
            is Repeat.Days -> repeat.step.toString()
            is Repeat.Weeks -> repeat.step.toString()
            is Repeat.Months -> repeat.step.toString()
        },
        weekDays = (repeat as? Repeat.Weeks)?.days.orEmpty(),
        endKind = when (recurrence.ending) {
            Ending.Never -> EndKind.NEVER
            is Ending.After -> EndKind.AFTER
            is Ending.On -> EndKind.ON
        },
        countText = (recurrence.ending as? Ending.After)?.count?.toString().orEmpty(),
        endDate = (recurrence.ending as? Ending.On)?.date,
        reminderDays = reminderDays,
        skipped = recurrence.skipped,
        skippedFor = (date to repeat).takeIf { recurrence.skipped.isNotEmpty() },
    )
}

/** The rule the form describes for a schedule starting on [date], or what is wrong with it. */
fun checkScheduleDraft(draft: ScheduleDraft, date: LocalDate): ScheduleDraftCheck {
    val problems = mutableMapOf<ScheduleField, ScheduleProblem>()

    fun number(text: String, field: ScheduleField, max: Int): Int? {
        val trimmed = text.trim()
        val value = when {
            trimmed.isEmpty() -> null.also { problems[field] = ScheduleProblem.REQUIRED }
            trimmed.any { !it.isDigit() } -> null.also { problems[field] = ScheduleProblem.NOT_A_NUMBER }
            else -> trimmed.toIntOrNull() ?: null.also { problems[field] = ScheduleProblem.TOO_LARGE }
        } ?: return null
        return when {
            value < 1 -> null.also { problems[field] = ScheduleProblem.TOO_SMALL }
            value > max -> null.also { problems[field] = ScheduleProblem.TOO_LARGE }
            else -> value
        }
    }

    val step = if (draft.repeatKind == RepeatKind.ONCE) 1 else number(draft.stepText, ScheduleField.STEP, MAX_STEP)
    val ending = when {
        draft.repeatKind == RepeatKind.ONCE -> Ending.Never
        draft.endKind == EndKind.NEVER -> Ending.Never
        draft.endKind == EndKind.AFTER -> number(draft.countText, ScheduleField.COUNT, MAX_COUNT)?.let(Ending::After)
        else -> when (val end = draft.endDate) {
            null -> null.also { problems[ScheduleField.END_DATE] = ScheduleProblem.REQUIRED }
            // The schedule would never happen, and would wait in the list for ever.
            in LocalDate.MIN..date.minusDays(1) -> null.also { problems[ScheduleField.END_DATE] = ScheduleProblem.BEFORE_START }
            else -> Ending.On(end)
        }
    }
    if (problems.isNotEmpty() || step == null || ending == null) return ScheduleDraftCheck.Problems(problems)

    val repeat = when (draft.repeatKind) {
        RepeatKind.ONCE -> Repeat.Once
        RepeatKind.DAYS -> Repeat.Days(step)
        RepeatKind.WEEKS -> Repeat.Weeks(step, draft.weekDays)
        RepeatKind.MONTHS -> Repeat.Months(step)
    }
    val skipped = if (draft.skippedFor == (date to repeat)) draft.skipped else emptyList()
    return ScheduleDraftCheck.Ready(Recurrence(repeat, ending, skipped), draft.reminderDays)
}
