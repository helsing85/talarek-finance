package app.helsing85.finance.core.database

import androidx.room3.Dao
import androidx.room3.Query
import java.time.LocalDate

/** What QIF and CSV export reads: transactions of a date range with their splits and transfers, and every name. */
@Dao
interface InterchangeDao {
    @Query("SELECT * FROM txn WHERE date BETWEEN :from AND :to ORDER BY date, id")
    suspend fun txnsIn(from: LocalDate, to: LocalDate): List<TxnEntity>

    @Query("SELECT s.* FROM split s JOIN txn t ON t.id = s.txn_id WHERE t.date BETWEEN :from AND :to ORDER BY s.txn_id, s.id")
    suspend fun splitsIn(from: LocalDate, to: LocalDate): List<SplitEntity>

    @Query("SELECT x.* FROM transfer x JOIN txn t ON t.id = x.txn_id WHERE t.date BETWEEN :from AND :to ORDER BY x.txn_id, x.split_id, x.id")
    suspend fun transfersIn(from: LocalDate, to: LocalDate): List<TransferEntity>

    /** The first day with a transaction; null when there is none. Schedules are kept apart, so they do not count. */
    @Query("SELECT MIN(date) FROM txn")
    suspend fun firstDate(): LocalDate?

    /** The last day with a transaction, dated ahead or not; null when there is none. */
    @Query("SELECT MAX(date) FROM txn")
    suspend fun lastDate(): LocalDate?

    @Query("SELECT * FROM account ORDER BY name")
    suspend fun accounts(): List<AccountEntity>

    @Query("SELECT * FROM category")
    suspend fun categories(): List<CategoryEntity>

    @Query("SELECT * FROM project")
    suspend fun projects(): List<ProjectEntity>

    @Query("SELECT * FROM currency")
    suspend fun currencies(): List<CurrencyEntity>
}
