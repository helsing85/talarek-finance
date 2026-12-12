package app.helsing85.finance.core.database

import app.helsing85.finance.core.model.TransactionStatus
import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.Query
import androidx.room3.Update
import androidx.room3.Upsert
import java.time.LocalDate

data class AccountCurrencyRow(val id: Long, val currencyCode: String)

@Dao
interface LedgerDao {
    @Upsert
    suspend fun upsert(currency: CurrencyEntity)

    @Insert
    suspend fun insert(account: AccountEntity): Long

    @Insert
    suspend fun insert(category: CategoryEntity): Long

    @Insert
    suspend fun insert(txn: TxnEntity): Long

    @Insert
    suspend fun insert(split: SplitEntity): Long

    @Insert
    suspend fun insert(transfer: TransferEntity): Long

    @Insert
    suspend fun insert(schedule: ScheduleEntity): Long

    @Update
    suspend fun update(txn: TxnEntity)

    @Query("DELETE FROM txn WHERE id = :id")
    suspend fun deleteTxn(id: Long)

    /** A transaction's own status, which is also the sending side's of its transfers. */
    @Query("UPDATE txn SET status = :status WHERE id = :id")
    suspend fun setTxnStatus(id: Long, status: TransactionStatus)

    /** The receiving side's status of one transfer. */
    @Query("UPDATE transfer SET status = :status WHERE id = :id")
    suspend fun setTransferStatus(id: Long, status: TransactionStatus)

    /** Their transfers go with them, by cascade. */
    @Query("DELETE FROM split WHERE txn_id = :txnId")
    suspend fun deleteSplitsOf(txnId: Long)

    @Query("DELETE FROM transfer WHERE txn_id = :txnId")
    suspend fun deleteTransfersOf(txnId: Long)

    @Query("SELECT * FROM txn WHERE id = :id")
    suspend fun txn(id: Long): TxnEntity?

    @Query("SELECT * FROM split WHERE txn_id = :txnId ORDER BY id")
    suspend fun splitsOf(txnId: Long): List<SplitEntity>

    @Query("SELECT * FROM transfer WHERE txn_id = :txnId")
    suspend fun transfersOf(txnId: Long): List<TransferEntity>

    @Query("SELECT id, currency_code AS currencyCode FROM account")
    suspend fun accountCurrencies(): List<AccountCurrencyRow>

    @Query("DELETE FROM account WHERE id = :id")
    suspend fun deleteAccount(id: Long)
}

/** One line of an account's history and the account's balance after it. */
data class RunningBalanceRow(
    val date: LocalDate,
    val txnId: Long,
    val amountMinor: Long,
    val balanceMinor: Long,
)

/** Balance rules are explained on `accountBalance` in core:domain, which these queries must match. */
@Dao
interface BalanceDao {
    @Query(
        """
        SELECT COALESCE(SUM(amount), 0) FROM (
            SELECT t.amount_minor AS amount FROM txn t
            WHERE t.account_id = :accountId AND t.date <= :asOf AND t.status <> 'V'
            UNION ALL
            SELECT x.target_amount_minor FROM transfer x JOIN txn t ON t.id = x.txn_id
            WHERE x.target_account_id = :accountId AND t.date <= :asOf AND x.status <> 'V'
        )
        """,
    )
    suspend fun balance(accountId: Long, asOf: LocalDate): Long

    @Query(
        """
        SELECT date, txnId, amountMinor,
            SUM(amountMinor) OVER (ORDER BY date, txnId, side ROWS UNBOUNDED PRECEDING) AS balanceMinor
        FROM (
            SELECT t.date AS date, t.id AS txnId, 0 AS side, t.amount_minor AS amountMinor FROM txn t
            WHERE t.account_id = :accountId AND t.status <> 'V'
            UNION ALL
            SELECT t.date, t.id, 1, x.target_amount_minor FROM transfer x JOIN txn t ON t.id = x.txn_id
            WHERE x.target_account_id = :accountId AND x.status <> 'V'
        )
        ORDER BY date, txnId, side
        """,
    )
    suspend fun runningBalance(accountId: Long): List<RunningBalanceRow>
}
