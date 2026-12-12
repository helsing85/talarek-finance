package app.helsing85.finance.core.designsystem

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import app.helsing85.finance.core.domain.foldForSearch

/**
 * One line of a multiple choice. [key] is what is stored; [indented] marks a line under a parent or heading, and
 * [hint] is said under it. A heading, such as an account group, has the keys of the lines under it in [members]: it
 * is never stored itself, and a tap on it ticks them all, or clears them all when all are ticked.
 */
@Immutable
data class MultiOption(
    val key: String,
    val label: String,
    val indented: Boolean = false,
    val members: List<String> = emptyList(),
    val hint: String? = null,
) {
    val heading: Boolean get() = members.isNotEmpty()
}

/**
 * Checkboxes, with a filter once the list is long. Done keeps what is ticked; [clearLabel] (such as All) clears it,
 * since nothing ticked means all. A heading's box is ticked when all under it are, and half-ticked when some are;
 * the filter keeps a heading over the lines it finds, and all of a heading's lines when it finds the heading.
 */
@Composable
fun MultiChoiceDialog(
    title: String,
    options: List<MultiOption>,
    selected: Set<String>,
    clearLabel: String,
    onDismiss: () -> Unit,
    onDone: (Set<String>) -> Unit,
) {
    var chosen by remember { mutableStateOf(selected) }
    var filter by rememberSaveable { mutableStateOf("") }
    val shown = remember(filter, options) {
        val folded = foldForSearch(filter.trim())
        if (folded.isEmpty()) options else {
            val found = options.filter { folded in foldForSearch(it.label) }
            val keys = found.flatMap { listOf(it.key) + it.members }.toSet()
            options.filter { it.key in keys || it.members.any(keys::contains) }
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (options.size > 8) {
                    OutlinedTextField(filter, { filter = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.choice_filter)) }, singleLine = true)
                }
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    items(shown, key = { it.key }) { option ->
                        if (option.heading) {
                            val ticked = option.members.count { it in chosen }
                            val all = ticked == option.members.size
                            Row(
                                Modifier.fillMaxWidth().clickable { chosen = if (all) chosen - option.members.toSet() else chosen + option.members },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                TriStateCheckbox(
                                    state = when {
                                        all -> ToggleableState.On
                                        ticked > 0 -> ToggleableState.Indeterminate
                                        else -> ToggleableState.Off
                                    },
                                    onClick = null,
                                    modifier = Modifier.padding(12.dp),
                                )
                                Text(option.label, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                            }
                        } else {
                            Row(
                                Modifier.fillMaxWidth().clickable { chosen = if (option.key in chosen) chosen - option.key else chosen + option.key }
                                    .padding(start = if (option.indented) 24.dp else 0.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(checked = option.key in chosen, onCheckedChange = null, modifier = Modifier.padding(12.dp))
                                Column {
                                    Text(option.label)
                                    option.hint?.let {
                                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onDone(chosen); onDismiss() }) { Text(stringResource(R.string.choice_done)) }
        },
        dismissButton = {
            TextButton(onClick = { onDone(emptySet()); onDismiss() }) { Text(clearLabel) }
        },
    )
}
