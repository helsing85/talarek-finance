package app.helsing85.finance.feature.transactions

import androidx.compose.runtime.Immutable
import app.helsing85.finance.core.model.TransactionStatus
import app.helsing85.finance.core.domain.schedule.Occurrence
import java.time.LocalDate
import java.time.YearMonth

/** What a line says about where the money went. */
sealed interface LineKind {
    /** [color] is the category's own, as ARGB. */
    data class Category(val name: String, val color: Int? = null) : LineKind

    data object Uncategorized : LineKind

    data class Split(val parts: Int) : LineKind

    data class TransferTo(val account: String) : LineKind

    data class TransferFrom(val account: String) : LineKind
}

@Immutable
data class TransactionLine(
    val key: String,
    val txnId: Long,
    val date: LocalDate,
    val payee: String?,
    val memo: String?,
    val kind: LineKind,
    val status: TransactionStatus,
    val amountMinor: Long,
    val balanceMinor: Long,
    val project: String? = null,
)

/**
 * A coming repetition of a schedule as this account sees it. [balanceMinor] is the balance expected after it, counted
 * on from the newest transaction through the repetitions before it (see [withBalances]).
 */
@Immutable
data class ScheduledLine(
    val key: String,
    val scheduleId: Long,
    val occurrence: Occurrence,
    val payee: String?,
    val memo: String?,
    val kind: LineKind,
    val amountMinor: Long,
    val status: TransactionStatus = TransactionStatus.UNRECONCILED,
    val project: String? = null,
    /** Its reminder has started: on the account it is entered from, never on the one a transfer arrives in. */
    val reminderDue: Boolean = false,
    val balanceMinor: Long = 0,
) {
    val date: LocalDate get() = occurrence.date
}

/**
 * [soonestFirst] with each line's balance: [start], the balance after every stored transaction (dated ahead included,
 * since the list shows coming lines above them all), plus each repetition up to and including it. A void one adds
 * nothing, as a void transaction does.
 */
internal fun withBalances(soonestFirst: List<ScheduledLine>, start: Long): List<ScheduledLine> {
    var balance = start
    return soonestFirst.map { line ->
        if (line.status != TransactionStatus.VOID) balance = Math.addExact(balance, line.amountMinor)
        line.copy(balanceMinor = balance)
    }
}

enum class LineFilter { ALL, UNRECONCILED, THIS_MONTH, LAST_MONTH }

/**
 * Filtering only hides lines: each keeps the balance it has in the whole account. Unreconciled means what is still
 * open: unreconciled and cleared lines, but neither reconciled nor void ones. Coming repetitions filter the same way.
 */
internal fun LineFilter.keeps(date: LocalDate, status: TransactionStatus, today: LocalDate): Boolean = when (this) {
    LineFilter.ALL -> true
    LineFilter.UNRECONCILED -> status != TransactionStatus.RECONCILED && status != TransactionStatus.VOID
    LineFilter.THIS_MONTH -> YearMonth.from(date) == YearMonth.from(today)
    LineFilter.LAST_MONTH -> YearMonth.from(date) == YearMonth.from(today).minusMonths(1)
}

internal fun filterLines(lines: List<TransactionLine>, filter: LineFilter, today: LocalDate): List<TransactionLine> =
    lines.filter { filter.keeps(it.date, it.status, today) }

internal fun filterScheduled(lines: List<ScheduledLine>, filter: LineFilter, today: LocalDate): List<ScheduledLine> =
    lines.filter { filter.keeps(it.date, it.status, today) }

sealed interface TransactionsUiState {
    val accountName: String

    data class Loading(override val accountName: String) : TransactionsUiState

    @Immutable
    data class Ready(
        override val accountName: String,
        val currencyCode: String,
        val exponent: Int,
        val balanceMinor: Long,
        val lines: List<TransactionLine>,
        /** Coming repetitions of schedules, soonest first, overdue ones included; shown above the lines. */
        val scheduled: List<ScheduledLine> = emptyList(),
        /** Whether coming repetitions are shown at all; the account's menu switches it for every account. */
        val showScheduled: Boolean = true,
    ) : TransactionsUiState
}
