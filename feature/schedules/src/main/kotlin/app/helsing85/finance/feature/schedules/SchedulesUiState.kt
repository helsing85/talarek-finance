package app.helsing85.finance.feature.schedules

import androidx.compose.runtime.Immutable
import app.helsing85.finance.core.domain.schedule.Ending
import app.helsing85.finance.core.domain.schedule.Occurrence
import app.helsing85.finance.core.domain.schedule.Repeat
import java.time.LocalDate

/** When a group of schedules is next due, counted from today, as the old app's list grouped them. */
sealed interface DueGroup {
    data object Overdue : DueGroup
    data object Today : DueGroup
    data object ThisMonth : DueGroup
    data object NextMonth : DueGroup
    data class InMonths(val months: Int) : DueGroup
    data object NextYear : DueGroup
    data class InYears(val years: Int) : DueGroup

    /** Every repetition left is skipped or past the ending. */
    data object NothingLeft : DueGroup
}

/** What a schedule is for, as an account's list says it of a transaction. */
sealed interface RowKind {
    data class Category(val name: String) : RowKind
    data object Uncategorized : RowKind
    data class Split(val parts: Int) : RowKind
    data class TransferTo(val account: String) : RowKind
}

sealed interface RowSwatch {
    data class Argb(val argb: Int) : RowSwatch
    data object Transfer : RowSwatch
    data object Nothing : RowSwatch
}

@Immutable
data class ScheduleRow(
    val id: Long,
    val accountId: Long,
    /** The next repetition, which entering or skipping acts on. */
    val next: Occurrence?,
    val payee: String?,
    val kind: RowKind,
    val memo: String?,
    val project: String?,
    val account: String,
    val swatch: RowSwatch,
    val amountMinor: Long,
    val currencyCode: String,
    val exponent: Int,
    val repeat: Repeat,
    val ending: Ending,
    /** The reminder for the next repetition has started. */
    val reminderDue: Boolean,
)

@Immutable
data class ScheduleGroup(val due: DueGroup, val rows: List<ScheduleRow>)

sealed interface SchedulesUiState {
    data object Loading : SchedulesUiState

    @Immutable
    data class Ready(val groups: List<ScheduleGroup>, val today: LocalDate, val firstAccountId: Long?) : SchedulesUiState
}
