package app.helsing85.finance.core.domain

import app.helsing85.finance.core.domain.TransactionViolation.SPLITS_DO_NOT_ADD_UP
import app.helsing85.finance.core.domain.TransactionViolation.SPLIT_PARENT_HAS_CATEGORY
import app.helsing85.finance.core.domain.TransactionViolation.SPLIT_PARENT_HAS_TRANSFER
import app.helsing85.finance.core.domain.TransactionViolation.TRANSFER_AMOUNTS_DIFFER
import app.helsing85.finance.core.domain.TransactionViolation.TRANSFER_HAS_CATEGORY
import app.helsing85.finance.core.domain.TransactionViolation.TRANSFER_SIGNS_NOT_OPPOSITE
import app.helsing85.finance.core.domain.TransactionViolation.TRANSFER_TO_SAME_ACCOUNT
import app.helsing85.finance.core.model.AccountId
import app.helsing85.finance.core.model.CategoryId
import app.helsing85.finance.core.model.CurrencyCode
import app.helsing85.finance.core.model.Split
import app.helsing85.finance.core.model.SplitId
import app.helsing85.finance.core.model.Transaction
import app.helsing85.finance.core.model.TransactionId
import app.helsing85.finance.core.model.TransactionStatus.CLEARED
import app.helsing85.finance.core.model.TransferLeg
import com.google.common.truth.Truth.assertThat
import java.time.LocalDate
import org.junit.Test

class TransactionRulesTest {
    private val pln = AccountId(1)
    private val pln2 = AccountId(2)
    private val eur = AccountId(3)
    private val food = CategoryId(1)
    private val currencies = mapOf(pln to "PLN", pln2 to "PLN", eur to "EUR")

    private fun tx(amount: Long, category: CategoryId? = null, splits: List<Split> = emptyList(), transfer: TransferLeg? = null) =
        Transaction(TransactionId(1), LocalDate.of(2026, 3, 15), pln, category, null, null, amount, null, CLEARED, splits, transfer)

    private fun split(amount: Long, category: CategoryId? = null, transfer: TransferLeg? = null) =
        Split(SplitId(1), category, null, amount, null, transfer)

    private fun leg(account: AccountId, amount: Long) = TransferLeg(account, amount, CLEARED)

    private fun check(transaction: Transaction) =
        violationsOf(transaction) { CurrencyCode(currencies.getValue(it)) }

    @Test
    fun `accepts valid transactions`() {
        assertThat(check(tx(-100, food))).isEmpty()
        assertThat(check(tx(-100))).isEmpty()
        assertThat(check(tx(0))).isEmpty()
        assertThat(check(tx(-100, transfer = leg(pln2, 100)))).isEmpty()
        assertThat(check(tx(-400, transfer = leg(eur, 100)))).isEmpty()
        assertThat(check(tx(-300, splits = listOf(split(-100, food), split(-200, transfer = leg(pln2, 200)))))).isEmpty()
    }

    @Test
    fun `splits must add up to the transaction`() {
        assertThat(check(tx(-300, splits = listOf(split(-100, food), split(-100, food))))).containsExactly(SPLITS_DO_NOT_ADD_UP)
    }

    @Test
    fun `a split parent has no category or transfer of its own`() {
        assertThat(check(tx(-100, food, splits = listOf(split(-100, food))))).containsExactly(SPLIT_PARENT_HAS_CATEGORY)
        assertThat(check(tx(-100, splits = listOf(split(-100, food)), transfer = leg(pln2, 100)))).containsExactly(SPLIT_PARENT_HAS_TRANSFER)
    }

    @Test
    fun `a transfer has no category`() {
        assertThat(check(tx(-100, food, transfer = leg(pln2, 100)))).containsExactly(TRANSFER_HAS_CATEGORY)
        assertThat(check(tx(-100, splits = listOf(split(-100, food, leg(pln2, 100)))))).containsExactly(TRANSFER_HAS_CATEGORY)
    }

    @Test
    fun `a transfer goes to another account`() {
        assertThat(check(tx(-100, transfer = leg(pln, 100)))).containsExactly(TRANSFER_TO_SAME_ACCOUNT)
    }

    @Test
    fun `the two sides of a transfer have opposite signs`() {
        assertThat(check(tx(-400, transfer = leg(eur, -100)))).containsExactly(TRANSFER_SIGNS_NOT_OPPOSITE)
        assertThat(check(tx(-400, transfer = leg(eur, 0)))).containsExactly(TRANSFER_SIGNS_NOT_OPPOSITE)
    }

    @Test
    fun `a transfer in one currency keeps its amount`() {
        assertThat(check(tx(-100, transfer = leg(pln2, 90)))).containsExactly(TRANSFER_AMOUNTS_DIFFER)
    }
}
