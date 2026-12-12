package app.helsing85.finance.core.data

import kotlinx.coroutines.flow.onStart
import app.helsing85.finance.core.model.TransactionStatus
import app.helsing85.finance.core.database.AccountOverviewRow
import app.helsing85.finance.core.database.GroupMemberRow
import app.helsing85.finance.core.database.GroupRow
import app.helsing85.finance.core.database.LedgerLineRow
import app.helsing85.finance.core.database.NamedChoiceRow
import app.helsing85.finance.core.database.SearchRow
import app.helsing85.finance.core.database.SplitEntity
import app.helsing85.finance.core.database.TalarekDatabase
import app.helsing85.finance.core.database.TransferEntity
import app.helsing85.finance.core.database.TxnEntity
import app.helsing85.finance.core.domain.TransactionViolation
import app.helsing85.finance.core.model.AccountId
import app.helsing85.finance.core.model.CategoryId
import app.helsing85.finance.core.model.Currency
import app.helsing85.finance.core.model.CurrencyCode
import app.helsing85.finance.core.domain.report.DatedRate
import app.helsing85.finance.core.domain.report.RateTable
import app.helsing85.finance.core.model.ProjectId
import app.helsing85.finance.core.model.Split
import app.helsing85.finance.core.model.SplitId
import app.helsing85.finance.core.model.Transaction
import app.helsing85.finance.core.model.TransactionId
import app.helsing85.finance.core.model.TransferLeg
import androidx.room3.withWriteTransaction
import java.time.LocalDate
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest

data class AccountsOverview(
    val accounts: List<AccountOverviewRow>,
    val groups: List<GroupRow>,
    val members: List<GroupMemberRow>,
    /** For converting balances into one currency. */
    val rates: RateTable = RateTable(emptyList()),
    val currencies: Map<CurrencyCode, Currency> = emptyMap(),
)

/** What a person can choose from while editing a transaction. */
data class EditorChoices(
    val accounts: List<AccountOverviewRow>,
    val categories: List<NamedChoiceRow>,
    val projects: List<NamedChoiceRow>,
    val payees: List<String>,
    val memos: List<String>,
)

sealed interface SaveResult {
    data class Saved(val id: TransactionId) : SaveResult

    /** Nothing was written. */
    data class Refused(val violations: Set<TransactionViolation>) : SaveResult
}

/** What the screens read and write. Every flow survives the database being replaced, and then shows the new data. */
@OptIn(ExperimentalCoroutinesApi::class)
class LedgerRepository(private val holder: DatabaseHolder, private val shared: SharedFlows = SharedFlows(null)) {
    private fun <T> query(block: (TalarekDatabase) -> Flow<T>): Flow<T> =
        holder.database.filterNotNull().flatMapLatest(block)

    fun overview(asOf: LocalDate): Flow<AccountsOverview> = shared.share("overview" to asOf) { overviewOf(asOf) }

    private fun overviewOf(asOf: LocalDate): Flow<AccountsOverview> = query { db ->
        val dao = db.overviewDao()
        combine(dao.accounts(asOf), dao.groups(), dao.groupMembers(), dao.rates(), dao.currencies()) { accounts, groups, members, rates, currencies ->
            AccountsOverview(
                accounts,
                groups,
                members,
                RateTable(rates.map { DatedRate(it.date, CurrencyCode(it.fromCode), CurrencyCode(it.toCode), it.rate) }),
                currencies.associate { CurrencyCode(it.code) to Currency(CurrencyCode(it.code), it.exponent) },
            )
        }
    }

    fun ledger(accountId: Long): Flow<List<LedgerLineRow>> = query { it.overviewDao().ledger(accountId) }

    /**
     * An account's list as its screen shows it: the newest lines first, enough to fill a screen, and then every line.
     * Shared, so that opening the account again shows its last list at once.
     */
    fun ledgerForScreen(accountId: Long): Flow<List<LedgerLineRow>> = shared.share("ledger" to accountId) {
        query { db ->
            val dao = db.overviewDao()
            dao.ledger(accountId).onStart { emit(dao.ledgerNewest(accountId, FIRST_SCREEN_LINES)) }
        }
    }

    fun searchRows(): Flow<List<SearchRow>> = query { it.overviewDao().searchRows() }

    /** The categories alone, for screens that need their names and colors but not the rest of the editor's choices. */
    fun categories(): Flow<List<app.helsing85.finance.core.database.NamedChoiceRow>> =
        shared.share("categories") { query { it.overviewDao().categories() } }

    /** The projects alone, with their parents' names. */
    fun projects(): Flow<List<app.helsing85.finance.core.database.NamedChoiceRow>> =
        shared.share("projects") { query { it.overviewDao().projects() } }

    fun editorChoices(asOf: LocalDate): Flow<EditorChoices> = query { db ->
        val dao = db.overviewDao()
        combine(dao.accounts(asOf), dao.categories(), dao.projects(), dao.payees(), dao.memos(), ::EditorChoices)
    }

    suspend fun usualCategory(payee: String): CategoryId? = holder.withDatabase { db ->
        db.overviewDao().usualCategory(payee)?.let(::CategoryId)
    }

    suspend fun usualCategoryForMemo(memo: String): CategoryId? = holder.withDatabase { db ->
        db.overviewDao().usualCategoryForMemo(memo)?.let(::CategoryId)
    }

    suspend fun transaction(id: TransactionId): Transaction? = holder.withDatabase { db ->
        val dao = db.ledgerDao()
        val row = dao.txn(id.value) ?: return@withDatabase null
        val legs = dao.transfersOf(id.value)
        row.toModel(
            splits = dao.splitsOf(id.value).map { split -> split.toModel(legs.firstOrNull { it.splitId == split.id }) },
            leg = legs.firstOrNull { it.splitId == null },
        )
    }

    /**
     * Writes [transaction], all of it or nothing, unless it breaks a rule. [TransactionId.NEW] adds a row; any other id
     * replaces that row with its splits and transfers. Nothing refers to split ids from outside, so they may change.
     */
    suspend fun save(transaction: Transaction): SaveResult = holder.withDatabase { db ->
        db.withWriteTransaction { db.writeTransaction(transaction) }
    }

    /** Deletes the transaction with its splits and both sides of its transfers. */
    suspend fun deleteTransaction(id: TransactionId): Unit = holder.withDatabase { db ->
        db.ledgerDao().deleteTxn(id.value)
    }

    /**
     * Sets the status of lines of one account's list, all or none. A line sent from the account is its transaction's
     * status; a line received from a transfer is that transfer's receiving side, so the other account keeps its own.
     */
    suspend fun setStatuses(changes: Collection<StatusChange>): Unit = holder.withDatabase { db ->
        db.withWriteTransaction {
            val dao = db.ledgerDao()
            changes.forEach { change ->
                if (change.line.isIncoming) dao.setTransferStatus(change.line.transferId, change.status)
                else dao.setTxnStatus(change.line.txnId, change.status)
            }
        }
    }

    /** Deletes them all or, if anything fails, none. Each takes its splits and transfers with it. */
    suspend fun deleteTransactions(ids: Collection<TransactionId>): Unit = holder.withDatabase { db ->
        db.withWriteTransaction { ids.forEach { db.ledgerDao().deleteTxn(it.value) } }
    }
}

private fun TxnEntity.toModel(splits: List<Split>, leg: TransferEntity?) = Transaction(
    id = TransactionId(id),
    date = date,
    accountId = AccountId(accountId),
    categoryId = categoryId?.let(::CategoryId),
    projectId = projectId?.let(::ProjectId),
    payee = payee,
    amountMinor = amountMinor,
    memo = memo,
    status = status,
    splits = splits,
    transfer = leg?.toModel(),
)

private fun SplitEntity.toModel(leg: TransferEntity?) = Split(
    id = SplitId(id),
    categoryId = categoryId?.let(::CategoryId),
    projectId = projectId?.let(::ProjectId),
    amountMinor = amountMinor,
    memo = memo,
    transfer = leg?.toModel(),
)

private fun TransferEntity.toModel() = TransferLeg(AccountId(targetAccountId), targetAmountMinor, status)

/** One line of an account's list, as [LedgerLineRow] names it. */
data class LedgerKey(val txnId: Long, val isIncoming: Boolean, val transferId: Long)

data class StatusChange(val line: LedgerKey, val status: TransactionStatus)

/** More lines than a tall phone shows at once, so the first screen is never short. */
private const val FIRST_SCREEN_LINES = 40
