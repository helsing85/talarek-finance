package app.helsing85.finance.core.database

import androidx.room3.Dao
import androidx.room3.Query
import app.helsing85.finance.core.model.TransactionStatus
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow

/** An account with its balance at the end of a date. */
data class AccountOverviewRow(
    val id: Long,
    val position: Int,
    val closed: Boolean,
    val name: String,
    val type: String,
    val currencyCode: String,
    val exponent: Int,
    val balanceMinor: Long,
    val description: String? = null,
)

data class GroupRow(val id: Long, val position: Int, val name: String)

data class GroupMemberRow(val groupId: Long, val accountId: Long)

/**
 * What a search looks through: a whole transaction ([splitId] is 0, and [splitCount] says how many lines it has), or
 * one line of a split. For a line, [memo], [categoryName], [projectName] and [amountMinor] are the line's own, and
 * [txnMemo] is the transaction's.
 * Names are written `Parent:Child`, so that a search can name both. The `target` fields describe a transfer, if this
 * is one, as the receiving account sees it.
 */
data class SearchRow(
    val txnId: Long,
    val splitId: Long,
    val accountId: Long,
    val accountName: String,
    val currencyCode: String,
    val exponent: Int,
    val date: LocalDate,
    val amountMinor: Long,
    val status: TransactionStatus,
    val payee: String?,
    val memo: String?,
    val txnMemo: String?,
    val categoryName: String?,
    val projectName: String?,
    val splitCount: Int = 0,
    val targetAccountId: Long? = null,
    val targetAccountName: String? = null,
    val targetCurrencyCode: String? = null,
    val targetExponent: Int? = null,
    val targetAmountMinor: Long? = null,
    val targetStatus: TransactionStatus? = null,
    /** The category's own color, as ARGB. */
    val categoryColor: Int? = null,
    /**
     * For a whole transaction split into one line, what that line is for: its category, as `Parent:Child`, and color,
     * or the account its transfer goes to or comes from. Only shown; a search matches the line's own row.
     */
    val oneLineCategoryName: String? = null,
    val oneLineCategoryColor: Int? = null,
    val oneLineTargetName: String? = null,
    /** The row's own category, for showing exactly one memo with its category. */
    val categoryId: Long? = null,
)

/** A category or project, with the name of its parent if it has one. Only a category has a [color], as ARGB. */
data class NamedChoiceRow(val id: Long, val parentId: Long?, val parentName: String?, val name: String, val color: Int? = null)

/**
 * One line of an account's history. A line is either the account's own transaction or a transfer arriving from
 * another account ([isIncoming]), and a transaction can send several of those here, one per split, so [transferId] tells
 * them apart; it is 0 on the account's own line. A void line is shown, but does not change [balanceMinor], the balance after it.
 */
data class LedgerLineRow(
    val txnId: Long,
    val isIncoming: Boolean,
    val transferId: Long,
    val date: LocalDate,
    val amountMinor: Long,
    val status: TransactionStatus,
    val payee: String?,
    val memo: String?,
    val categoryName: String?,
    val categoryParentName: String?,
    val splitCount: Int,
    val otherAccountName: String?,
    val balanceMinor: Long,
    /** The category's own color, as ARGB. */
    val categoryColor: Int? = null,
    /** The project: the line's own for one split line or a transfer's receiving side, else the transaction's. */
    val projectName: String? = null,
    val projectParentName: String? = null,
)

/** Read-only queries for the screens. Balance rules are explained on `accountBalance` in core:domain. */
@Dao
interface OverviewDao {
    @Query(
        """
        SELECT a.id, a.position, a.closed, a.name, a.type, a.currency_code AS currencyCode, c.exponent, a.description,
            IFNULL((SELECT SUM(t.amount_minor) FROM txn t
                    WHERE t.account_id = a.id AND t.date <= :asOf AND t.status <> 'V'), 0)
            + IFNULL((SELECT SUM(x.target_amount_minor) FROM transfer x JOIN txn t ON t.id = x.txn_id
                    WHERE x.target_account_id = a.id AND t.date <= :asOf AND x.status <> 'V'), 0) AS balanceMinor
        FROM account a JOIN currency c ON c.code = a.currency_code
        ORDER BY a.position, a.name
        """,
    )
    fun accounts(asOf: LocalDate): Flow<List<AccountOverviewRow>>

    @Query("SELECT * FROM exchange_rate")
    fun rates(): Flow<List<ExchangeRateEntity>>

    @Query("SELECT * FROM currency")
    fun currencies(): Flow<List<CurrencyEntity>>

    @Query("SELECT id, position, name FROM account_group ORDER BY position, name")
    fun groups(): Flow<List<GroupRow>>

    @Query("SELECT group_id AS groupId, account_id AS accountId FROM account_group_member")
    fun groupMembers(): Flow<List<GroupMemberRow>>

    @Query(
        """
        WITH lines AS (
            SELECT t.id AS txnId, 0 AS isIncoming, 0 AS transferId, t.date AS date, t.amount_minor AS amountMinor, t.status AS status,
                t.payee AS payee, t.memo AS memo, c.name AS categoryName, p.name AS categoryParentName, c.color AS categoryColor,
                (SELECT COUNT(*) FROM split s WHERE s.txn_id = t.id) AS splitCount,
                (SELECT b.name FROM transfer x JOIN account b ON b.id = x.target_account_id
                    WHERE x.txn_id = t.id AND x.split_id IS one.id) AS otherAccountName,
                pr.name AS projectName, pp.name AS projectParentName
            FROM txn t
            LEFT JOIN split one ON one.txn_id = t.id AND (SELECT COUNT(*) FROM split s WHERE s.txn_id = t.id) = 1
            LEFT JOIN category c ON c.id = COALESCE(one.category_id, t.category_id) LEFT JOIN category p ON p.id = c.parent_id
            LEFT JOIN project pr ON pr.id = COALESCE(one.project_id, t.project_id) LEFT JOIN project pp ON pp.id = pr.parent_id
            WHERE t.account_id = :accountId
            UNION ALL
            SELECT t.id, 1, x.id, t.date, x.target_amount_minor, x.status, t.payee, COALESCE(s.memo, t.memo), NULL, NULL, NULL, 0, a.name,
                pr.name, pp.name
            FROM transfer x JOIN txn t ON t.id = x.txn_id JOIN account a ON a.id = t.account_id
            LEFT JOIN split s ON s.id = x.split_id
            LEFT JOIN project pr ON pr.id = COALESCE(s.project_id, t.project_id) LEFT JOIN project pp ON pp.id = pr.parent_id
            WHERE x.target_account_id = :accountId
        )
        SELECT txnId, isIncoming, transferId, date, amountMinor, status, payee, memo, categoryName, categoryParentName, categoryColor, splitCount, otherAccountName,
            projectName, projectParentName,
            SUM(CASE WHEN status = 'V' THEN 0 ELSE amountMinor END)
                OVER (ORDER BY date, txnId, isIncoming, transferId ROWS UNBOUNDED PRECEDING) AS balanceMinor
        FROM lines
        ORDER BY date DESC, txnId DESC, isIncoming DESC, transferId DESC
        """,
    )
    /** A split of one line shows as that line: its category, or its transfer, through the `one` join. */
    fun ledger(accountId: Long): Flow<List<LedgerLineRow>>

    /**
     * The newest [limit] lines of [ledger], with the same running balances, to show at once while the whole list is
     * read. It picks those lines first and looks up their names only, and counts each balance back from the account's
     * total: the total less every newer line.
     */
    @Query(
        """
        WITH base AS (
            SELECT t.id AS txnId, 0 AS isIncoming, 0 AS transferId, t.date AS date, t.amount_minor AS amountMinor, t.status AS status
            FROM txn t WHERE t.account_id = :accountId
            UNION ALL
            SELECT t.id, 1, x.id, t.date, x.target_amount_minor, x.status
            FROM transfer x JOIN txn t ON t.id = x.txn_id WHERE x.target_account_id = :accountId
        ), newest AS (
            SELECT txnId, isIncoming, transferId, date, amountMinor, status,
                (SELECT IFNULL(SUM(CASE WHEN status = 'V' THEN 0 ELSE amountMinor END), 0) FROM base)
                    - IFNULL(SUM(CASE WHEN status = 'V' THEN 0 ELSE amountMinor END) OVER (
                        ORDER BY date DESC, txnId DESC, isIncoming DESC, transferId DESC
                        ROWS BETWEEN UNBOUNDED PRECEDING AND 1 PRECEDING), 0) AS balanceMinor
            FROM base
            ORDER BY date DESC, txnId DESC, isIncoming DESC, transferId DESC
            LIMIT :limit
        )
        SELECT n.txnId, n.isIncoming, n.transferId, n.date, n.amountMinor, n.status, t.payee,
            CASE WHEN n.isIncoming = 1 THEN COALESCE(xs.memo, t.memo) ELSE t.memo END AS memo,
            CASE WHEN n.isIncoming = 0 THEN c.name END AS categoryName,
            CASE WHEN n.isIncoming = 0 THEN p.name END AS categoryParentName,
            CASE WHEN n.isIncoming = 0 THEN c.color END AS categoryColor,
            CASE WHEN n.isIncoming = 0 THEN (SELECT COUNT(*) FROM split s WHERE s.txn_id = t.id) ELSE 0 END AS splitCount,
            CASE WHEN n.isIncoming = 0
                THEN (SELECT b.name FROM transfer x JOIN account b ON b.id = x.target_account_id WHERE x.txn_id = t.id AND x.split_id IS one.id)
                ELSE src.name END AS otherAccountName,
            pr.name AS projectName, pp.name AS projectParentName,
            n.balanceMinor
        FROM newest n JOIN txn t ON t.id = n.txnId JOIN account src ON src.id = t.account_id
            LEFT JOIN split one ON n.isIncoming = 0 AND one.txn_id = t.id AND (SELECT COUNT(*) FROM split s WHERE s.txn_id = t.id) = 1
            LEFT JOIN category c ON n.isIncoming = 0 AND c.id = COALESCE(one.category_id, t.category_id)
            LEFT JOIN category p ON p.id = c.parent_id
            LEFT JOIN transfer xx ON n.isIncoming = 1 AND xx.id = n.transferId LEFT JOIN split xs ON xs.id = xx.split_id
            -- Only one of `one` (a line of its own) and `xs` (a receiving side) can be there.
            LEFT JOIN project pr ON pr.id = COALESCE(one.project_id, xs.project_id, t.project_id) LEFT JOIN project pp ON pp.id = pr.parent_id
        ORDER BY n.date DESC, n.txnId DESC, n.isIncoming DESC, n.transferId DESC
        """,
    )
    suspend fun ledgerNewest(accountId: Long, limit: Int): List<LedgerLineRow>

    @Query(
        """
        SELECT c.id, c.parent_id AS parentId, p.name AS parentName, c.name, c.color FROM category c LEFT JOIN category p ON p.id = c.parent_id
        ORDER BY COALESCE(p.name, c.name) COLLATE NOCASE, p.name IS NOT NULL, c.name COLLATE NOCASE
        """,
    )
    fun categories(): Flow<List<NamedChoiceRow>>

    @Query(
        """
        SELECT c.id, c.parent_id AS parentId, p.name AS parentName, c.name, NULL AS color FROM project c LEFT JOIN project p ON p.id = c.parent_id
        ORDER BY COALESCE(p.name, c.name) COLLATE NOCASE, p.name IS NOT NULL, c.name COLLATE NOCASE
        """,
    )
    fun projects(): Flow<List<NamedChoiceRow>>

    /** Every payee, the most recently used first. */
    @Query("SELECT payee FROM txn WHERE payee IS NOT NULL AND payee <> '' GROUP BY payee ORDER BY MAX(date) DESC, MAX(id) DESC")
    fun payees(): Flow<List<String>>

    /** Every memo, on transactions and split lines alike, the most recently used first. */
    @Query(
        """
        SELECT memo FROM (
            SELECT t.memo AS memo, t.date AS date, t.id AS id FROM txn t
            UNION ALL
            SELECT s.memo, t.date, t.id FROM split s JOIN txn t ON t.id = s.txn_id
        )
        WHERE memo IS NOT NULL AND memo <> ''
        GROUP BY memo ORDER BY MAX(date) DESC, MAX(id) DESC
        """,
    )
    fun memos(): Flow<List<String>>

    /**
     * The category this payee has had more than three times, if any, and the most used if several have. Rows with
     * splits and transfers have no category of their own, so they do not count.
     */
    @Query(
        """
        SELECT category_id FROM txn WHERE payee = :payee AND category_id IS NOT NULL
        GROUP BY category_id HAVING COUNT(*) > 3 ORDER BY COUNT(*) DESC, MAX(date) DESC LIMIT 1
        """,
    )
    suspend fun usualCategory(payee: String): Long?

    /**
     * The category a memo usually has, on split lines and whole transactions alike, by the same rule as a payee's: more
     * than three uses, the most used first, then the most recent.
     */
    @Query(
        """
        SELECT category_id FROM (
            SELECT s.category_id AS category_id, t.date AS date FROM split s JOIN txn t ON t.id = s.txn_id
            WHERE s.memo = :memo AND s.category_id IS NOT NULL
            UNION ALL
            SELECT category_id, date FROM txn WHERE memo = :memo AND category_id IS NOT NULL
        )
        GROUP BY category_id HAVING COUNT(*) > 3 ORDER BY COUNT(*) DESC, MAX(date) DESC LIMIT 1
        """,
    )
    suspend fun usualCategoryForMemo(memo: String): Long?

    /**
     * Every transaction, each followed by its split lines in order, newest first. The caller
     * filters, because SQLite's LIKE folds case for ASCII letters only.
     */
    @Query(
        """
        WITH counts AS (
            -- Each transaction's number of lines and its first line, counted once rather than once per row.
            SELECT txn_id, COUNT(*) AS n, MIN(id) AS firstId FROM split GROUP BY txn_id
        ), entries AS (
            SELECT t.id AS txnId, 0 AS splitId, t.amount_minor AS amountMinor, t.memo AS memo, NULL AS txnMemo,
                t.category_id AS categoryId, t.project_id AS projectId, IFNULL(k.n, 0) AS splitCount, k.firstId AS firstSplit
            FROM txn t LEFT JOIN counts k ON k.txn_id = t.id
            UNION ALL
            SELECT s.txn_id, s.id, s.amount_minor, s.memo, t.memo, s.category_id, s.project_id, 0, NULL
            FROM split s JOIN txn t ON t.id = s.txn_id
        )
        SELECT e.txnId, e.splitId, t.account_id AS accountId, a.name AS accountName, a.currency_code AS currencyCode,
            cur.exponent AS exponent, t.date AS date, e.amountMinor, t.status AS status, t.payee AS payee, e.memo, e.txnMemo,
            e.categoryId AS categoryId,
            CASE WHEN c.id IS NOT NULL THEN IFNULL(cp.name || ':', '') || c.name END AS categoryName,
            c.color AS categoryColor,
            CASE WHEN p.id IS NOT NULL THEN IFNULL(pp.name || ':', '') || p.name END AS projectName,
            e.splitCount,
            CASE WHEN c1.id IS NOT NULL THEN IFNULL(c1p.name || ':', '') || c1.name END AS oneLineCategoryName,
            c1.color AS oneLineCategoryColor,
            ob.name AS oneLineTargetName,
            x.target_account_id AS targetAccountId, b.name AS targetAccountName, b.currency_code AS targetCurrencyCode,
            bc.exponent AS targetExponent, x.target_amount_minor AS targetAmountMinor, x.status AS targetStatus
        FROM entries e JOIN txn t ON t.id = e.txnId
            JOIN account a ON a.id = t.account_id JOIN currency cur ON cur.code = a.currency_code
            LEFT JOIN category c ON c.id = e.categoryId LEFT JOIN category cp ON cp.id = c.parent_id
            LEFT JOIN project p ON p.id = e.projectId LEFT JOIN project pp ON pp.id = p.parent_id
            -- A split of one line shows as that line: its category, or the account its transfer goes to.
            LEFT JOIN split s1 ON s1.id = e.firstSplit AND e.splitCount = 1
            LEFT JOIN category c1 ON c1.id = s1.category_id LEFT JOIN category c1p ON c1p.id = c1.parent_id
            LEFT JOIN transfer ox ON ox.split_id = s1.id LEFT JOIN account ob ON ob.id = ox.target_account_id
            LEFT JOIN transfer x ON x.txn_id = e.txnId AND x.split_id IS NULLIF(e.splitId, 0)
            LEFT JOIN account b ON b.id = x.target_account_id LEFT JOIN currency bc ON bc.code = b.currency_code
        ORDER BY t.date DESC, t.id DESC, e.splitId
        """,
    )
    fun searchRows(): Flow<List<SearchRow>>

    @Query("SELECT COUNT(*) FROM txn")
    suspend fun transactionCount(): Long
}
