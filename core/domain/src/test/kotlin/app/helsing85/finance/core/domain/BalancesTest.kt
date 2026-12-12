package app.helsing85.finance.core.domain

import app.helsing85.finance.core.model.AccountId
import app.helsing85.finance.core.model.CategoryId
import app.helsing85.finance.core.model.Split
import app.helsing85.finance.core.model.SplitId
import app.helsing85.finance.core.model.Transaction
import app.helsing85.finance.core.model.TransactionId
import app.helsing85.finance.core.model.TransactionStatus
import app.helsing85.finance.core.model.TransactionStatus.CLEARED
import app.helsing85.finance.core.model.TransactionStatus.RECONCILED
import app.helsing85.finance.core.model.TransactionStatus.UNRECONCILED
import app.helsing85.finance.core.model.TransactionStatus.VOID
import app.helsing85.finance.core.model.TransferLeg
import com.google.common.truth.Truth.assertThat
import java.time.LocalDate
import org.junit.Assert.assertThrows
import org.junit.Test

class BalancesTest {
    private val checking = AccountId(1)
    private val savings = AccountId(2)
    private val day = LocalDate.of(2026, 3, 15)

    private fun tx(
        amount: Long,
        account: AccountId = checking,
        date: LocalDate = day,
        status: TransactionStatus = CLEARED,
        splits: List<Split> = emptyList(),
        transfer: TransferLeg? = null,
    ) = Transaction(TransactionId(0), date, account, null, null, null, amount, null, status, splits, transfer)

    private fun balance(account: AccountId, vararg transactions: Transaction) =
        accountBalance(account, day, transactions.asList())

    @Test
    fun `an account with nothing has a zero balance`() {
        assertThat(balance(checking)).isEqualTo(0)
    }

    @Test
    fun `sums only the account's own transactions`() {
        assertThat(balance(checking, tx(1000), tx(-300), tx(5000, account = savings))).isEqualTo(700)
    }

    @Test
    fun `counts every status except void`() {
        val all = arrayOf(tx(1, status = UNRECONCILED), tx(10, status = CLEARED), tx(100, status = RECONCILED), tx(1000, status = VOID))
        assertThat(balance(checking, *all)).isEqualTo(111)
    }

    @Test
    fun `counts the last day and nothing after it`() {
        assertThat(balance(checking, tx(1), tx(10, date = day.minusDays(1)), tx(100, date = day.plusDays(1)))).isEqualTo(11)
    }

    @Test
    fun `a transfer moves money between both accounts`() {
        val transfer = tx(-500, transfer = TransferLeg(savings, 500, CLEARED))
        assertThat(balance(checking, transfer)).isEqualTo(-500)
        assertThat(balance(savings, transfer)).isEqualTo(500)
    }

    @Test
    fun `a cross-currency transfer uses each side's own amount`() {
        val transfer = tx(-400, transfer = TransferLeg(savings, 100, CLEARED))
        assertThat(balance(checking, transfer)).isEqualTo(-400)
        assertThat(balance(savings, transfer)).isEqualTo(100)
    }

    @Test
    fun `a void sender drops only the sending side`() {
        val transfer = tx(-500, status = VOID, transfer = TransferLeg(savings, 500, CLEARED))
        assertThat(balance(checking, transfer)).isEqualTo(0)
        assertThat(balance(savings, transfer)).isEqualTo(500)
    }

    @Test
    fun `a void leg drops only the receiving side`() {
        val transfer = tx(-500, transfer = TransferLeg(savings, 500, VOID))
        assertThat(balance(checking, transfer)).isEqualTo(-500)
        assertThat(balance(savings, transfer)).isEqualTo(0)
    }

    @Test
    fun `an incoming transfer waits for the transaction's date`() {
        val transfer = tx(-500, date = day.plusDays(1), transfer = TransferLeg(savings, 500, CLEARED))
        assertThat(balance(savings, transfer)).isEqualTo(0)
    }

    @Test
    fun `a split transaction counts once, and a split's transfer reaches its target`() {
        val splits = listOf(
            Split(SplitId(1), CategoryId(1), null, -300, null, null),
            Split(SplitId(2), null, null, -200, null, TransferLeg(savings, 200, CLEARED)),
        )
        val parent = tx(-500, splits = splits)
        assertThat(balance(checking, parent)).isEqualTo(-500)
        assertThat(balance(savings, parent)).isEqualTo(200)
    }

    @Test
    fun `refuses to overflow`() {
        assertThrows(ArithmeticException::class.java) { balance(checking, tx(Long.MAX_VALUE), tx(1)) }
    }
}
