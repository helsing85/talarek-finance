package app.helsing85.finance.feature.accounts

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.helsing85.finance.core.data.CatalogProblem
import app.helsing85.finance.core.database.PayeeRow
import app.helsing85.finance.core.domain.foldForSearch

/** The payee open for renaming. [merge] is the payee it would join, worked out as the name is typed. */
@Immutable
data class PayeeDraft(
    val old: String,
    val name: String = old,
    val merge: PayeeRow? = null,
    val problem: CatalogProblem? = null,
    val saveFailed: Boolean = false,
)

@Immutable
data class PayeesUiState(
    /** Payees in name order, ignoring case, unless ordered by use; chosen by name. */
    val list: EntryListState<PayeeRow> = EntryListState(),
    val draft: PayeeDraft? = null,
)

/** What only the payees list does: rename a payee, and open its transactions. */
class PayeeActions(
    val onOpen: (PayeeRow) -> Unit = {},
    val onRename: (String) -> Unit = {},
    val onSave: () -> Unit = {},
    val onDismiss: () -> Unit = {},
    /** Opens a payee's transactions. */
    val onShow: (PayeeRow) -> Unit = {},
)

/** Payees whose name holds [filter], compared as searches compare, in name order. */
internal fun filterPayees(payees: List<PayeeRow>, filter: String): List<PayeeRow> {
    val folded = foldForSearch(filter.trim())
    return payees.filter { folded.isEmpty() || folded in foldForSearch(it.name) }
        .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
}

@Composable
fun PayeesRoute(onBack: () -> Unit, onShow: (String) -> Unit = {}, viewModel: PayeesViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val list = viewModel.list
    BackHandler(enabled = state.list.selected != null, onBack = list::stop)
    PayeesScreen(
        state,
        EntryListActions(
            onBack, list::filter, list::start, list::toggle, list::stop, viewModel::askToMerge, viewModel::mergeInto, list::cancelMerge,
            viewModel::sortByUse, viewModel::reverse,
        ),
        PayeeActions(viewModel::open, viewModel::rename, viewModel::save, viewModel::dismiss) { onShow(it.name) },
    )
}

@Composable
fun PayeesScreen(state: PayeesUiState, actions: EntryListActions = EntryListActions(), payee: PayeeActions = PayeeActions()) {
    EntryListScreen(
        title = stringResource(R.string.payees_title),
        filterHint = stringResource(R.string.payees_filter),
        state = state.list,
        actions = actions,
        key = PayeeRow::name,
        name = PayeeRow::name,
        uses = PayeeRow::uses,
        mergeNames = { rows -> rows.map { it.name to it.uses } },
        onShow = payee.onShow,
    ) { row, chosen, onClick, onLongClick ->
        EntryRow(chosen, onClick, onLongClick, row.uses, row.name, { payee.onOpen(row) }, PaddingValues(start = 16.dp, end = 4.dp), 52.dp) {
            Text(row.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
    state.draft?.let { PayeeDialog(it, payee.onRename, payee.onSave, payee.onDismiss) }
}

@Composable
private fun PayeeDialog(draft: PayeeDraft, onRename: (String) -> Unit, onSave: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.payees_rename)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = draft.name,
                    onValueChange = onRename,
                    label = { Text(stringResource(R.string.catalog_name)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    stringResource(R.string.payees_rename_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                draft.merge?.let { target ->
                    Text(pluralStringResource(R.plurals.payees_merge_hint, target.uses, target.name, target.uses))
                }
                if (draft.problem != null) Text(problemText(draft.problem), color = MaterialTheme.colorScheme.error)
                if (draft.saveFailed) Text(stringResource(R.string.catalog_save_failed), color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            TextButton(onClick = onSave) {
                Text(stringResource(if (draft.merge != null) R.string.payees_merge else R.string.catalog_save))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.catalog_cancel)) } },
    )
}
