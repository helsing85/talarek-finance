package app.helsing85.finance.feature.transactions

import app.helsing85.finance.core.model.TransactionId
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.filterNotNull
import androidx.compose.runtime.getValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.helsing85.finance.core.data.LedgerRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.update
import app.helsing85.finance.core.data.picking

@OptIn(FlowPreview::class)
@HiltViewModel(assistedFactory = SearchViewModel.Factory::class)
class SearchViewModel @AssistedInject constructor(
    private val repository: LedgerRepository,
    index: SearchIndex,
    private val holder: SearchOptionsHolder,
    displaySettings: app.helsing85.finance.core.platform.DisplaySettings,
    @Assisted accountId: Long?,
    @Assisted private val filter: SearchFilter?,
) : ViewModel() {
    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    private val account = repository.overview(LocalDate.now()).map { overview -> overview.accounts.firstOrNull { it.id == accountId } }

    /** The name of the one account being searched, if any. */
    val accountName: StateFlow<String?> = account.map { it?.name }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** The account filter is offered only when searching every account; a payee's or memo's list has no filters. */
    val withAccounts: Boolean = accountId == null && filter == null

    /** The advanced search's choices, shared by every search while the app runs. */
    val options: StateFlow<SearchOptions> = holder.options

    /** What the account filter offers, closed accounts included. */
    val accountPicking: StateFlow<app.helsing85.finance.core.model.AccountPicking> =
        combine(displaySettings.accountsByGroup, repository.overview(LocalDate.now())) { byGroup, overview -> overview.picking(byGroup) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), app.helsing85.finance.core.model.AccountPicking())

    // Loaded as soon as the screen opens, and prepared once, so that each query only compares text. Chosen accounts
    // give what each of them lists instead, prepared again only when the choice changes.
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val hits = when {
        accountId != null -> index.rows.map { rows -> hitsOf(rows, accountId) }
        !withAccounts -> index.allHits
        else -> holder.options.map { it.accounts }.distinctUntilChanged().flatMapLatest { chosen ->
            if (chosen.isEmpty()) index.allHits else index.rows.map { rows -> hitsOfAccounts(rows, chosen) }
        }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Null until the rows are loaded and a query has been answered. */
    val answer: StateFlow<SearchAnswer?> = combine(
        hits.filterNotNull(), _query.debounce(TYPING_PAUSE_MILLIS), holder.options.debounce(TYPING_PAUSE_MILLIS),
    ) { rows, query, options ->
        if (filter != null) {
            SearchAnswer(query, filtered(rows, filter), options)
        } else {
            val found = searchResults(rows, query, options, LocalDate.now(), withAccounts)
            SearchAnswer(query, found.orEmpty(), options, asked = found != null, totals = totalsOf(found.orEmpty()))
        }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun changeOptions(change: (SearchOptions) -> SearchOptions) {
        holder.options.update(change)
    }

    fun clearOptions() {
        holder.options.value = SearchOptions()
    }

    fun changeQuery(query: String) {
        _query.value = query
    }

    private val _selected = MutableStateFlow<Set<String>?>(null)
    val selected: StateFlow<Set<String>?> = _selected.asStateFlow()
    private val _deleting = MutableStateFlow<ManyDeleteQuestion?>(null)
    val deleting: StateFlow<ManyDeleteQuestion?> = _deleting.asStateFlow()

    fun startSelecting() {
        _selected.value = emptySet()
    }

    fun toggle(key: String) {
        _selected.value = _selected.value?.let { if (key in it) it - key else it + key }
    }

    /** Every result shown, or none if all are chosen already. */
    fun toggleAll() {
        val keys = answer.value?.hits.orEmpty().map { it.key }
        _selected.value = _selected.value?.let { toggledAllKeys(it, keys) }
    }

    fun stopSelecting() {
        _selected.value = null
    }

    /** Asks before deleting: whole transactions, a split line taking its whole transaction, as in the old app. */
    fun askToDelete() {
        val keys = _selected.value ?: return
        val chosen = answer.value?.hits.orEmpty().filter { it.key in keys }
        if (chosen.isEmpty()) return
        val transfers = chosen.filter { it.kind is LineKind.TransferTo || it.kind is LineKind.TransferFrom }.map { it.txnId }.distinct().size
        _deleting.value = ManyDeleteQuestion(chosen.map { it.txnId }.toSet(), transfers, splitLines = chosen.any { it.splitLine })
    }

    fun confirmDelete() {
        val question = _deleting.value ?: return
        _deleting.value = null
        _selected.value = null
        viewModelScope.launch { repository.deleteTransactions(question.txnIds.map(::TransactionId)) }
    }

    fun cancelDelete() {
        _deleting.value = null
    }

    @AssistedFactory
    interface Factory {
        fun create(accountId: Long?, filter: SearchFilter?): SearchViewModel
    }

    private companion object {
        const val TYPING_PAUSE_MILLIS = 200L
    }
}
