package app.helsing85.finance.feature.accounts

import app.helsing85.finance.core.data.AccountsOverview
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.helsing85.finance.core.data.CatalogRepository
import app.helsing85.finance.core.data.CatalogResult
import app.helsing85.finance.core.data.HierarchyKind
import app.helsing85.finance.core.data.LedgerRepository
import app.helsing85.finance.core.designsystem.Choice
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@HiltViewModel(assistedFactory = CatalogViewModel.Factory::class)
class CatalogViewModel @AssistedInject constructor(
    private val catalog: CatalogRepository,
    ledger: LedgerRepository,
    @Assisted private val kind: CatalogKind,
) : ViewModel() {
    private val draft = MutableStateFlow<CatalogDraft?>(null)

    private val content: Flow<Pair<List<CatalogRow>, List<Choice>>> = when (kind) {
        CatalogKind.GROUPS -> ledger.overview(LocalDate.now()).map { overview ->
            groupRows(overview) to overview.accounts.map { Choice(it.id, it.name) }
        }
        CatalogKind.CATEGORIES -> catalog.hierarchy(HierarchyKind.CATEGORY).map { inTreeOrder(it) to emptyList() }
        CatalogKind.PROJECTS -> catalog.hierarchy(HierarchyKind.PROJECT).map { inTreeOrder(it) to emptyList() }
    }

    val state: StateFlow<CatalogUiState> = combine(content, draft) { (rows, accounts), draft ->
        CatalogUiState(kind, rows, accounts, draft)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CatalogUiState(kind))

    fun add() {
        val next = state.value.rows.maxOfOrNull { it.position + 1 } ?: 0
        draft.value = CatalogDraft(positionText = next.toString())
    }

    fun open(row: CatalogRow) {
        draft.value = CatalogDraft(row.id, row.name, row.parentId, row.position.toString(), row.accountIds, row.color)
    }

    fun change(transform: (CatalogDraft) -> CatalogDraft) = draft.update { it?.let(transform)?.copy(problem = null, saveFailed = false) }

    fun dismiss() {
        draft.value = null
    }

    fun save() {
        val current = draft.value ?: return
        val position = if (kind == CatalogKind.GROUPS) current.positionText.trim().ifEmpty { "0" }.toIntOrNull() else 0
        if (position == null) {
            draft.update { it?.copy(positionBad = true) }
            return
        }
        report {
            when (kind) {
                CatalogKind.GROUPS -> catalog.saveGroup(current.id, current.name, position, current.accountIds)
                CatalogKind.CATEGORIES -> catalog.saveHierarchyItem(HierarchyKind.CATEGORY, current.id, current.name, current.parentId, current.color)
                CatalogKind.PROJECTS -> catalog.saveHierarchyItem(HierarchyKind.PROJECT, current.id, current.name, current.parentId)
            }
        }
    }

    fun delete() {
        val id = draft.value?.id ?: return
        report {
            when (kind) {
                CatalogKind.GROUPS -> catalog.deleteGroup(id)
                CatalogKind.CATEGORIES -> catalog.deleteHierarchyItem(HierarchyKind.CATEGORY, id)
                CatalogKind.PROJECTS -> catalog.deleteHierarchyItem(HierarchyKind.PROJECT, id)
            }
        }
    }

    /** Groups only: one place up ([by] -1) or down (+1), from the row's arrows. */
    fun move(row: CatalogRow, by: Int) = report { catalog.moveGroup(row.id, by) }

    /** Groups only: from the row's bin, after its question. */
    fun deleteRow(row: CatalogRow) = report { catalog.deleteGroup(row.id) }

    private fun report(action: suspend () -> CatalogResult) {
        viewModelScope.launch {
            val result = try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            when (result) {
                is CatalogResult.Done -> draft.value = null
                is CatalogResult.Refused -> draft.update { it?.copy(problem = result.problem, positionBad = false, saveFailed = false) }
                null -> draft.update { it?.copy(saveFailed = true) }
            }
        }
    }

    @AssistedFactory
    interface Factory {
        fun create(kind: CatalogKind): CatalogViewModel
    }
}

private fun groupRows(overview: AccountsOverview): List<CatalogRow> {
    val members = overview.members.groupBy({ it.groupId }, { it.accountId })
    return overview.groups.map { CatalogRow(it.id, it.name, position = it.position, accountIds = members[it.id].orEmpty().toSet()) }
}
