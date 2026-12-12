package app.helsing85.finance.core.domain.schedule

import app.helsing85.finance.core.model.AccountId
import app.helsing85.finance.core.model.CategoryId
import app.helsing85.finance.core.model.ScheduleId
import app.helsing85.finance.core.model.Split
import app.helsing85.finance.core.model.SplitId
import app.helsing85.finance.core.model.Transaction
import app.helsing85.finance.core.model.TransactionId
import app.helsing85.finance.core.model.TransactionStatus.UNRECONCILED
import app.helsing85.finance.core.model.TransferLeg
import com.google.common.truth.Truth.assertThat
import java.time.DayOfWeek.MONDAY
import java.time.LocalDate
import org.junit.Test

class AccountRepetitionsTest {
    private val checking = AccountId(1)
    private val savings = AccountId(2)
    private val today = LocalDate.of(2026, 11, 10)

    private fun schedule(id: Long, date: LocalDate, repeat: Repeat, template: (Transaction) -> Transaction = { it }) = Schedule(
        ScheduleId(id),
        template(Transaction(TransactionId.NEW, date, checking, CategoryId(7), null, "P", -1000, null, UNRECONCILED)),
        Recurrence(repeat),
        null,
    )

    @Test
    fun `own repetitions up to the last day, overdue ones included, soonest first`() {
        val list = repetitionsIn(
            listOf(schedule(1, today.minusDays(3), Repeat.Days(7)), schedule(2, today.plusDays(1), Repeat.Once)),
            checking, today.plusDays(14), MONDAY,
        )
        assertThat(list.map { it.occurrence.date to it.schedule.id.value }).containsExactly(
            today.minusDays(3) to 1L, today.plusDays(1) to 2L, today.plusDays(4) to 1L, today.plusDays(11) to 1L,
        ).inOrder()
        assertThat(list.first().categoryId).isEqualTo(CategoryId(7))
        assertThat(list.first().incoming).isFalse()
    }

    @Test
    fun `a scheduled transfer shows on both accounts, the receiving side with its own amount`() {
        val transfer = schedule(3, today, Repeat.Once) { it.copy(categoryId = null, transfer = TransferLeg(savings, 1000, UNRECONCILED)) }
        val sent = repetitionsIn(listOf(transfer), checking, today, MONDAY).single()
        assertThat(sent.otherAccountId).isEqualTo(savings)
        assertThat(sent.amountMinor).isEqualTo(-1000)
        val received = repetitionsIn(listOf(transfer), savings, today, MONDAY).single()
        assertThat(received.incoming).isTrue()
        assertThat(received.otherAccountId).isEqualTo(checking)
        assertThat(received.amountMinor).isEqualTo(1000)
    }

    @Test
    fun `a split counts its lines, a split of one line is that line, and split transfers reach their accounts`() {
        val two = schedule(4, today, Repeat.Once) {
            it.copy(
                categoryId = null,
                splits = listOf(
                    Split(SplitId(1), CategoryId(8), null, -400, null, null),
                    Split(SplitId(2), null, null, -600, null, TransferLeg(savings, 600, UNRECONCILED)),
                ),
            )
        }
        val own = repetitionsIn(listOf(two), checking, today, MONDAY).single()
        assertThat(own.splitLines).isEqualTo(2)
        assertThat(own.categoryId).isNull()
        assertThat(repetitionsIn(listOf(two), savings, today, MONDAY).single().amountMinor).isEqualTo(600)

        val one = schedule(5, today, Repeat.Once) { it.copy(categoryId = null, splits = listOf(Split(SplitId(1), CategoryId(8), null, -1000, null, null))) }
        val single = repetitionsIn(listOf(one), checking, today, MONDAY).single()
        assertThat(single.splitLines).isEqualTo(0)
        assertThat(single.categoryId).isEqualTo(CategoryId(8))
    }

    @Test
    fun `other accounts' schedules and later repetitions are left out`() {
        assertThat(repetitionsIn(listOf(schedule(6, today, Repeat.Days(1))), savings, today.plusDays(5), MONDAY)).isEmpty()
        assertThat(repetitionsIn(listOf(schedule(7, today.plusDays(15), Repeat.Once)), checking, today.plusDays(14), MONDAY)).isEmpty()
    }
}
