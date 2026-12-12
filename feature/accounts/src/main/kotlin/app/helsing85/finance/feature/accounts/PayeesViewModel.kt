package app.helsing85.finance.feature.accounts

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.helsing85.finance.core.data.CatalogRepository
import app.helsing85.finance.core.data.CatalogResult
import app.helsing85.finance.core.data.payeeMergeTarget
import app.helsing85.finance.core.database.PayeeRow
import app.helsing85.finance.core.platform.DisplaySettings
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@HiltViewModel
class PayeesViewModel @Inject constructor(
    private val catalog: CatalogRepository,
    private val displaySettings: DisplaySettings,
) : ViewModel() {
    val list = EntryList(PayeeRow::name, PayeeRow::name, PayeeRow::uses, ::filterPayees) { it.size > 1 }
    private val draft = MutableStateFlow<PayeeDraft?>(null)
    private var all: List<PayeeRow> = emptyList()

    val state: StateFlow<PayeesUiState> = combine(
        catalog.payees(), list.filter, draft, combine(list.selected, list.merging, ::Pair),
        combine(displaySettings.entriesByUse, displaySettings.entriesReversed, ::Pair),
    ) { payees, filter, draft, (selected, merging), (byUse, reversed) ->
        all = payees
        PayeesUiState(list.state(payees, filter, selected, merging, byUse, reversed), draft)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PayeesUiState())

    fun sortByUse(on: Boolean) {
        viewModelScope.launch { displaySettings.setEntriesByUse(on) }
    }

    fun reverse(on: Boolean) {
        viewModelScope.launch { displaySettings.setEntriesReversed(on) }
    }

    fun askToMerge() = list.askToMerge(all)

    fun mergeInto(name: String) {
        val rows = list.takeMerge() ?: return
        viewModelScope.launch { catalog.mergePayees(rows.map { it.name }, name) }
    }

    fun open(row: PayeeRow) {
        draft.value = PayeeDraft(row.name)
    }

    fun rename(name: String) = draft.update { it?.copy(name = name, merge = payeeMergeTarget(all, it.old, name), problem = null, saveFailed = false) }

    fun dismiss() {
        draft.value = null
    }

    fun save() {
        val current = draft.value ?: return
        viewModelScope.launch {
            when (val result = catalogWrite { catalog.renamePayee(current.old, current.name) }) {
                is CatalogResult.Done -> draft.value = null
                is CatalogResult.Refused -> draft.update { it?.copy(problem = result.problem) }
                null -> draft.update { it?.copy(saveFailed = true) }
            }
        }
    }
}
