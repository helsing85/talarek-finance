package app.helsing85.finance.feature.transactions

import kotlinx.coroutines.flow.onEach
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.helsing85.finance.core.data.LedgerRepository
import app.helsing85.finance.core.data.ScheduleRepository
import app.helsing85.finance.core.database.NamedChoiceRow
import app.helsing85.finance.core.domain.schedule.AccountRepetition
import app.helsing85.finance.core.domain.schedule.repetitionsIn
import app.helsing85.finance.core.model.AccountId
import app.helsing85.finance.core.model.ScheduleId
import app.helsing85.finance.core.platform.ScheduleSettings
import app.helsing85.finance.core.database.LedgerLineRow
import app.helsing85.finance.core.model.TransactionId
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.LocalDate
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@HiltViewModel(assistedFactory = TransactionsViewModel.Factory::class)
class TransactionsViewModel @AssistedInject constructor(
    private val repository: LedgerRepository,
    private val schedules: ScheduleRepository,
    private val scheduleSettings: ScheduleSettings,
    private val displaySettings: app.helsing85.finance.core.platform.DisplaySettings,
    @Assisted private val accountId: Long,
) : ViewModel() {
    /** Each account keeps the filter it was last left on, also after a restart. */
    val filter: StateFlow<LineFilter> = displaySettings.accountFilter(accountId)
        .map { name -> LineFilter.entries.firstOrNull { it.name == name } ?: LineFilter.ALL }
        .stateIn(viewModelScope, SharingStarted.Eagerly, LineFilter.ALL)

    fun setFilter(filter: LineFilter) {
        viewModelScope.launch { displaySettings.setAccountFilter(accountId, filter.name) }
    }

    val state: StateFlow<TransactionsUiState> = combine(
        repository.overview(LocalDate.now()),
        repository.ledgerForScreen(accountId),
        schedules.schedules(),
        scheduleSettings.accountLists,
        // Only the categories and projects: the editor's payees and memos would be read again after every save, for nothing.
        combine(repository.categories(), repository.projects()) { categories, projects -> categories to projects },
    ) { overview, ledger, scheduleList, lists, (categories, projects) ->
        val account = overview.accounts.firstOrNull { it.id == accountId }
        if (account == null) {
            TransactionsUiState.Loading("")
        } else {
            val scheduled = if (!lists.show) {
                emptyList()
            } else {
                withBalances(
                    scheduledLines(
                        repetitionsIn(scheduleList, AccountId(accountId), LocalDate.now().plusDays(lists.daysAhead.toLong()), schedules.weekStart),
                        accountNames = overview.accounts.associate { it.id to it.name },
                        categories = categories.associateBy { it.id },
                        projects = projects.associateBy { it.id },
                    ),
                    // The ledger's newest line holds the balance after every stored transaction.
                    start = ledger.firstOrNull()?.balanceMinor ?: 0L,
                    // Newest first, as the transactions below them, so the dates run on down the whole list.
                ).asReversed()
            }
            TransactionsUiState.Ready(
                account.name, account.currencyCode, account.exponent, account.balanceMinor, ledger.map(::toLine), scheduled, lists.show,
            )
        }
    }.onEach { state ->
        // How long an account's list took to show, for finding slowness: a time and a count, no data.
        if (state is TransactionsUiState.Ready && !timed) {
            timed = true
            android.util.Log.i("TalarekSpeed", "account list: ${state.lines.size} lines shown in ${(System.nanoTime() - created) / 1_000_000} ms")
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TransactionsUiState.Loading(""))

    private val created = System.nanoTime()
    private var timed = false

    private val _skipping = MutableStateFlow<ScheduledLine?>(null)

    /** The coming repetition waiting for a yes or no before it is skipped. */
    val skipping: StateFlow<ScheduledLine?> = _skipping.asStateFlow()

    fun setShowScheduled(show: Boolean) {
        viewModelScope.launch { scheduleSettings.setShowOnAccountLists(show) }
    }

    fun askToSkip(line: ScheduledLine) {
        _skipping.value = line
    }

    fun cancelSkip() {
        _skipping.value = null
    }

    /** Moves the schedule on without a transaction; nothing happens if it was entered or skipped meanwhile. */
    fun confirmSkip() {
        val line = _skipping.value ?: return
        _skipping.value = null
        viewModelScope.launch { schedules.skip(ScheduleId(line.scheduleId), line.occurrence) }
    }

    private val _deleting = MutableStateFlow<DeleteQuestion?>(null)

    /** The row waiting for a yes or no before it is deleted. */
    val deleting: StateFlow<DeleteQuestion?> = _deleting.asStateFlow()

    /** Looks the transaction up first, because a row shows only this account's side of what would go. */
    fun askToDelete(line: TransactionLine) {
        viewModelScope.launch {
            val transaction = repository.transaction(TransactionId(line.txnId)) ?: return@launch
            val elsewhere = transaction.accountId.value != accountId && transaction.splits.isNotEmpty()
            _deleting.value = DeleteQuestion(
                line = line,
                isTransfer = transaction.transfer != null || transaction.splits.any { it.transfer != null },
                splitAccount = if (elsewhere) {
                    repository.overview(LocalDate.now()).first().accounts.firstOrNull { it.id == transaction.accountId.value }?.name
                } else {
                    null
                },
                splitLines = transaction.splits.size,
            )
        }
    }

    fun cancelDelete() {
        _deleting.value = null
        _deletingMany.value = null
    }

    fun confirmDelete() {
        val question = _deleting.value ?: return
        _deleting.value = null
        viewModelScope.launch {
            repository.deleteTransaction(TransactionId(question.line.txnId))
            stopSelecting()
        }
    }

    private val _marked = MutableStateFlow<Set<Long>?>(null)

    /** The transactions marked, by id, or null when not selecting. A split or transfer may show as several lines. */
    val marked: StateFlow<Set<Long>?> = _marked.asStateFlow()

    private val _deletingMany = MutableStateFlow<ManyDeleteQuestion?>(null)

    /** Several marked transactions waiting for a yes or no. */
    val deletingMany: StateFlow<ManyDeleteQuestion?> = _deletingMany.asStateFlow()

    fun startSelecting(txnId: Long?) {
        _marked.value = setOfNotNull(txnId)
    }

    fun toggle(txnId: Long) = _marked.update { set -> set?.let { if (txnId in it) it - txnId else it + txnId } }

    fun toggleAll(txnIds: Collection<Long>) = _marked.update { set -> set?.let { toggledAll(it, txnIds) } }

    fun stopSelecting() {
        _marked.value = null
    }

    /** One marked transaction gets the full question about that row; several get a count. */
    fun askToDeleteMarked(lines: List<TransactionLine>) {
        val ids = _marked.value.orEmpty().intersect(lines.map { it.txnId }.toSet())
        when (ids.size) {
            0 -> Unit
            1 -> askToDelete(lines.first { it.txnId == ids.single() })
            else -> _deletingMany.value = ManyDeleteQuestion(
                ids,
                transfers = lines.filter { it.txnId in ids && (it.kind is LineKind.TransferTo || it.kind is LineKind.TransferFrom) }
                    .map { it.txnId }.distinct().size,
            )
        }
    }

    fun confirmDeleteMany() {
        val question = _deletingMany.value ?: return
        _deletingMany.value = null
        viewModelScope.launch {
            repository.deleteTransactions(question.txnIds.map(::TransactionId))
            stopSelecting()
        }
    }

    @AssistedFactory
    interface Factory {
        fun create(accountId: Long): TransactionsViewModel
    }
}

/** [transfers] counts the transfers among them, which also leave other accounts. */
data class ManyDeleteQuestion(
    val txnIds: Set<Long>,
    val transfers: Int,
    /** Lines of a split were chosen, as search can, and each takes its whole transaction. */
    val splitLines: Boolean = false,
)

/** [marked] with all of [ids] added, or, if they are all there already, with them taken away. */
internal fun toggledAll(marked: Set<Long>, ids: Collection<Long>): Set<Long> =
    if (marked.containsAll(ids)) marked - ids.toSet() else marked + ids

/** [splitAccount] names the other account when this row is only one line of a split kept there. */
data class DeleteQuestion(val line: TransactionLine, val isTransfer: Boolean, val splitAccount: String? = null, val splitLines: Int = 0)

/** The sign tells the direction, because a transaction may also pull money in from another account. */
private fun transferKind(account: String, arriving: Boolean) =
    if (arriving) LineKind.TransferFrom(account) else LineKind.TransferTo(account)

internal fun toLine(row: LedgerLineRow): TransactionLine {
    val kind = when {
        row.isIncoming -> transferKind(row.otherAccountName.orEmpty(), arriving = row.amountMinor >= 0)
        row.otherAccountName != null -> transferKind(row.otherAccountName!!, arriving = row.amountMinor > 0)
        row.splitCount > 1 -> LineKind.Split(row.splitCount)
        row.categoryName != null -> LineKind.Category(listOfNotNull(row.categoryParentName, row.categoryName).joinToString(": "), row.categoryColor)
        else -> LineKind.Uncategorized
    }
    return TransactionLine(
        key = "${row.txnId} ${row.transferId}",
        txnId = row.txnId,
        date = row.date,
        payee = row.payee?.takeIf { it.isNotEmpty() },
        memo = row.memo?.takeIf { it.isNotBlank() },
        kind = kind,
        status = row.status,
        amountMinor = row.amountMinor,
        balanceMinor = row.balanceMinor,
        project = row.projectName?.let { listOfNotNull(row.projectParentName, it).joinToString(": ") },
    )
}

/** How each coming repetition reads on the list, with the same words and dots as a stored transaction. */
internal fun scheduledLines(
    repetitions: List<AccountRepetition>,
    accountNames: Map<Long, String>,
    categories: Map<Long, NamedChoiceRow>,
    projects: Map<Long, NamedChoiceRow> = emptyMap(),
    today: LocalDate = LocalDate.now(),
): List<ScheduledLine> = repetitions.map { r ->
    val other = r.otherAccountId?.let { accountNames[it.value].orEmpty() }
    val category = r.categoryId?.let { categories[it.value] }
    val kind = when {
        other != null -> if (r.amountMinor > 0 || (r.incoming && r.amountMinor == 0L)) LineKind.TransferFrom(other) else LineKind.TransferTo(other)
        r.splitLines > 1 -> LineKind.Split(r.splitLines)
        category != null -> LineKind.Category(listOfNotNull(category.parentName, category.name).joinToString(": "), category.color)
        else -> LineKind.Uncategorized
    }
    val t = r.schedule.template
    ScheduledLine(
        key = "s ${r.schedule.id.value} ${r.occurrence.repetition} ${r.incoming}",
        scheduleId = r.schedule.id.value,
        occurrence = r.occurrence,
        payee = t.payee?.takeIf { it.isNotBlank() },
        memo = t.memo?.takeIf { it.isNotBlank() },
        kind = kind,
        amountMinor = r.amountMinor,
        status = r.status,
        project = r.projectId?.let { projects[it.value] }?.let { listOfNotNull(it.parentName, it.name).joinToString(": ") },
        reminderDue = !r.incoming && r.schedule.reminderStart(r.occurrence)?.let { it <= today } == true,
    )
}
