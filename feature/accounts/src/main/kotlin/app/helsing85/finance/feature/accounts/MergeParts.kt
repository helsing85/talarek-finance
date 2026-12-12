package app.helsing85.finance.feature.accounts

import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.SortByAlpha
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.MergeType
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward

/** The top bar of a list whose rows can be chosen and merged: its title, or the number chosen with Merge. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SelectingTopBar(
    title: String,
    selected: Int?,
    canMerge: Boolean,
    canSelect: Boolean,
    onBack: () -> Unit,
    onStart: () -> Unit,
    onCancel: () -> Unit,
    onMerge: () -> Unit,
    byUse: Boolean = false,
    onByUse: (Boolean) -> Unit = {},
    reversed: Boolean = false,
    onReversed: (Boolean) -> Unit = {},
) {
    if (selected != null) {
        TopAppBar(
            title = { Text(pluralStringResource(R.plurals.rates_selected, selected, selected)) },
            navigationIcon = {
                IconButton(onClick = onCancel) { Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.rates_select_done)) }
            },
            actions = {
                IconButton(onClick = onMerge, enabled = canMerge) {
                    Icon(Icons.AutoMirrored.Filled.MergeType, contentDescription = stringResource(R.string.merge_into))
                }
            },
        )
    } else {
        TopAppBar(
            title = { Text(title) },
            navigationIcon = {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.catalog_back)) }
            },
            actions = {
                IconButton(onClick = { onByUse(!byUse) }) {
                    Icon(
                        if (byUse) Icons.Filled.SortByAlpha else Icons.AutoMirrored.Filled.Sort,
                        contentDescription = stringResource(if (byUse) R.string.entries_sort_by_name else R.string.entries_sort_by_use),
                    )
                }
                // The direction: an up arrow for A to Z or the least used first, a down arrow for the others.
                val order = stringResource(
                    when {
                        byUse && !reversed -> R.string.entries_order_most
                        byUse -> R.string.entries_order_least
                        reversed -> R.string.entries_order_za
                        else -> R.string.entries_order_az
                    },
                )
                IconButton(onClick = { onReversed(!reversed) }) {
                    Icon(
                        if (byUse == reversed) Icons.Filled.ArrowUpward else Icons.Filled.ArrowDownward,
                        contentDescription = stringResource(R.string.entries_reverse, order),
                    )
                }
                if (canSelect) {
                    IconButton(onClick = onStart) { Icon(Icons.Filled.Checklist, contentDescription = stringResource(R.string.rates_select)) }
                }
            },
        )
    }
}

/** The edit button at a row's end: the row itself opens its transactions. */
@Composable
internal fun EditButton(name: String, onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(Icons.Filled.Edit, contentDescription = stringResource(R.string.entries_edit, name))
    }
}

/**
 * Sorted as the lists show them: by name, A to Z or with [reversed] Z to A; or the most used first, or with [reversed]
 * the least used first, equal uses by name A to Z. [rows] come in name order.
 */
internal fun <T> sortedEntries(rows: List<T>, byUse: Boolean, reversed: Boolean, name: (T) -> String, uses: (T) -> Int): List<T> = when {
    byUse && !reversed -> rows.sortedWith(compareByDescending<T>(uses).thenBy(String.CASE_INSENSITIVE_ORDER, name))
    byUse -> rows.sortedWith(compareBy<T>(uses).thenBy(String.CASE_INSENSITIVE_ORDER, name))
    reversed -> rows.sortedWith(compareByDescending(String.CASE_INSENSITIVE_ORDER, name))
    else -> rows
}

/** Which of the chosen names the merged rows keep: [names] with their uses, the most used first and chosen at first. */
@Composable
internal fun MergeDialog(names: List<Pair<String, Int>>, onMerge: (String) -> Unit, onCancel: () -> Unit) {
    var keep by rememberSaveable { mutableStateOf(names.first().first) }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(stringResource(R.string.merge_into)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.merge_keep), style = MaterialTheme.typography.bodyMedium)
                names.forEach { (name, uses) ->
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(name == keep, role = Role.RadioButton) { keep = name },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = name == keep, onClick = null)
                        Text(name, Modifier.weight(1f).padding(start = 12.dp), maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(
                            pluralStringResource(R.plurals.payees_uses, uses, uses),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onMerge(keep) }) { Text(stringResource(R.string.payees_merge)) } },
        dismissButton = { TextButton(onClick = onCancel) { Text(stringResource(R.string.catalog_cancel)) } },
    )
}
