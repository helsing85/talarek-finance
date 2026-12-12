package app.helsing85.finance.feature.transactions

import app.helsing85.finance.core.model.TransactionStatus
import app.helsing85.finance.core.model.TransactionStatus.CLEARED
import app.helsing85.finance.core.model.TransactionStatus.RECONCILED
import app.helsing85.finance.core.model.TransactionStatus.UNRECONCILED
import app.helsing85.finance.core.model.TransactionStatus.VOID
import com.google.common.truth.Truth.assertThat
import java.time.LocalDate
import org.junit.Test

class LineFilterTest {
    private val today = LocalDate.of(2026, 1, 15)

    private fun line(id: Long, date: LocalDate, status: TransactionStatus = CLEARED) =
        TransactionLine("$id", id, date, null, null, LineKind.Uncategorized, status, -100, 500 + id)

    private val lines = listOf(
        line(1, LocalDate.of(2026, 1, 31)),
        line(2, LocalDate.of(2026, 1, 1), UNRECONCILED),
        line(3, LocalDate.of(2025, 12, 31)),
        line(4, LocalDate.of(2025, 12, 1), UNRECONCILED),
        line(5, LocalDate.of(2025, 11, 30), RECONCILED),
        line(6, LocalDate.of(2025, 1, 15), VOID),
    )

    private fun ids(filter: LineFilter) = filterLines(lines, filter, today).map { it.txnId }

    @Test
    fun `each filter keeps the right lines, including across a new year`() {
        assertThat(ids(LineFilter.ALL)).hasSize(6)
        // Unreconciled and cleared lines, but neither reconciled nor void ones.
        assertThat(ids(LineFilter.UNRECONCILED)).containsExactly(1L, 2L, 3L, 4L).inOrder()
        assertThat(ids(LineFilter.THIS_MONTH)).containsExactly(1L, 2L).inOrder()
        assertThat(ids(LineFilter.LAST_MONTH)).containsExactly(3L, 4L).inOrder()
    }

    @Test
    fun `a filtered line keeps its balance from the whole account`() {
        assertThat(filterLines(lines, LineFilter.LAST_MONTH, today).first().balanceMinor).isEqualTo(503)
    }

    @Test
    fun `select all marks the shown transactions, or unmarks them when all are marked`() {
        assertThat(toggledAll(setOf(9L), listOf(1L, 2L))).containsExactly(9L, 1L, 2L)
        assertThat(toggledAll(setOf(1L, 2L, 9L), listOf(1L, 2L))).containsExactly(9L)
    }

    @Test
    fun `coming repetitions filter like transactions, by date and status`() {
        fun coming(id: Int, date: LocalDate, status: TransactionStatus) =
            ScheduledLine("$id", id.toLong(), app.helsing85.finance.core.domain.schedule.Occurrence(date, 1), null, null, LineKind.Uncategorized, -100, status)
        val scheduled = listOf(
            coming(1, LocalDate.of(2026, 1, 20), UNRECONCILED),
            coming(2, LocalDate.of(2026, 1, 25), RECONCILED),
            coming(3, LocalDate.of(2026, 2, 1), CLEARED),
            coming(4, LocalDate.of(2025, 12, 20), VOID),
        )
        fun ids(filter: LineFilter) = filterScheduled(scheduled, filter, today).map { it.scheduleId }
        assertThat(ids(LineFilter.ALL)).containsExactly(1L, 2L, 3L, 4L).inOrder()
        assertThat(ids(LineFilter.UNRECONCILED)).containsExactly(1L, 3L).inOrder()
        assertThat(ids(LineFilter.THIS_MONTH)).containsExactly(1L, 2L).inOrder()
        assertThat(ids(LineFilter.LAST_MONTH)).containsExactly(4L)
    }
}
