package app.helsing85.finance.feature.transactions

import app.helsing85.finance.core.database.NamedChoiceRow
import app.helsing85.finance.core.domain.schedule.Recurrence
import app.helsing85.finance.core.domain.schedule.Repeat
import app.helsing85.finance.core.domain.schedule.Schedule
import app.helsing85.finance.core.domain.schedule.repetitionsIn
import app.helsing85.finance.core.model.AccountId
import app.helsing85.finance.core.model.CategoryId
import app.helsing85.finance.core.model.ScheduleId
import app.helsing85.finance.core.model.Transaction
import app.helsing85.finance.core.model.TransactionId
import app.helsing85.finance.core.model.TransactionStatus.UNRECONCILED
import app.helsing85.finance.core.model.TransactionStatus.VOID
import app.helsing85.finance.core.model.TransferLeg
import com.google.common.truth.Truth.assertThat
import java.time.DayOfWeek
import java.time.LocalDate
import org.junit.Test

class ScheduledLinesTest {
    private val day = LocalDate.of(2026, 11, 10)
    private val names = mapOf(1L to "Checking", 2L to "Savings")
    private val categories = mapOf(7L to NamedChoiceRow(7, 6, "Home", "Rent", 0x123456))

    private fun schedule(id: Long, change: (Transaction) -> Transaction) = Schedule(
        ScheduleId(id),
        change(Transaction(TransactionId.NEW, day, AccountId(1), CategoryId(7), null, "Landlord", -1000, " ", UNRECONCILED)),
        Recurrence(Repeat.Once),
        null,
    )

    private fun lines(account: Long, vararg schedules: Schedule) =
        scheduledLines(repetitionsIn(schedules.toList(), AccountId(account), day, DayOfWeek.MONDAY), names, categories)

    @Test
    fun `a coming repetition reads like a transaction, with its category and dot`() {
        val line = lines(1, schedule(1) { it }).single()
        assertThat(line.kind).isEqualTo(LineKind.Category("Home: Rent", 0x123456))
        assertThat(line.payee).isEqualTo("Landlord")
        assertThat(line.memo).isNull()
        assertThat(line.amountMinor).isEqualTo(-1000)
    }

    @Test
    fun `a scheduled transfer reads as going to or coming from the other account`() {
        val transfer = schedule(2) { it.copy(categoryId = null, transfer = TransferLeg(AccountId(2), 1000, UNRECONCILED)) }
        assertThat(lines(1, transfer).single().kind).isEqualTo(LineKind.TransferTo("Savings"))
        assertThat(lines(2, transfer).single().kind).isEqualTo(LineKind.TransferFrom("Checking"))
        assertThat(lines(2, transfer).single().amountMinor).isEqualTo(1000)
    }

    @Test
    fun `a started reminder rings on the account a transfer leaves, not the one it reaches`() {
        val transfer = schedule(3) { it.copy(categoryId = null, transfer = TransferLeg(AccountId(2), 1000, UNRECONCILED)) }.copy(reminderDays = 2)
        assertThat(lines(1, transfer).single().reminderDue).isTrue()
        assertThat(lines(2, transfer).single().reminderDue).isFalse()
        assertThat(lines(1, schedule(4) { it }).single().reminderDue).isFalse()
    }

    @Test
    fun `coming lines carry the balance on from the newest transaction, soonest first`() {
        val rent = schedule(5) { it }
        val salary = schedule(6) { it.copy(date = day.minusDays(3), amountMinor = 5000, payee = "Employer") }
        val shown = withBalances(lines(1, rent, salary), start = 20000)
        assertThat(shown.map { it.payee }).containsExactly("Employer", "Landlord").inOrder()
        assertThat(shown.map { it.balanceMinor }).containsExactly(25000L, 24000L).inOrder()
    }

    @Test
    fun `a void repetition adds nothing to the balance`() {
        val void = schedule(7) { it.copy(date = day.minusDays(1), status = VOID) }
        val shown = withBalances(lines(1, void, schedule(8) { it }), start = 3000)
        assertThat(shown.map { it.balanceMinor }).containsExactly(3000L, 2000L).inOrder()
    }

    @Test
    fun `money a scheduled transfer brings in counts on the receiving account, from zero when it has nothing yet`() {
        val transfer = schedule(9) { it.copy(categoryId = null, transfer = TransferLeg(AccountId(2), 1200, UNRECONCILED)) }
        assertThat(withBalances(lines(2, transfer), start = 0).single().balanceMinor).isEqualTo(1200)
        assertThat(withBalances(lines(1, transfer), start = 0).single().balanceMinor).isEqualTo(-1000)
    }
}
