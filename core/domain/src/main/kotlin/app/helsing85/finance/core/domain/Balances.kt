package app.helsing85.finance.core.domain

import app.helsing85.finance.core.model.AccountId
import app.helsing85.finance.core.model.Transaction
import app.helsing85.finance.core.model.TransactionStatus
import java.time.LocalDate

/**
 * The account's balance at the end of [asOf], in its minor units: its own transactions plus the transfers into it.
 * Anything dated later does not count yet. The two sides of a transfer are judged separately: a void sender drops
 * only the sending side, and a void leg drops only the receiving side. Both use the transaction's date.
 */
fun accountBalance(accountId: AccountId, asOf: LocalDate, transactions: Iterable<Transaction>): Long {
    var balance = 0L
    for (transaction in transactions) {
        if (transaction.date > asOf) continue
        if (transaction.accountId == accountId && transaction.status != TransactionStatus.VOID) {
            balance = Math.addExact(balance, transaction.amountMinor)
        }
        for (leg in transaction.transferLegs) {
            if (leg.targetAccountId == accountId && leg.status != TransactionStatus.VOID) {
                balance = Math.addExact(balance, leg.targetAmountMinor)
            }
        }
    }
    return balance
}
