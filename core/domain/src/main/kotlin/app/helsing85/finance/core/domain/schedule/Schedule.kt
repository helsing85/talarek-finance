package app.helsing85.finance.core.domain.schedule

import app.helsing85.finance.core.model.ScheduleId
import app.helsing85.finance.core.model.Transaction
import java.time.DayOfWeek
import java.time.LocalDate

/**
 * A scheduled transaction. [template] holds what each repetition copies; its date is the next repetition, and its id and
 * split ids mean nothing. A schedule never counts in a balance: only a [Transaction] entered from it does.
 * [reminderDays] is how many days before a repetition to remind, 0 on the day, or null for no reminder.
 */
data class Schedule(
    val id: ScheduleId,
    val template: Transaction,
    val recurrence: Recurrence,
    val reminderDays: Int?,
) {
    init {
        require(reminderDays == null || reminderDays >= 0) { "Reminder days must not be negative: $reminderDays" }
    }

    fun occurrences(firstDayOfWeek: DayOfWeek): Sequence<Occurrence> = recurrence.occurrences(template.date, firstDayOfWeek)

    /** The next repetition, or null when every one left is skipped or past the ending. */
    fun next(firstDayOfWeek: DayOfWeek): Occurrence? = occurrences(firstDayOfWeek).firstOrNull()

    /** The day the reminder for [occurrence] starts, or null without a reminder. */
    fun reminderStart(occurrence: Occurrence): LocalDate? = reminderDays?.let { occurrence.date.minusDays(it.toLong()) }
}

/**
 * The schedules whose next repetition's reminder has started on or before [today], with that repetition, soonest
 * first. A reminder stays due until the repetition is entered or skipped, as in the old app.
 */
fun dueReminders(schedules: List<Schedule>, today: LocalDate, firstDayOfWeek: DayOfWeek): List<Pair<Schedule, Occurrence>> =
    schedules.mapNotNull { schedule ->
        val next = schedule.next(firstDayOfWeek) ?: return@mapNotNull null
        val start = schedule.reminderStart(next) ?: return@mapNotNull null
        (schedule to next).takeIf { start <= today }
    }.sortedWith(compareBy({ it.second.date }, { it.first.id.value }))

