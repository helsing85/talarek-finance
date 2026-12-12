package app.helsing85.finance.feature.accounts

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.helsing85.finance.core.data.CatalogItem
import app.helsing85.finance.core.data.CatalogProblem
import app.helsing85.finance.core.database.MemoRow
import app.helsing85.finance.core.designsystem.Choice
import app.helsing85.finance.core.designsystem.ChoiceDialog
import app.helsing85.finance.core.designsystem.ColorDot
import app.helsing85.finance.core.designsystem.PickerField
import app.helsing85.finance.core.domain.foldForSearch

/** A memo with its category, as the list shows it and keys its rows. */
internal val MemoRow.key: String get() = "${categoryId ?: ""}\u0000$name"

/** The memo open for editing: its text and its rows' category, both changeable. */
@Immutable
data class MemoDraft(
    val old: MemoRow,
    val name: String = old.name,
    val categoryId: Long? = old.categoryId,
    val problem: CatalogProblem? = null,
    val saveFailed: Boolean = false,
)

@Immutable
data class MemosUiState(
    /** Memos whose text or category holds the filter, by text and then category, unless ordered by use; chosen by [key]. */
    val list: EntryListState<MemoRow> = EntryListState(),
    val categories: List<Choice> = emptyList(),
    val draft: MemoDraft? = null,
)

/** Memos whose text or category holds [filter], compared as searches compare, by text and then category. */
internal fun filterMemos(memos: List<MemoRow>, filter: String): List<MemoRow> {
    val folded = foldForSearch(filter.trim())
    return memos.filter { folded.isEmpty() || folded in foldForSearch(it.name) || folded in foldForSearch(it.categoryName.orEmpty()) }
        .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER, MemoRow::name).thenBy(String.CASE_INSENSITIVE_ORDER) { it.categoryName.orEmpty() })
}

/** Categories as the pickers show them: children under their parents, with full names for filtering. */
internal fun categoryChoices(items: List<CatalogItem>): List<Choice> {
    val names = items.associate { it.id to it.name }
    return items.map { item ->
        val parent = item.parentId?.let(names::get)
        Choice(item.id, if (parent != null) "$parent: ${item.name}" else item.name, item.parentId, item.name)
    }.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER, Choice::label))
}

@Composable
fun MemosRoute(onBack: () -> Unit, onShow: (MemoRow) -> Unit = {}, viewModel: MemosViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val list = viewModel.list
    BackHandler(enabled = state.list.selected != null, onBack = list::stop)
    MemosScreen(
        state,
        EntryListActions(
            onBack, list::filter, list::start, list::toggle, list::stop, viewModel::askToMerge, viewModel::mergeInto, list::cancelMerge,
            viewModel::sortByUse, viewModel::reverse,
        ),
        MemoActions(viewModel::open, viewModel::rename, viewModel::recategorize, viewModel::save, viewModel::dismiss, onShow),
    )
}

/** What only the memos list does: edit a memo's text and category, and open its transactions. */
class MemoActions(
    val onOpen: (MemoRow) -> Unit = {},
    val onRename: (String) -> Unit = {},
    val onCategory: (Long?) -> Unit = {},
    val onSave: () -> Unit = {},
    val onDismiss: () -> Unit = {},
    /** Opens a memo's transactions. */
    val onShow: (MemoRow) -> Unit = {},
)

/**
 * Every memo with the category of its rows, to tidy both: a memo on rows of two categories shows twice. A whole
 * split transaction's own memo, and a transfer's, show without a category.
 */
@Composable
fun MemosScreen(state: MemosUiState, actions: EntryListActions = EntryListActions(), memo: MemoActions = MemoActions()) {
    EntryListScreen(
        title = stringResource(R.string.memos_title),
        filterHint = stringResource(R.string.memos_filter),
        state = state.list,
        actions = actions,
        key = { it.key },
        name = MemoRow::name,
        uses = MemoRow::uses,
        // One text in two categories is one name to keep, with the uses of both.
        mergeNames = { rows -> rows.groupBy { it.name }.map { (name, same) -> name to same.sumOf { it.uses } }.sortedByDescending { it.second } },
        onShow = memo.onShow,
    ) { row, chosen, onClick, onLongClick ->
        EntryRow(chosen, onClick, onLongClick, row.uses, row.name, { memo.onOpen(row) }, PaddingValues(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), 40.dp) {
            Column(Modifier.weight(1f)) {
                Text(row.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    row.categoryColor?.let { ColorDot(it, Modifier.padding(end = 6.dp), size = 10.dp) }
                    Text(
                        row.categoryName ?: stringResource(R.string.memos_no_category),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
    state.draft?.let { MemoDialog(it, state.categories, memo) }
}

@Composable
private fun MemoDialog(draft: MemoDraft, categories: List<Choice>, actions: MemoActions) {
    var picking by rememberSaveable { mutableStateOf(false) }
    val noCategory = stringResource(R.string.memos_no_category)
    AlertDialog(
        onDismissRequest = actions.onDismiss,
        title = { Text(stringResource(R.string.memos_edit)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = draft.name,
                    onValueChange = actions.onRename,
                    label = { Text(stringResource(R.string.memos_memo)) },
                    maxLines = 3,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.fillMaxWidth(),
                )
                PickerField(
                    stringResource(R.string.memos_category),
                    categories.firstOrNull { it.id == draft.categoryId }?.label ?: noCategory,
                    Modifier.fillMaxWidth(),
                ) { picking = true }
                Text(
                    pluralStringResource(R.plurals.memos_edit_hint, draft.old.uses, draft.old.uses),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (draft.problem != null) Text(problemText(draft.problem), color = MaterialTheme.colorScheme.error)
                if (draft.saveFailed) Text(stringResource(R.string.catalog_save_failed), color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = { TextButton(onClick = actions.onSave) { Text(stringResource(R.string.catalog_save)) } },
        dismissButton = { TextButton(onClick = actions.onDismiss) { Text(stringResource(R.string.catalog_cancel)) } },
    )
    if (picking) {
        ChoiceDialog(
            title = stringResource(R.string.memos_category),
            options = categories,
            noneLabel = noCategory,
            onPick = { actions.onCategory(it); picking = false },
            onDismiss = { picking = false },
            selected = draft.categoryId,
        )
    }
}
