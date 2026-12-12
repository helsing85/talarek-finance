package app.helsing85.finance.core.data

import app.helsing85.finance.core.database.SplitEntity
import app.helsing85.finance.core.database.TalarekDatabase
import app.helsing85.finance.core.database.TransferEntity
import app.helsing85.finance.core.database.TxnEntity
import app.helsing85.finance.core.domain.TransactionViolation
import app.helsing85.finance.core.domain.violationsOf
import app.helsing85.finance.core.model.AccountId
import app.helsing85.finance.core.model.CurrencyCode
import app.helsing85.finance.core.model.Transaction
import app.helsing85.finance.core.model.TransactionId
import app.helsing85.finance.core.model.TransferLeg

/** The rules [transaction] breaks, judged against the accounts' currencies in [this] database. */
internal suspend fun TalarekDatabase.violationsOf(transaction: Transaction): Set<TransactionViolation> {
    val currencies = ledgerDao().accountCurrencies().associate { it.id to CurrencyCode(it.currencyCode) }
    return violationsOf(transaction) { id: AccountId -> currencies.getValue(id.value) }
}

/**
 * Writes [transaction] unless it breaks a rule; call it inside a write transaction. [TransactionId.NEW] adds a row; any
 * other id replaces that row with its splits and transfers. Nothing refers to split ids from outside, so they may change.
 */
internal suspend fun TalarekDatabase.writeTransaction(transaction: Transaction): SaveResult {
    val violations = violationsOf(transaction)
    if (violations.isNotEmpty()) return SaveResult.Refused(violations)

    val dao = ledgerDao()
    val id = if (transaction.id == TransactionId.NEW) {
        dao.insert(transaction.toEntity(id = 0))
    } else {
        dao.update(transaction.toEntity(id = transaction.id.value))
        dao.deleteSplitsOf(transaction.id.value)
        dao.deleteTransfersOf(transaction.id.value)
        transaction.id.value
    }
    transaction.transfer?.let { dao.insert(it.toEntity(id, splitId = null)) }
    transaction.splits.forEach { split ->
        val splitId = dao.insert(
            SplitEntity(
                txnId = id,
                categoryId = split.categoryId?.value,
                projectId = split.projectId?.value,
                amountMinor = split.amountMinor,
                memo = split.memo,
            ),
        )
        split.transfer?.let { dao.insert(it.toEntity(id, splitId)) }
    }
    return SaveResult.Saved(TransactionId(id))
}

private fun Transaction.toEntity(id: Long) = TxnEntity(
    id = id,
    date = date,
    accountId = accountId.value,
    categoryId = categoryId?.value,
    projectId = projectId?.value,
    payee = payee,
    amountMinor = amountMinor,
    memo = memo,
    status = status,
)

private fun TransferLeg.toEntity(txnId: Long, splitId: Long?) = TransferEntity(
    txnId = txnId,
    splitId = splitId,
    targetAccountId = targetAccountId.value,
    targetAmountMinor = targetAmountMinor,
    status = status,
)
