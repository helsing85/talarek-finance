package app.helsing85.finance.core.database

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import androidx.room3.ForeignKey
import androidx.room3.ForeignKey.Companion.CASCADE
import androidx.room3.ForeignKey.Companion.RESTRICT
import androidx.room3.Index
import androidx.room3.PrimaryKey
import app.helsing85.finance.core.model.TransactionStatus
import java.math.BigDecimal
import java.time.LocalDate

/*
 * Every table is made STRICT when the database is created; see StrictTables.
 * Money columns end in _minor and hold integer minor units of the currency given by their account or budget.
 * Report and budget elements keep the old app's codes until phases 7 and 8 define their own meaning for them.
 */

@Entity(tableName = "currency")
data class CurrencyEntity(
    @PrimaryKey val code: String,
    val exponent: Int,
)

@Entity(
    tableName = "account",
    foreignKeys = [ForeignKey(CurrencyEntity::class, ["code"], ["currency_code"], onDelete = RESTRICT)],
    indices = [Index("name", unique = true), Index("currency_code")],
)
data class AccountEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val position: Int = 0,
    val closed: Boolean = false,
    val name: String,
    val type: String,
    @ColumnInfo(name = "currency_code") val currencyCode: String,
    val description: String? = null,
)

@Entity(tableName = "account_group", indices = [Index("name", unique = true)])
data class AccountGroupEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val position: Int = 0,
    val name: String,
)

@Entity(
    tableName = "account_group_member",
    foreignKeys = [
        ForeignKey(AccountGroupEntity::class, ["id"], ["group_id"], onDelete = CASCADE),
        ForeignKey(AccountEntity::class, ["id"], ["account_id"], onDelete = CASCADE),
    ],
    indices = [Index("account_id", "group_id", unique = true), Index("group_id")],
)
data class AccountGroupMemberEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "group_id") val groupId: Long,
    @ColumnInfo(name = "account_id") val accountId: Long,
)

/** SQLite does not treat NULL parents as equal, so the app must keep top-level names unique. Two levels at most. */
@Entity(
    tableName = "category",
    foreignKeys = [ForeignKey(CategoryEntity::class, ["id"], ["parent_id"], onDelete = RESTRICT)],
    indices = [Index("name", "parent_id", unique = true), Index("parent_id")],
)
data class CategoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "parent_id") val parentId: Long? = null,
    val name: String,
    val color: Int,
)

/** SQLite does not treat NULL parents as equal, so the app must keep top-level names unique. Two levels at most. */
@Entity(
    tableName = "project",
    foreignKeys = [ForeignKey(ProjectEntity::class, ["id"], ["parent_id"], onDelete = RESTRICT)],
    indices = [Index("name", "parent_id", unique = true), Index("parent_id")],
)
data class ProjectEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "parent_id") val parentId: Long? = null,
    val name: String,
)

@Entity(
    tableName = "txn",
    foreignKeys = [
        ForeignKey(AccountEntity::class, ["id"], ["account_id"], onDelete = RESTRICT),
        ForeignKey(CategoryEntity::class, ["id"], ["category_id"], onDelete = RESTRICT),
        ForeignKey(ProjectEntity::class, ["id"], ["project_id"], onDelete = RESTRICT),
    ],
    indices = [Index("date"), Index("account_id", "status"), Index("category_id"), Index("project_id")],
)
data class TxnEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val date: LocalDate,
    @ColumnInfo(name = "account_id") val accountId: Long,
    @ColumnInfo(name = "category_id") val categoryId: Long? = null,
    @ColumnInfo(name = "project_id") val projectId: Long? = null,
    val payee: String? = null,
    @ColumnInfo(name = "amount_minor") val amountMinor: Long,
    val memo: String? = null,
    val status: TransactionStatus,
)

@Entity(
    tableName = "split",
    foreignKeys = [
        ForeignKey(TxnEntity::class, ["id"], ["txn_id"], onDelete = CASCADE),
        ForeignKey(CategoryEntity::class, ["id"], ["category_id"], onDelete = RESTRICT),
        ForeignKey(ProjectEntity::class, ["id"], ["project_id"], onDelete = RESTRICT),
    ],
    indices = [Index("txn_id"), Index("category_id"), Index("project_id")],
)
data class SplitEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "txn_id") val txnId: Long,
    @ColumnInfo(name = "category_id") val categoryId: Long? = null,
    @ColumnInfo(name = "project_id") val projectId: Long? = null,
    @ColumnInfo(name = "amount_minor") val amountMinor: Long,
    val memo: String? = null,
)

/** The receiving side of a transfer; the sender is the transaction, or the split when [splitId] is set. */
@Entity(
    tableName = "transfer",
    foreignKeys = [
        ForeignKey(TxnEntity::class, ["id"], ["txn_id"], onDelete = CASCADE),
        ForeignKey(SplitEntity::class, ["id"], ["split_id"], onDelete = CASCADE),
        ForeignKey(AccountEntity::class, ["id"], ["target_account_id"], onDelete = RESTRICT),
    ],
    indices = [Index("txn_id", "split_id", unique = true), Index("split_id"), Index("target_account_id")],
)
data class TransferEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "txn_id") val txnId: Long,
    @ColumnInfo(name = "split_id") val splitId: Long? = null,
    @ColumnInfo(name = "target_account_id") val targetAccountId: Long,
    @ColumnInfo(name = "target_amount_minor") val targetAmountMinor: Long,
    val status: TransactionStatus,
)

/**
 * A scheduled transaction's template, kept apart from [TxnEntity] so that it can never count in a balance.
 * [pattern], [ends] and [skipped] keep the old app's text; `core:domain`'s `Recurrence` reads and writes it.
 */
@Entity(
    tableName = "schedule",
    foreignKeys = [
        ForeignKey(AccountEntity::class, ["id"], ["account_id"], onDelete = RESTRICT),
        ForeignKey(CategoryEntity::class, ["id"], ["category_id"], onDelete = RESTRICT),
        ForeignKey(ProjectEntity::class, ["id"], ["project_id"], onDelete = RESTRICT),
        ForeignKey(AccountEntity::class, ["id"], ["target_account_id"], onDelete = RESTRICT),
    ],
    indices = [Index("account_id"), Index("category_id"), Index("project_id"), Index("target_account_id")],
)
data class ScheduleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val date: LocalDate,
    @ColumnInfo(name = "account_id") val accountId: Long,
    @ColumnInfo(name = "category_id") val categoryId: Long? = null,
    @ColumnInfo(name = "project_id") val projectId: Long? = null,
    val payee: String? = null,
    @ColumnInfo(name = "amount_minor") val amountMinor: Long,
    val memo: String? = null,
    val status: TransactionStatus,
    @ColumnInfo(name = "target_account_id") val targetAccountId: Long? = null,
    @ColumnInfo(name = "target_amount_minor") val targetAmountMinor: Long? = null,
    @ColumnInfo(name = "target_status") val targetStatus: TransactionStatus? = null,
    val pattern: String,
    val ends: String? = null,
    val skipped: String? = null,
    @ColumnInfo(name = "notification_days") val notificationDays: Int? = null,
)

@Entity(
    tableName = "schedule_split",
    foreignKeys = [
        ForeignKey(ScheduleEntity::class, ["id"], ["schedule_id"], onDelete = CASCADE),
        ForeignKey(CategoryEntity::class, ["id"], ["category_id"], onDelete = RESTRICT),
        ForeignKey(ProjectEntity::class, ["id"], ["project_id"], onDelete = RESTRICT),
        ForeignKey(AccountEntity::class, ["id"], ["target_account_id"], onDelete = RESTRICT),
    ],
    indices = [Index("schedule_id"), Index("category_id"), Index("project_id"), Index("target_account_id")],
)
data class ScheduleSplitEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "schedule_id") val scheduleId: Long,
    @ColumnInfo(name = "category_id") val categoryId: Long? = null,
    @ColumnInfo(name = "project_id") val projectId: Long? = null,
    @ColumnInfo(name = "amount_minor") val amountMinor: Long,
    val memo: String? = null,
    @ColumnInfo(name = "target_account_id") val targetAccountId: Long? = null,
    @ColumnInfo(name = "target_amount_minor") val targetAmountMinor: Long? = null,
    @ColumnInfo(name = "target_status") val targetStatus: TransactionStatus? = null,
)

/** One unit of [fromCode] is worth [rate] units of [toCode], as an exact decimal. */
@Entity(
    tableName = "exchange_rate",
    foreignKeys = [
        ForeignKey(CurrencyEntity::class, ["code"], ["from_code"], onDelete = RESTRICT),
        ForeignKey(CurrencyEntity::class, ["code"], ["to_code"], onDelete = RESTRICT),
    ],
    indices = [Index("date", "from_code", "to_code", unique = true), Index("from_code"), Index("to_code")],
)
data class ExchangeRateEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val date: LocalDate,
    @ColumnInfo(name = "from_code") val fromCode: String,
    @ColumnInfo(name = "to_code") val toCode: String,
    val rate: BigDecimal,
)

@Entity(
    tableName = "budget",
    foreignKeys = [ForeignKey(CurrencyEntity::class, ["code"], ["currency_code"], onDelete = RESTRICT)],
    indices = [Index("name", unique = true), Index("currency_code")],
)
data class BudgetEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    @ColumnInfo(name = "currency_code") val currencyCode: String?,
    @ColumnInfo(name = "amount_minor") val amountMinor: Long,
    val date: LocalDate,
    val pattern: String,
    val ends: String? = null,
    val description: String? = null,
)

/** [elementId] refers to an account, category or project depending on [element], so it has no foreign key. */
@Entity(
    tableName = "budget_element",
    foreignKeys = [ForeignKey(BudgetEntity::class, ["id"], ["budget_id"], onDelete = CASCADE)],
    indices = [Index("element_id", "element", "budget_id", unique = true), Index("budget_id")],
)
data class BudgetElementEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "budget_id") val budgetId: Long,
    @ColumnInfo(name = "element_id") val elementId: Long,
    val element: String,
    @ColumnInfo(name = "include_sub_elements") val includeSubElements: Boolean = false,
)

@Entity(
    tableName = "report",
    foreignKeys = [ForeignKey(CurrencyEntity::class, ["code"], ["currency_code"], onDelete = RESTRICT)],
    // A name is unique within a report type, not across all saved reports (schema version 2).
    indices = [Index("name", "type", unique = true), Index("currency_code")],
)
data class ReportEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val type: String?,
    val period: String,
    val sign: String? = null,
    @ColumnInfo(name = "currency_code") val currencyCode: String? = null,
)

/** [elementId] refers to an account, category or project depending on [element], so it has no foreign key. */
@Entity(
    tableName = "report_id_element",
    foreignKeys = [ForeignKey(ReportEntity::class, ["id"], ["report_id"], onDelete = CASCADE)],
    indices = [Index("report_id")],
)
data class ReportIdElementEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "report_id") val reportId: Long,
    @ColumnInfo(name = "element_id") val elementId: Long,
    val element: String,
    @ColumnInfo(name = "include_sub_elements") val includeSubElements: Boolean = false,
)

@Entity(
    tableName = "report_text_element",
    foreignKeys = [ForeignKey(ReportEntity::class, ["id"], ["report_id"], onDelete = CASCADE)],
    indices = [Index("report_id")],
)
data class ReportTextElementEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "report_id") val reportId: Long,
    val text: String,
    val element: String,
)

/** One finished import, so that a source file can be identified later. */
@Entity(tableName = "import_log")
data class ImportLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "imported_at") val importedAt: String,
    @ColumnInfo(name = "source_name") val sourceName: String,
    @ColumnInfo(name = "source_size") val sourceSize: Long,
    @ColumnInfo(name = "source_sha256") val sourceSha256: String,
)
