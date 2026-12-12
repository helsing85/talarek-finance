package app.helsing85.finance.core.database

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.Query
import androidx.room3.Update
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow

/**
 * Accounts, groups, categories and projects as things to edit.
 * Budget and report elements have no foreign keys, so the "in use" queries must ask about them by their codes.
 * Payees are text on each transaction and schedule, with no table of their own, so renaming one rewrites that text.
 */
@Dao
interface CatalogDao {
    /** A currency's exponent gives every stored amount its meaning, so adding one never changes one already there. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addCurrency(currency: CurrencyEntity)

    @Query("SELECT * FROM account WHERE id = :id")
    suspend fun account(id: Long): AccountEntity?

    @Query("SELECT * FROM account")
    suspend fun allAccounts(): List<AccountEntity>

    @Insert
    suspend fun insert(account: AccountEntity): Long

    @Update
    suspend fun update(account: AccountEntity)

    @Query("DELETE FROM account WHERE id = :id")
    suspend fun deleteAccount(id: Long)

    @Query("UPDATE account SET position = :position WHERE id = :id")
    suspend fun setAccountPosition(id: Long, position: Int)

    @Query(
        """
        SELECT EXISTS(SELECT 1 FROM txn WHERE account_id = :id)
            OR EXISTS(SELECT 1 FROM transfer WHERE target_account_id = :id)
            OR EXISTS(SELECT 1 FROM schedule WHERE account_id = :id OR target_account_id = :id)
            OR EXISTS(SELECT 1 FROM schedule_split WHERE target_account_id = :id)
        """,
    )
    suspend fun accountHasRows(id: Long): Boolean

    @Query(
        """
        SELECT EXISTS(SELECT 1 FROM budget_element WHERE element = 'A' AND element_id = :id)
            OR EXISTS(SELECT 1 FROM report_id_element WHERE element IN ('A', 'I') AND element_id = :id)
        """,
    )
    suspend fun accountInBudgetOrReport(id: Long): Boolean

    @Query("SELECT id, position, name FROM account_group ORDER BY position, name")
    suspend fun allGroups(): List<GroupRow>

    @Insert
    suspend fun insert(group: AccountGroupEntity): Long

    @Update
    suspend fun update(group: AccountGroupEntity)

    @Query("DELETE FROM account_group WHERE id = :id")
    suspend fun deleteGroup(id: Long)

    @Query("UPDATE account_group SET position = :position WHERE id = :id")
    suspend fun setGroupPosition(id: Long, position: Int)

    @Query("SELECT account_id FROM account_group_member WHERE group_id = :groupId")
    suspend fun accountsOfGroup(groupId: Long): List<Long>

    @Query("SELECT group_id FROM account_group_member WHERE account_id = :accountId")
    suspend fun groupsOfAccount(accountId: Long): List<Long>

    @Insert
    suspend fun insert(member: AccountGroupMemberEntity): Long

    @Query("DELETE FROM account_group_member WHERE group_id = :groupId")
    suspend fun clearGroup(groupId: Long)

    @Query("DELETE FROM account_group_member WHERE account_id = :accountId")
    suspend fun clearAccountGroups(accountId: Long)

    @Query("SELECT * FROM category")
    fun categories(): Flow<List<CategoryEntity>>

    @Query("SELECT * FROM category")
    suspend fun allCategories(): List<CategoryEntity>

    @Insert
    suspend fun insert(category: CategoryEntity): Long

    @Update
    suspend fun update(category: CategoryEntity)

    @Query("DELETE FROM category WHERE id = :id")
    suspend fun deleteCategory(id: Long)

    @Query(
        """
        SELECT EXISTS(SELECT 1 FROM txn WHERE category_id = :id)
            OR EXISTS(SELECT 1 FROM split WHERE category_id = :id)
            OR EXISTS(SELECT 1 FROM schedule WHERE category_id = :id)
            OR EXISTS(SELECT 1 FROM schedule_split WHERE category_id = :id)
            OR EXISTS(SELECT 1 FROM budget_element WHERE element = 'C' AND element_id = :id)
            OR EXISTS(SELECT 1 FROM report_id_element WHERE element = 'C' AND element_id = :id)
        """,
    )
    suspend fun categoryInUse(id: Long): Boolean

    @Query("SELECT * FROM project")
    fun projects(): Flow<List<ProjectEntity>>

    @Query("SELECT * FROM project")
    suspend fun allProjects(): List<ProjectEntity>

    @Insert
    suspend fun insert(project: ProjectEntity): Long

    @Update
    suspend fun update(project: ProjectEntity)

    @Query("DELETE FROM project WHERE id = :id")
    suspend fun deleteProject(id: Long)

    @Query(
        """
        SELECT EXISTS(SELECT 1 FROM txn WHERE project_id = :id)
            OR EXISTS(SELECT 1 FROM split WHERE project_id = :id)
            OR EXISTS(SELECT 1 FROM schedule WHERE project_id = :id)
            OR EXISTS(SELECT 1 FROM schedule_split WHERE project_id = :id)
            OR EXISTS(SELECT 1 FROM budget_element WHERE element = 'P' AND element_id = :id)
            OR EXISTS(SELECT 1 FROM report_id_element WHERE element = 'P' AND element_id = :id)
        """,
    )
    suspend fun projectInUse(id: Long): Boolean

    @Query("SELECT * FROM exchange_rate ORDER BY date DESC, from_code, to_code")
    fun rates(): Flow<List<ExchangeRateEntity>>

    @Query("SELECT * FROM exchange_rate")
    suspend fun allRates(): List<ExchangeRateEntity>

    /** The first day each currency had money moving, counting what transfers bring in. Schedules do not count. */
    @Query(
        """
        SELECT code, MIN(date) AS firstDate FROM (
            SELECT a.currency_code AS code, t.date AS date FROM txn t JOIN account a ON a.id = t.account_id
            UNION ALL
            SELECT a.currency_code, t.date FROM transfer x JOIN txn t ON t.id = x.txn_id JOIN account a ON a.id = x.target_account_id
        ) GROUP BY code
        """,
    )
    suspend fun firstUseOfCurrencies(): List<CurrencyFirstUse>

    /** Rates on [date] between the two currencies, in either direction. */
    @Query(
        """
        SELECT * FROM exchange_rate WHERE date = :date
            AND ((from_code = :a AND to_code = :b) OR (from_code = :b AND to_code = :a))
        """,
    )
    suspend fun ratesOn(date: LocalDate, a: String, b: String): List<ExchangeRateEntity>

    @Insert
    suspend fun insert(rate: ExchangeRateEntity): Long

    @Update
    suspend fun update(rate: ExchangeRateEntity)

    @Query("DELETE FROM exchange_rate WHERE id IN (:ids)")
    suspend fun deleteRates(ids: Collection<Long>)

    /** Every payee written on a transaction or schedule, with how many rows use it. An empty payee counts as none. */
    @Query(PAYEES)
    fun payees(): Flow<List<PayeeRow>>

    @Query(PAYEES)
    suspend fun allPayees(): List<PayeeRow>

    @Query("UPDATE txn SET payee = :new WHERE payee = :old")
    suspend fun renamePayeeInTransactions(old: String, new: String): Int

    @Query("UPDATE schedule SET payee = :new WHERE payee = :old")
    suspend fun renamePayeeInSchedules(old: String, new: String): Int

    /** Report filters name payees by their text, under the element code `E`. */
    @Query("UPDATE report_text_element SET text = :new WHERE element = 'E' AND text = :old")
    suspend fun renamePayeeInReports(old: String, new: String): Int

    /**
     * Every memo with the category of the row it is on, and how many rows have that pair, over transactions, split
     * lines, schedules and schedule lines. A split's own memo, and a transfer's, have no category.
     */
    @Query(MEMOS)
    fun memos(): Flow<List<MemoRow>>

    @Query(MEMOS)
    suspend fun allMemos(): List<MemoRow>

    @Query("UPDATE txn SET memo = :new WHERE memo = :old AND category_id IS :categoryId")
    suspend fun renameMemoInTransactions(old: String, categoryId: Long?, new: String): Int

    @Query("UPDATE split SET memo = :new WHERE memo = :old AND category_id IS :categoryId")
    suspend fun renameMemoInSplits(old: String, categoryId: Long?, new: String): Int

    @Query("UPDATE schedule SET memo = :new WHERE memo = :old AND category_id IS :categoryId")
    suspend fun renameMemoInSchedules(old: String, categoryId: Long?, new: String): Int

    @Query("UPDATE schedule_split SET memo = :new WHERE memo = :old AND category_id IS :categoryId")
    suspend fun renameMemoInScheduleSplits(old: String, categoryId: Long?, new: String): Int

    /** Only rows that may carry a category: neither a split's own row nor a transfer, which keep theirs. */
    @Query(
        """
        UPDATE txn SET category_id = :new WHERE memo = :memo AND category_id IS :old
            AND id NOT IN (SELECT txn_id FROM split) AND id NOT IN (SELECT txn_id FROM transfer WHERE split_id IS NULL)
        """,
    )
    suspend fun recategorizeMemoInTransactions(memo: String, old: Long?, new: Long?): Int

    @Query("UPDATE split SET category_id = :new WHERE memo = :memo AND category_id IS :old AND id NOT IN (SELECT split_id FROM transfer WHERE split_id IS NOT NULL)")
    suspend fun recategorizeMemoInSplits(memo: String, old: Long?, new: Long?): Int

    @Query(
        """
        UPDATE schedule SET category_id = :new WHERE memo = :memo AND category_id IS :old
            AND target_account_id IS NULL AND id NOT IN (SELECT schedule_id FROM schedule_split)
        """,
    )
    suspend fun recategorizeMemoInSchedules(memo: String, old: Long?, new: Long?): Int

    @Query("UPDATE schedule_split SET category_id = :new WHERE memo = :memo AND category_id IS :old AND target_account_id IS NULL")
    suspend fun recategorizeMemoInScheduleSplits(memo: String, old: Long?, new: Long?): Int
}

data class PayeeRow(val name: String, val uses: Int)

/** A memo on rows of one category ([categoryId] null for none), with the category's name as `Parent: Child`. */
data class MemoRow(val name: String, val categoryId: Long?, val categoryName: String?, val categoryColor: Int?, val uses: Int)

data class CurrencyFirstUse(val code: String, val firstDate: LocalDate)

private const val MEMOS = """
    SELECT m.memo AS name, m.categoryId AS categoryId,
        CASE WHEN c.id IS NOT NULL THEN IFNULL(p.name || ': ', '') || c.name END AS categoryName, c.color AS categoryColor,
        COUNT(*) AS uses
    FROM (
        SELECT memo, category_id AS categoryId FROM txn WHERE memo IS NOT NULL AND memo <> ''
        UNION ALL
        SELECT memo, category_id FROM split WHERE memo IS NOT NULL AND memo <> ''
        UNION ALL
        SELECT memo, category_id FROM schedule WHERE memo IS NOT NULL AND memo <> ''
        UNION ALL
        SELECT memo, category_id FROM schedule_split WHERE memo IS NOT NULL AND memo <> ''
    ) m LEFT JOIN category c ON c.id = m.categoryId LEFT JOIN category p ON p.id = c.parent_id
    GROUP BY m.memo, m.categoryId
"""

private const val PAYEES = """
    SELECT payee AS name, COUNT(*) AS uses FROM (
        SELECT payee FROM txn WHERE payee IS NOT NULL AND payee <> ''
        UNION ALL
        SELECT payee FROM schedule WHERE payee IS NOT NULL AND payee <> ''
    ) GROUP BY payee
"""
