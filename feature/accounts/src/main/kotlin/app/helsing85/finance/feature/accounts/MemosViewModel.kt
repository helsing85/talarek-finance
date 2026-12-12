package app.helsing85.finance.feature.accounts

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.helsing85.finance.core.data.CatalogRepository
import app.helsing85.finance.core.data.CatalogResult
import app.helsing85.finance.core.data.HierarchyKind
import app.helsing85.finance.core.database.MemoRow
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
class MemosViewModel @Inject constructor(
    private val catalog: CatalogRepository,
    private val displaySettings: DisplaySettings,
) : ViewModel() {
    // One text in two categories shows twice, but is the same text: only two texts or more make a merge.
    val list = EntryList({ it.key }, MemoRow::name, MemoRow::uses, ::filterMemos) { rows -> rows.map { it.name }.distinct().size > 1 }
    private val draft = MutableStateFlow<MemoDraft?>(null)
    private var all: List<MemoRow> = emptyList()

    val state: StateFlow<MemosUiState> = combine(
        catalog.memos(), catalog.hierarchy(HierarchyKind.CATEGORY), list.filter, draft,
        combine(list.selected, list.merging, combine(displaySettings.entriesByUse, displaySettings.entriesReversed, ::Pair), ::Triple),
    ) { memos, categories, filter, draft, (selected, merging, order) ->
        all = memos
        val (byUse, reversed) = order
        MemosUiState(list.state(memos, filter, selected, merging, byUse, reversed), categoryChoices(categories), draft)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MemosUiState())

    fun sortByUse(on: Boolean) {
        viewModelScope.launch { displaySettings.setEntriesByUse(on) }
    }

    fun reverse(on: Boolean) {
        viewModelScope.launch { displaySettings.setEntriesReversed(on) }
    }

    fun askToMerge() = list.askToMerge(all)

    fun mergeInto(name: String) {
        val rows = list.takeMerge() ?: return
        viewModelScope.launch { catalog.mergeMemos(rows, name) }
    }

    fun open(row: MemoRow) {
        draft.value = MemoDraft(row)
    }

    fun rename(name: String) = draft.update { it?.copy(name = name, problem = null, saveFailed = false) }

    fun recategorize(categoryId: Long?) = draft.update { it?.copy(categoryId = categoryId, problem = null, saveFailed = false) }

    fun dismiss() {
        draft.value = null
    }

    fun save() {
        val current = draft.value ?: return
        viewModelScope.launch {
            when (val result = catalogWrite { catalog.editMemo(current.old.name, current.old.categoryId, current.name, current.categoryId) }) {
                is CatalogResult.Done -> draft.value = null
                is CatalogResult.Refused -> draft.update { it?.copy(problem = result.problem) }
                null -> draft.update { it?.copy(saveFailed = true) }
            }
        }
    }
}
