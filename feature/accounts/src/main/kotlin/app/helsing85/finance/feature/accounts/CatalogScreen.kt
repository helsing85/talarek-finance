package app.helsing85.finance.feature.accounts

import app.helsing85.finance.core.designsystem.RoomForAddButton
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.ListItem
import androidx.compose.runtime.remember
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.Spacer
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.helsing85.finance.core.data.CATEGORY_PALETTE
import app.helsing85.finance.core.data.CatalogItem
import app.helsing85.finance.core.data.CatalogProblem
import app.helsing85.finance.core.designsystem.Choice
import app.helsing85.finance.core.designsystem.ChoiceDialog
import app.helsing85.finance.core.designsystem.ColorChoice
import app.helsing85.finance.core.designsystem.ColorDot
import app.helsing85.finance.core.designsystem.ExpandButton
import app.helsing85.finance.core.designsystem.PickerField
import kotlinx.coroutines.flow.map



/** One row of a list: a group, category or project. Children are placed after their parent and indented. */
@Immutable
data class CatalogRow(
    val id: Long,
    val name: String,
    val parentId: Long? = null,
    val position: Int = 0,
    val accountIds: Set<Long> = emptySet(),
    /** Categories only, as ARGB. */
    val color: Int? = null,
)

/** The row open for editing. A null [id] means a new one. */
@Immutable
data class CatalogDraft(
    val id: Long? = null,
    val name: String = "",
    val parentId: Long? = null,
    val positionText: String = "0",
    val accountIds: Set<Long> = emptySet(),
    /** Categories only. Null on a new one means the next color in turn. */
    val color: Int? = null,
    val problem: CatalogProblem? = null,
    val positionBad: Boolean = false,
    val saveFailed: Boolean = false,
)

@Immutable
data class CatalogUiState(
    val kind: CatalogKind,
    val rows: List<CatalogRow> = emptyList(),
    /** Groups only: the accounts that can belong to one. */
    val accounts: List<Choice> = emptyList(),
    val draft: CatalogDraft? = null,
)

/** Parents in name order, each followed by its children. A child whose parent is missing still shows. */
internal fun inTreeOrder(items: List<CatalogItem>): List<CatalogRow> {
    val byName = compareBy<CatalogItem, String>(String.CASE_INSENSITIVE_ORDER) { it.name }
    val ids = items.map { it.id }.toSet()
    val children = items.filter { it.parentId in ids }.groupBy { it.parentId }
    return items.filter { it.parentId !in ids }.sortedWith(byName).flatMap { parent ->
        listOf(parent) + children[parent.id].orEmpty().sortedWith(byName)
    }.map { CatalogRow(it.id, it.name, it.parentId, color = it.color) }
}

/** Top-level rows, and the children only of those in [open]. A child whose parent is missing still shows. */
internal fun visibleRows(rows: List<CatalogRow>, open: List<Long>): List<CatalogRow> {
    val ids = rows.map { it.id }.toSet()
    return rows.filter { it.parentId == null || it.parentId !in ids || it.parentId in open }
}

@Composable
fun CatalogRoute(kind: CatalogKind, onBack: () -> Unit) {
    val viewModel = hiltViewModel<CatalogViewModel, CatalogViewModel.Factory>(key = kind.name) { it.create(kind) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    CatalogScreen(
        state, onBack, viewModel::add, viewModel::open, viewModel::change, viewModel::save, viewModel::delete, viewModel::dismiss,
        onMove = viewModel::move, onDeleteRow = viewModel::deleteRow,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CatalogScreen(
    state: CatalogUiState,
    onBack: () -> Unit,
    onAdd: () -> Unit,
    onOpen: (CatalogRow) -> Unit,
    onChange: ((CatalogDraft) -> CatalogDraft) -> Unit,
    onSave: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
    /** Groups only: their order and their removal, as on the accounts list's tabs screen. */
    onMove: (CatalogRow, Int) -> Unit = { _, _ -> },
    onDeleteRow: (CatalogRow) -> Unit = {},
) {
    var open by rememberSaveable { mutableStateOf(listOf<Long>()) }
    var deleting by remember { mutableStateOf<CatalogRow?>(null) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(titleOf(state.kind))) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.catalog_back))
                    }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = onAdd) {
                Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.catalog_add))
            }
        },
    ) { padding ->
        if (state.rows.isEmpty()) {
            Column(
                Modifier.fillMaxSize().padding(padding),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) { Text(stringResource(R.string.catalog_empty)) }
        } else {
            val parents = state.rows.mapNotNull { it.parentId }.toSet()
            // Room below the last row, so that the add button never covers it.
            val layout = LocalLayoutDirection.current
            val listPadding = PaddingValues(
                start = padding.calculateStartPadding(layout),
                top = padding.calculateTopPadding(),
                end = padding.calculateEndPadding(layout),
                bottom = padding.calculateBottomPadding() + RoomForAddButton,
            )
            if (state.kind == CatalogKind.GROUPS) {
                GroupList(state, listPadding, onOpen, onMove) { deleting = it }
            } else LazyColumn(Modifier.fillMaxSize(), contentPadding = listPadding) {
                items(visibleRows(state.rows, open), key = { it.id }) { row ->
                    val isOpen = row.id in open
                    Row(
                        Modifier.fillMaxWidth()
                            .clickable { onOpen(row) }
                            .padding(start = if (row.parentId != null) 40.dp else 16.dp, end = 4.dp)
                            .heightIn(min = 52.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        row.color?.let { ColorDot(it, Modifier.padding(end = 16.dp)) }
                        Text(row.name, Modifier.weight(1f))
                        if (row.id in parents) {
                            ExpandButton(row.name, isOpen) { open = if (isOpen) open - row.id else open + row.id }
                        }
                    }
                    HorizontalDivider()
                }
            }
        }
    }
    state.draft?.let { CatalogDialog(state, it, onChange, onSave, onDelete, onDismiss) }
    deleting?.let { row ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            text = { Text(stringResource(R.string.catalog_group_delete_question, row.name)) },
            confirmButton = {
                TextButton({ onDeleteRow(row); deleting = null }) {
                    Text(stringResource(R.string.catalog_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton({ deleting = null }) { Text(stringResource(R.string.catalog_cancel)) } },
        )
    }
}

/**
 * Groups in their order, like the tabs screen: the name with the accounts in it, arrows to move it, and a bin. The
 * order is the accounts list's when it shows groups.
 */
@Composable
private fun GroupList(
    state: CatalogUiState,
    padding: PaddingValues,
    onOpen: (CatalogRow) -> Unit,
    onMove: (CatalogRow, Int) -> Unit,
    onDelete: (CatalogRow) -> Unit,
) {
    val accountNames = state.accounts.associate { it.id to it.label }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
        itemsIndexed(state.rows, key = { _, row -> row.id }) { index, row ->
            val names = state.accounts.filter { it.id in row.accountIds }.mapNotNull { accountNames[it.id] }
            ListItem(
                headlineContent = { Text(row.name) },
                supportingContent = {
                    Text(
                        names.joinToString(", ").ifEmpty { stringResource(R.string.catalog_group_no_accounts) },
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                trailingContent = {
                    Row {
                        IconButton(onClick = { onMove(row, -1) }, enabled = index > 0) {
                            Icon(Icons.Filled.ArrowUpward, contentDescription = stringResource(R.string.catalog_up))
                        }
                        IconButton(onClick = { onMove(row, 1) }, enabled = index < state.rows.size - 1) {
                            Icon(Icons.Filled.ArrowDownward, contentDescription = stringResource(R.string.catalog_down))
                        }
                        IconButton(onClick = { onDelete(row) }) {
                            Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.catalog_delete), tint = MaterialTheme.colorScheme.error)
                        }
                    }
                },
                modifier = Modifier.clickable { onOpen(row) },
            )
            HorizontalDivider()
        }
    }
}

private fun titleOf(kind: CatalogKind) = when (kind) {
    CatalogKind.GROUPS -> R.string.catalog_groups
    CatalogKind.CATEGORIES -> R.string.catalog_categories
    CatalogKind.PROJECTS -> R.string.catalog_projects
}

/** The dialog's title: what is being made or edited, as the budget and schedule editors say it. */
private fun dialogTitleOf(kind: CatalogKind, isNew: Boolean) = when (kind) {
    CatalogKind.GROUPS -> if (isNew) R.string.catalog_new_group else R.string.catalog_edit_group
    CatalogKind.CATEGORIES -> if (isNew) R.string.catalog_new_category else R.string.catalog_edit_category
    CatalogKind.PROJECTS -> if (isNew) R.string.catalog_new_project else R.string.catalog_edit_project
}

@Composable
private fun CatalogDialog(
    state: CatalogUiState,
    draft: CatalogDraft,
    onChange: ((CatalogDraft) -> CatalogDraft) -> Unit,
    onSave: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    var pickParent by rememberSaveable { mutableStateOf(false) }
    val none = stringResource(R.string.catalog_no_parent)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(dialogTitleOf(state.kind, isNew = draft.id == null))) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = draft.name,
                    onValueChange = { name -> onChange { it.copy(name = name) } },
                    label = { Text(stringResource(R.string.catalog_name)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (state.kind == CatalogKind.GROUPS) {
                    // The order is set with the list's arrows; a new group goes last.
                    state.accounts.forEach { account ->
                        CheckRow(account.label, account.id in draft.accountIds) { checked ->
                            onChange { it.copy(accountIds = if (checked) it.accountIds + account.id else it.accountIds - account.id) }
                        }
                    }
                } else {
                    PickerField(
                        stringResource(R.string.catalog_parent),
                        state.rows.firstOrNull { it.id == draft.parentId }?.name ?: none,
                    ) { pickParent = true }
                    if (state.kind == CatalogKind.CATEGORIES) {
                        Text(stringResource(R.string.catalog_color), style = MaterialTheme.typography.labelLarge)
                        ColorChoice(CATEGORY_PALETTE, draft.color, { color -> onChange { it.copy(color = color) } })
                    }
                }
                if (draft.problem != null) Text(problemText(draft.problem), color = MaterialTheme.colorScheme.error)
                if (draft.saveFailed) Text(stringResource(R.string.catalog_save_failed), color = MaterialTheme.colorScheme.error)
            }
        },
        // Delete on the left, apart from Cancel and Save, as the calendar keeps Today; a group is deleted with its row's bin.
        confirmButton = {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (draft.id != null && state.kind != CatalogKind.GROUPS) {
                    TextButton(onClick = onDelete) { Text(stringResource(R.string.catalog_delete), color = MaterialTheme.colorScheme.error) }
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.catalog_cancel)) }
                TextButton(onClick = onSave) { Text(stringResource(R.string.catalog_save)) }
            }
        },
    )
    if (pickParent) {
        ChoiceDialog(
            title = stringResource(R.string.catalog_parent),
            // Two levels at most, so only top-level rows can be parents.
            options = state.rows.filter { it.parentId == null && it.id != draft.id }.map { Choice(it.id, it.name) },
            noneLabel = none,
            onPick = { picked ->
                pickParent = false
                onChange { it.copy(parentId = picked) }
            },
            onDismiss = { pickParent = false },
        )
    }
}
