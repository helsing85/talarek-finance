package app.helsing85.finance.core.domain

import app.helsing85.finance.core.model.TransactionStatus.CLEARED
import app.helsing85.finance.core.model.TransactionStatus.RECONCILED
import app.helsing85.finance.core.model.TransactionStatus.UNRECONCILED
import app.helsing85.finance.core.model.TransactionStatus.VOID
import com.google.common.truth.Truth.assertThat
import java.time.LocalDate
import org.junit.Test

class ReconcileTest {
    private val day = LocalDate.of(2026, 3, 31)
    private val lines = listOf(
        ReconcileLine(1, day.minusDays(20), 10_000, RECONCILED),
        ReconcileLine(2, day.minusDays(10), -2_500, CLEARED),
        ReconcileLine(3, day.minusDays(5), -1_000, UNRECONCILED),
        ReconcileLine(4, day.minusDays(4), -700, VOID),
        ReconcileLine(5, day.plusDays(1), -300, UNRECONCILED),
    )

    @Test
    fun `only open lines up to the date are reconciled`() {
        assertThat(linesToReconcile(lines, day).map { it.key }).containsExactly(2, 3).inOrder()
    }

    @Test
    fun `cleared lines start ticked`() {
        assertThat(initiallyTicked(linesToReconcile(lines, day))).containsExactly(2)
    }

    @Test
    fun `settle clears the ticked lines and unclears the rest`() {
        val open = linesToReconcile(lines, day)
        assertThat(reconcileChanges(open, setOf(3), ReconcileAction.SETTLE)).containsExactly(2, UNRECONCILED, 3, CLEARED)
    }

    @Test
    fun `reconcile marks only the ticked lines`() {
        val open = linesToReconcile(lines, day)
        assertThat(reconcileChanges(open, setOf(2), ReconcileAction.RECONCILE)).containsExactly(2, RECONCILED)
    }

    @Test
    fun `the total is the ticked lines shown and nothing else`() {
        val shown = linesToReconcile(lines, day)
        assertThat(tickedTotal(shown, setOf(2))).isEqualTo(-2_500)
        assertThat(tickedTotal(shown, setOf(2, 3))).isEqualTo(-3_500)
        assertThat(tickedTotal(shown, emptySet())).isEqualTo(0)
        // A ticked line past the date is not shown, so it does not count.
        assertThat(tickedTotal(linesToReconcile(lines, day.minusDays(7)), setOf(2, 3))).isEqualTo(-2_500)
    }
}
