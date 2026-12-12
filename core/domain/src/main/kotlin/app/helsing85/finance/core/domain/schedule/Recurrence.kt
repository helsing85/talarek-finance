package app.helsing85.finance.core.domain.schedule

import java.time.DayOfWeek
import java.time.LocalDate

/**
 * How often a schedule or budget repeats. [code] is the stored form, the same as the old app's `Pattern`, so schedules and
 * budgets pass through its backups both ways.
 */
sealed interface Repeat {
    val code: String

    data object Once : Repeat {
        override val code = "O"
    }

    data class Days(val step: Int) : Repeat {
        init {
            require(step >= 1) { "A step must be at least 1: $step" }
        }

        override val code get() = "D$step"
    }

    /** Every [step] weeks; with [days], on those days of each such week, otherwise on the start date's day. */
    data class Weeks(val step: Int, val days: Set<DayOfWeek> = emptySet()) : Repeat {
        init {
            require(step >= 1) { "A step must be at least 1: $step" }
        }

        override val code: String
            get() = if (days.isEmpty()) "W$step" else "W$step:" + WEEK_ORDER.filter { it in days }.joinToString(",") { DAY_CODES.getValue(it) }
    }

    data class Months(val step: Int) : Repeat {
        init {
            require(step >= 1) { "A step must be at least 1: $step" }
        }

        override val code get() = "M$step"
    }

    companion object {
        private val GRAMMAR = Regex("""(?i)(O|[DM][0-9]+|W[0-9]+(|:.+))""")

        /** Sunday first, the order in which the old app writes days. */
        internal val WEEK_ORDER = listOf(
            DayOfWeek.SUNDAY, DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY,
            DayOfWeek.THURSDAY, DayOfWeek.FRIDAY, DayOfWeek.SATURDAY,
        )
        internal val DAY_CODES = WEEK_ORDER.zip(listOf("Su", "Mo", "Tu", "We", "Th", "Fr", "Sa")).toMap()

        /**
         * Reads a stored pattern, ignoring case. Anything unreadable is [Once], and a step below 1 is 1, as in the old app.
         * A step too large for a number is unreadable too; the old app stopped with an error there.
         */
        fun fromCode(code: String?): Repeat {
            if (code == null || !GRAMMAR.matches(code)) return Once
            val body = code.substring(1)
            return when (code[0].uppercaseChar()) {
                'D' -> body.toStep()?.let(::Days) ?: Once
                'M' -> body.toStep()?.let(::Months) ?: Once
                'W' -> {
                    val parts = body.split(":")
                    parts[0].toStep()?.let { Weeks(it, if (parts.size > 1) parseDays(parts[1]) else emptySet()) } ?: Once
                }
                else -> Once
            }
        }

        private fun String.toStep(): Int? = toIntOrNull()?.coerceAtLeast(1)

        /** Days separated by commas or spaces; unknown words are ignored. */
        private fun parseDays(text: String): Set<DayOfWeek> = text.split(',', ' ')
            .mapNotNull { word -> DAY_CODES.entries.firstOrNull { it.value.equals(word, ignoreCase = true) }?.key }
            .toSet()
    }
}

/** When a schedule or budget stops. [code] is the stored form, the same as the old app's `Ends`; [Never] is stored as null. */
sealed interface Ending {
    val code: String?

    data object Never : Ending {
        override val code: String? = null
    }

    /**
     * After [count] more repetitions, counted from the template's date and including skipped ones. The old app counts it down
     * as repetitions pass, so it is always what is left. A count of 0 allows none.
     */
    data class After(val count: Int) : Ending {
        init {
            require(count >= 0) { "A count must not be negative: $count" }
        }

        override val code get() = "A$count"
    }

    /** The last day a repetition may fall on. */
    data class On(val date: LocalDate) : Ending {
        override val code get() = "D$date"
    }

    companion object {
        private val AFTER = Regex("""(?i)A([0-9]+)""")
        private val ON = Regex("""(?i)D([0-9]{4}-[0-9]{2}-[0-9]{2})""")

        /** Reads a stored ending, ignoring case. Anything unreadable, such as a date that does not exist, is [Never]. */
        fun fromCode(code: String?): Ending {
            if (code == null) return Never
            AFTER.matchEntire(code)?.let { match -> match.groupValues[1].toIntOrNull()?.let { return After(it) } }
            ON.matchEntire(code)?.let { match -> runCatching { LocalDate.parse(match.groupValues[1]) }.getOrNull()?.let { return On(it) } }
            return Never
        }
    }
}

/** One date a schedule falls on. [repetition] counts from 1 at the template's date, skipped repetitions included. */
data class Occurrence(val date: LocalDate, val repetition: Int)

/**
 * A schedule's rule, read from the three stored columns. [skipped] lists repetition numbers that do not happen, counted
 * from the template's date, so they shift by one each time the template moves on, as in the old app.
 */
data class Recurrence(
    val repeat: Repeat,
    val ending: Ending = Ending.Never,
    val skipped: List<Int> = emptyList(),
) {
    /** The stored `Skipped` column: numbers in order, separated by commas, or null for none. */
    val skippedCode: String? get() = skipped.takeIf { it.isNotEmpty() }?.sorted()?.joinToString(",")

    /**
     * Every repetition from [start], the template's date, in order of date. Endless unless [ending] or [Repeat.Once] stops it,
     * so callers take what they need, for example with `takeWhile { it.date <= last }`.
     *
     * [firstDayOfWeek] matters only for [Repeat.Weeks] with days and a step above 1: the weeks between are skipped when the
     * dates pass it. The old app used the phone's locale for it.
     */
    fun occurrences(start: LocalDate, firstDayOfWeek: DayOfWeek): Sequence<Occurrence> = sequence {
        var date = start
        var repetition = 1
        while (!hasEnded(date, repetition)) {
            if (repetition !in skipped) yield(Occurrence(date, repetition))
            date = repeat.next(date, firstDayOfWeek) ?: break
            repetition++
        }
    }

    /**
     * What is left once [repetition] has been entered as a transaction or skipped, as the old app does it. The first
     * repetition moves the template to the next one that is not skipped and renumbers [skipped]; a later one is added to
     * [skipped]. A schedule with nothing left is [Advanced.Finished].
     */
    fun consume(start: LocalDate, repetition: Int, firstDayOfWeek: DayOfWeek): Advanced {
        require(repetition >= 1) { "Repetitions count from 1: $repetition" }
        if (repeat == Repeat.Once) return Advanced.Finished
        if (repetition > 1) return Advanced.Moved(start, copy(skipped = (skipped + repetition).sorted()))

        val left = skipped.toMutableList()
        var date = start
        var steps = 0
        do {
            for (i in left.indices) left[i] = left[i] - 1
            date = repeat.next(date, firstDayOfWeek) ?: break
            steps++
        } while (left.remove(1))
        if (hasEnded(date, steps + 1)) return Advanced.Finished
        val ending = when (ending) {
            is Ending.After -> Ending.After(ending.count.coerceAtLeast(1) - steps)
            else -> ending
        }
        return Advanced.Moved(date, Recurrence(repeat, ending, left.sorted()))
    }

    private fun hasEnded(date: LocalDate, repetition: Int): Boolean = when (ending) {
        Ending.Never -> false
        is Ending.After -> ending.count < repetition
        is Ending.On -> ending.date < date
    }

    sealed interface Advanced {
        /** The template moves to [date] with [recurrence]; for a later repetition only [Recurrence.skipped] changes. */
        data class Moved(val date: LocalDate, val recurrence: Recurrence) : Advanced

        /** Nothing is left, so the schedule is deleted. */
        data object Finished : Advanced
    }

    companion object {
        /** Reads the stored `Pattern`, `Ends` and `Skipped` columns. Skipped numbers that cannot be read are ignored. */
        fun fromCodes(pattern: String?, ends: String?, skipped: String?): Recurrence = Recurrence(
            repeat = Repeat.fromCode(pattern),
            ending = Ending.fromCode(ends),
            skipped = skipped.orEmpty().split(',', ' ').mapNotNull { it.toIntOrNull() }.sorted(),
        )
    }
}

/** The repetition after [date], or null when there is none. Months are added to the previous date, so the 31st drifts. */
internal fun Repeat.next(date: LocalDate, firstDayOfWeek: DayOfWeek): LocalDate? = when (this) {
    Repeat.Once -> null
    is Repeat.Days -> date.plusDays(step.toLong())
    is Repeat.Months -> date.plusMonths(step.toLong())
    is Repeat.Weeks -> if (days.isEmpty()) {
        date.plusWeeks(step.toLong())
    } else {
        var next = date
        var weeksLeft = step
        do {
            next = next.plusDays(1)
            while (next.dayOfWeek == firstDayOfWeek && weeksLeft > 1) {
                next = next.plusWeeks(1)
                weeksLeft--
            }
        } while (next.dayOfWeek !in days)
        next
    }
}
