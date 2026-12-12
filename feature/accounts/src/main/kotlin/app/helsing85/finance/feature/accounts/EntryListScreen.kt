package app.helsing85.finance.feature.accounts

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.helsing85.finance.core.designsystem.FastScroller

/** What a list of entries does, the same on the payees and memos lists. Choosing is started by a long press or Select. */
class EntryListActions(
    val onBack: () -> Unit = {},
    val onFilter: (String) -> Unit = {},
    val onStart: () -> Unit = {},
    val onToggle: (String) -> Unit = {},
    val onCancel: () -> Unit = {},
    val onMerge: () -> Unit = {},
    val onMergeInto: (String) -> Unit = {},
    val onCancelMerge: () -> Unit = {},
    val onByUse: (Boolean) -> Unit = {},
    val onReversed: (Boolean) -> Unit = {},
)

/**
 * The frame of a list of entries: the top bar that turns into the choice's, the filter field, the rows with the
 * fast-scroll handle, and the merge question. Each list gives its [title] and [filterHint], how its rows are keyed,
 * named and counted, how [row] draws one (with [EntryRow]), and the names the merge offers. [onShow] opens a row's
 * transactions; a tap while choosing chooses instead.
 */
@Composable
internal fun <R> EntryListScreen(
    title: String,
    filterHint: String,
    state: EntryListState<R>,
    actions: EntryListActions,
    key: (R) -> String,
    name: (R) -> String,
    uses: (R) -> Int,
    mergeNames: (List<R>) -> List<Pair<String, Int>>,
    onShow: (R) -> Unit,
    row: @Composable (row: R, chosen: Boolean?, onClick: () -> Unit, onLongClick: () -> Unit) -> Unit,
) {
    val selected = state.selected
    Scaffold(
        topBar = {
            SelectingTopBar(
                title = title,
                selected = selected?.size,
                canMerge = (selected?.size ?: 0) > 1,
                canSelect = state.rows.size > 1,
                onBack = actions.onBack,
                onStart = actions.onStart,
                onCancel = actions.onCancel,
                onMerge = actions.onMerge,
                byUse = state.byUse,
                onByUse = actions.onByUse,
                reversed = state.reversed,
                onReversed = actions.onReversed,
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            OutlinedTextField(
                value = state.filter,
                onValueChange = actions.onFilter,
                placeholder = { Text(filterHint) },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                trailingIcon = {
                    if (state.filter.isNotEmpty()) {
                        IconButton(onClick = { actions.onFilter("") }) {
                            Icon(Icons.Filled.Clear, contentDescription = stringResource(R.string.payees_clear_filter))
                        }
                    }
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            )
            if (!state.loading && state.rows.isEmpty()) {
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(stringResource(if (state.filter.isBlank()) R.string.catalog_empty else R.string.payees_no_match))
                }
            } else {
                val list = rememberLazyListState()
                // A keyed list keeps its first row in view when the order changes, so a new order starts at the top.
                // Only a change the user makes: coming back from an entry's transactions keeps the list where it was.
                var shownOrder by rememberSaveable { mutableStateOf<String?>(null) }
                val order = "${state.byUse} ${state.reversed}"
                LaunchedEffect(order) {
                    if (shownOrder != null && shownOrder != order) list.scrollToItem(0)
                    shownOrder = order
                }
                Box(Modifier.fillMaxSize()) {
                    LazyColumn(Modifier.fillMaxSize(), state = list) {
                        items(state.rows, key = key) { entry ->
                            val entryKey = key(entry)
                            row(
                                entry,
                                selected?.let { entryKey in it },
                                { if (selected != null) actions.onToggle(entryKey) else onShow(entry) },
                                { if (selected == null) actions.onStart(); actions.onToggle(entryKey) },
                            )
                            HorizontalDivider()
                        }
                    }
                    // A first letter while by name, the number of uses while by use, beside the handle as it is dragged.
                    FastScroller(list, Modifier.matchParentSize()) { index ->
                        state.rows.getOrNull(index)?.let { entry -> if (state.byUse) uses(entry).toString() else name(entry).firstOrNull()?.uppercase() }
                    }
                }
            }
        }
    }
    state.merging?.let { rows -> MergeDialog(mergeNames(rows), onMerge = actions.onMergeInto, onCancel = actions.onCancelMerge) }
}

/**
 * One row of a list of entries: tinted and with a checkbox while chosen ([chosen] not null while choosing), the
 * entry's [content], its number of uses, and the edit button while not choosing. [padding] and [minHeight] are the
 * row's own, so each list keeps its look.
 */
@Composable
internal fun EntryRow(
    chosen: Boolean?,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    uses: Int,
    editName: String,
    onEdit: () -> Unit,
    padding: PaddingValues,
    minHeight: Dp,
    content: @Composable RowScope.() -> Unit,
) {
    Row(
        Modifier.fillMaxWidth()
            .then(if (chosen == true) Modifier.background(MaterialTheme.colorScheme.secondaryContainer) else Modifier)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(padding)
            .heightIn(min = minHeight),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (chosen != null) Checkbox(checked = chosen, onCheckedChange = null, modifier = Modifier.padding(end = 12.dp))
        content()
        Text(
            pluralStringResource(R.plurals.payees_uses, uses, uses),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 12.dp),
        )
        if (chosen == null) EditButton(editName, onEdit)
    }
}
