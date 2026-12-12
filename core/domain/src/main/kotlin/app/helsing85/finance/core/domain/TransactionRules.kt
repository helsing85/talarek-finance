package app.helsing85.finance.core.domain

import app.helsing85.finance.core.model.AccountId
import app.helsing85.finance.core.model.CurrencyCode
import app.helsing85.finance.core.model.Transaction
import app.helsing85.finance.core.model.TransferLeg

enum class TransactionViolation {
    /** The transaction's amount is not the total of its splits. */
    SPLITS_DO_NOT_ADD_UP,

    /** A split transaction carries its own category; only its splits may. */
    SPLIT_PARENT_HAS_CATEGORY,

    /** A split transaction carries its own transfer; only its splits may. */
    SPLIT_PARENT_HAS_TRANSFER,

    /** A transfer sits on a transaction or split that also has a category. */
    TRANSFER_HAS_CATEGORY,

    /** A transfer sends money to the account it comes from. */
    TRANSFER_TO_SAME_ACCOUNT,

    /** The two sides of a transfer do not have opposite signs. */
    TRANSFER_SIGNS_NOT_OPPOSITE,

    /** A transfer between accounts in one currency changes the amount. */
    TRANSFER_AMOUNTS_DIFFER,
}

/** Everything wrong with [transaction], or nothing. [currencyOf] gives the currency of any account it refers to. */
fun violationsOf(transaction: Transaction, currencyOf: (AccountId) -> CurrencyCode): Set<TransactionViolation> {
    val violations = mutableSetOf<TransactionViolation>()

    if (transaction.splits.isNotEmpty()) {
        val total = transaction.splits.fold(0L) { sum, split -> Math.addExact(sum, split.amountMinor) }
        if (total != transaction.amountMinor) violations += TransactionViolation.SPLITS_DO_NOT_ADD_UP
        if (transaction.categoryId != null) violations += TransactionViolation.SPLIT_PARENT_HAS_CATEGORY
        if (transaction.transfer != null) violations += TransactionViolation.SPLIT_PARENT_HAS_TRANSFER
    }

    fun checkTransfer(leg: TransferLeg?, sentMinor: Long, hasCategory: Boolean) {
        if (leg == null) return
        if (hasCategory) violations += TransactionViolation.TRANSFER_HAS_CATEGORY
        if (leg.targetAccountId == transaction.accountId) violations += TransactionViolation.TRANSFER_TO_SAME_ACCOUNT
        if (sentMinor.compareTo(0L) != -leg.targetAmountMinor.compareTo(0L)) {
            violations += TransactionViolation.TRANSFER_SIGNS_NOT_OPPOSITE
        }
        val sameCurrency = currencyOf(leg.targetAccountId) == currencyOf(transaction.accountId)
        if (sameCurrency && Math.addExact(sentMinor, leg.targetAmountMinor) != 0L) {
            violations += TransactionViolation.TRANSFER_AMOUNTS_DIFFER
        }
    }

    checkTransfer(transaction.transfer, transaction.amountMinor, transaction.categoryId != null)
    transaction.splits.forEach { checkTransfer(it.transfer, it.amountMinor, it.categoryId != null) }

    return violations
}
