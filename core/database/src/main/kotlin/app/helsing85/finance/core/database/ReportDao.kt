package app.helsing85.finance.core.database

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.Query
import androidx.room3.Update
import app.helsing85.finance.core.model.TransactionStatus
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow

/**
 * One thing a report counts, as `ReportEntry` in core:domain describes it: a transaction without splits, a split
 * line, or the receiving side of a transfer ([received] is true). [transferAccountId] is the other side's account.
 */
data class ReportEntryRow(
    val txnId: Long,
    val splitId: Long?,
    val date: LocalDate,
    val accountId: Long,
    val amountMinor: Long,
    val categoryId: Long?,
    val projectId: Long?,
    val payee: String?,
    val memo: String?,
    val status: TransactionStatus,
    val transferAccountId: Long?,
    val received: Boolean,
)

data class ParentRow(val id: Long, val parentId: Long?)

data class AccountCurrencyCodeRow(val id: Long, val currencyCode: String)

/** A name for showing a report. [color] is a category's, as ARGB; accounts and projects have none. */
data class LabelRow(val id: Long, val parentId: Long?, val name: String, val color: Int?)

@Dao
interface ReportDao {
    /** Every entry, void ones too: the report engine decides what counts. Schedule templates are not in these tables. */
    @Query(
        """
        SELECT t.id AS txnId, NULL AS splitId, t.date AS date, t.account_id AS accountId, t.amount_minor AS amountMinor,
            t.category_id AS categoryId, t.project_id AS projectId, t.payee AS payee, t.memo AS memo, t.status AS status,
            x.target_account_id AS transferAccountId, 0 AS received
        FROM txn t LEFT JOIN transfer x ON x.txn_id = t.id AND x.split_id IS NULL
        WHERE NOT EXISTS (SELECT 1 FROM split s WHERE s.txn_id = t.id)
        UNION ALL
        SELECT t.id, s.id, t.date, t.account_id, s.amount_minor, s.category_id, s.project_id, t.payee, s.memo, t.status,
            x.target_account_id, 0
        FROM split s JOIN txn t ON t.id = s.txn_id LEFT JOIN transfer x ON x.split_id = s.id
        UNION ALL
        SELECT t.id, x.split_id, t.date, x.target_account_id, x.target_amount_minor, NULL,
            CASE WHEN x.split_id IS NULL THEN t.project_id ELSE s.project_id END, t.payee,
            CASE WHEN x.split_id IS NULL THEN t.memo ELSE s.memo END, x.status, t.account_id, 1
        FROM transfer x JOIN txn t ON t.id = x.txn_id LEFT JOIN split s ON s.id = x.split_id
        """,
    )
    suspend fun entries(): List<ReportEntryRow>

    /** Emits again whenever a table that reports read is written; the value itself means nothing. */
    @Query(
        """
        SELECT (SELECT COUNT(*) FROM txn) + (SELECT COUNT(*) FROM split) + (SELECT COUNT(*) FROM transfer)
            + (SELECT COUNT(*) FROM exchange_rate) + (SELECT COUNT(*) FROM account) + (SELECT COUNT(*) FROM category)
            + (SELECT COUNT(*) FROM project) + (SELECT COUNT(*) FROM currency)
            + (SELECT COUNT(*) FROM schedule) + (SELECT COUNT(*) FROM schedule_split)
        """,
    )
    fun changes(): Flow<Long>

    @Query("SELECT * FROM exchange_rate")
    suspend fun rates(): List<ExchangeRateEntity>

    @Query("SELECT * FROM currency")
    suspend fun currencies(): List<CurrencyEntity>

    @Query("SELECT id, currency_code AS currencyCode FROM account")
    suspend fun accountCurrencies(): List<AccountCurrencyCodeRow>

    @Query("SELECT id, parent_id AS parentId FROM category")
    suspend fun categoryParents(): List<ParentRow>

    @Query("SELECT id, parent_id AS parentId FROM project")
    suspend fun projectParents(): List<ParentRow>

    @Query("SELECT id, NULL AS parentId, name, NULL AS color FROM account")
    suspend fun accountLabels(): List<LabelRow>

    @Query("SELECT id, parent_id AS parentId, name, color FROM category")
    suspend fun categoryLabels(): List<LabelRow>

    @Query("SELECT id, parent_id AS parentId, name, NULL AS color FROM project")
    suspend fun projectLabels(): List<LabelRow>

    @Query("SELECT DISTINCT payee FROM txn WHERE payee IS NOT NULL AND payee <> '' ORDER BY payee COLLATE NOCASE")
    suspend fun payees(): List<String>

    /** The currency most accounts use; ties go to the first code. */
    @Query("SELECT currency_code FROM account GROUP BY currency_code ORDER BY COUNT(*) DESC, currency_code LIMIT 1")
    suspend fun mainCurrency(): String?

    @Query("SELECT * FROM report ORDER BY name COLLATE NOCASE")
    fun savedReports(): Flow<List<ReportEntity>>

    @Query("SELECT * FROM report WHERE id = :id")
    suspend fun savedReport(id: Long): ReportEntity?

    @Query("SELECT * FROM report")
    suspend fun allSavedReports(): List<ReportEntity>

    @Query("SELECT * FROM report_id_element WHERE report_id = :reportId ORDER BY id")
    suspend fun idElements(reportId: Long): List<ReportIdElementEntity>

    @Query("SELECT * FROM report_text_element WHERE report_id = :reportId ORDER BY id")
    suspend fun textElements(reportId: Long): List<ReportTextElementEntity>

    @Insert
    suspend fun insert(report: ReportEntity): Long

    @Update
    suspend fun update(report: ReportEntity)

    @Insert
    suspend fun insertIdElements(elements: List<ReportIdElementEntity>)

    @Insert
    suspend fun insertTextElements(elements: List<ReportTextElementEntity>)

    @Query("DELETE FROM report_id_element WHERE report_id = :reportId")
    suspend fun deleteIdElements(reportId: Long)

    @Query("DELETE FROM report_text_element WHERE report_id = :reportId")
    suspend fun deleteTextElements(reportId: Long)

    /** Its elements go with it. */
    @Query("DELETE FROM report WHERE id = :id")
    suspend fun deleteReport(id: Long)
}
