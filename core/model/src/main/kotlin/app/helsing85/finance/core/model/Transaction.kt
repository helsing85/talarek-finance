package app.helsing85.finance.core.model

import java.time.LocalDate

enum class TransactionStatus { UNRECONCILED, CLEARED, RECONCILED, VOID }

/**
 * The receiving side of a transfer. The sending side is the transaction or split that holds this leg.
 * [targetAmountMinor] is in the target account's currency. A leg has its own status, separate from the sender's.
 */
data class TransferLeg(
    val targetAccountId: AccountId,
    val targetAmountMinor: Long,
    val status: TransactionStatus,
)

data class Split(
    val id: SplitId,
    val categoryId: CategoryId?,
    val projectId: ProjectId?,
    val amountMinor: Long,
    val memo: String?,
    val transfer: TransferLeg?,
)

/**
 * A real transaction. Schedule templates are a separate type, so they cannot reach balance math.
 * [amountMinor] is in the account's currency and is negative for money leaving it. With [splits], it is their total.
 */
data class Transaction(
    val id: TransactionId,
    val date: LocalDate,
    val accountId: AccountId,
    val categoryId: CategoryId?,
    val projectId: ProjectId?,
    val payee: String?,
    val amountMinor: Long,
    val memo: String?,
    val status: TransactionStatus,
    val splits: List<Split> = emptyList(),
    val transfer: TransferLeg? = null,
) {
    /** The transfer legs of the transaction and its splits. */
    val transferLegs: List<TransferLeg>
        get() = listOfNotNull(transfer) + splits.mapNotNull { it.transfer }
}
