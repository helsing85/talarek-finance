package app.helsing85.finance.core.designsystem

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/**
 * Something to pick from a list, as a person sees it. [label] is the full name, shown when filtering. A choice with a
 * [parentId] is shown as [shortLabel] under its parent, which keeps long lists short.
 */
@Immutable
data class Choice(
    val id: Long,
    val label: String,
    val parentId: Long? = null,
    val shortLabel: String = label,
    /** A title over its children that cannot be chosen itself; its children always show. */
    val heading: Boolean = false,
    /** Said under the name, such as that an account is closed. */
    val hint: String? = null,
    /** More the filter finds it by, such as a currency's name. */
    val keywords: String? = null,
)

/**
 * A compact field that opens something else when tapped. It is small enough to share a row with two others. With
 * [marked], the field stands out, tinted with a sparkle at its end, and [marked] says why to screen readers: the app
 * filled it in, and the person may want to check it.
 */
@Composable
fun PickerField(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    error: String? = null,
    marked: String? = null,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.extraSmall
    val border = when {
        error != null -> BorderStroke(1.dp, colors.error)
        marked != null -> BorderStroke(2.dp, colors.tertiary)
        else -> BorderStroke(1.dp, colors.outline)
    }
    Column(modifier) {
        Row(
            Modifier.fillMaxWidth()
                .heightIn(min = 56.dp)
                .clip(shape)
                .border(border, shape)
                .then(if (marked != null) Modifier.background(colors.tertiaryContainer.copy(alpha = 0.45f)) else Modifier)
                .clickable(role = Role.DropdownList, onClick = onClick)
                .semantics {
                    contentDescription = label
                    stateDescription = listOfNotNull(value, error, marked).joinToString(", ")
                }
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
                // The field above speaks for these two.
                Text(
                    label,
                    Modifier.clearAndSetSemantics {},
                    style = MaterialTheme.typography.labelSmall,
                    color = if (error != null) colors.error else colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    value,
                    Modifier.clearAndSetSemantics {},
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (marked != null) {
                Icon(Icons.Outlined.AutoAwesome, null, Modifier.padding(start = 4.dp).size(18.dp), tint = colors.tertiary)
            }
        }
        if (error != null) {
            Text(
                error,
                Modifier.padding(start = 12.dp, top = 4.dp),
                style = MaterialTheme.typography.bodySmall,
                color = colors.error,
            )
        }
    }
}

/**
 * A list to pick from, with a filter once the list is long. With [noneLabel], picking nothing is one of the options.
 * Choices with parents show only the top level at first. Tapping a name always chooses it, and a parent's arrow shows
 * its children. While filtering, the list is flat and uses full names. With [onAdd], what was typed in the filter can
 * be added when nothing has that name, and [canAdd] says whether it could be a name at all.
 */
@Composable
fun ChoiceDialog(
    title: String,
    options: List<Choice>,
    noneLabel: String?,
    onPick: (Long?) -> Unit,
    onDismiss: () -> Unit,
    selected: Long? = null,
    canAdd: (String) -> Boolean = { true },
    onAdd: ((String) -> Unit)? = null,
) {
    var filter by rememberSaveable { mutableStateOf("") }
    val shown = remember(filter, options) {
        val typed = filter.trim()
        options.filter { !it.heading && (it.label.contains(typed, ignoreCase = true) || it.keywords?.contains(typed, ignoreCase = true) == true) }
    }
    val ids = remember(options) { options.map { it.id }.toSet() }
    val children = remember(options) { options.filter { it.parentId in ids }.groupBy { it.parentId } }
    val top = remember(options) { options.filter { it.parentId !in ids } }
    var open by rememberSaveable { mutableStateOf(options.firstOrNull { it.id == selected }?.parentId ?: selected?.takeIf { it in children }) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (options.size > FILTER_FROM || onAdd != null) {
                    OutlinedTextField(
                        value = filter,
                        onValueChange = { filter = it },
                        label = { Text(stringResource(R.string.choice_filter)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    if (noneLabel != null && filter.isBlank()) {
                        item { ChoiceRow(noneLabel) { onPick(null) } }
                    }
                    if (filter.isBlank()) {
                        top.forEach { option ->
                            val kids = children[option.id].orEmpty()
                            if (option.heading) {
                                item(key = option.id) { ChoiceHeading(option.label) }
                                items(kids, key = { it.id }) { kid -> ChoiceRow(kid.shortLabel, indented = true, hint = kid.hint) { onPick(kid.id) } }
                                return@forEach
                            }
                            val isOpen = open == option.id
                            item(key = option.id) {
                                ChoiceRow(
                                    option.label,
                                    hint = option.hint,
                                    expanded = isOpen.takeIf { kids.isNotEmpty() },
                                    onToggle = { open = if (isOpen) null else option.id },
                                ) { onPick(option.id) }
                            }
                            if (isOpen) {
                                items(kids, key = { it.id }) { kid ->
                                    ChoiceRow(kid.shortLabel, indented = true) { onPick(kid.id) }
                                }
                            }
                        }
                    } else {
                        items(shown, key = { it.id }) { option -> ChoiceRow(option.label, hint = option.hint) { onPick(option.id) } }
                    }
                    val typed = filter.trim()
                    val isNew = typed.isNotEmpty() && options.none { samePath(it.label, typed) } && canAdd(typed)
                    if (onAdd != null && isNew) {
                        item(key = "add") { ChoiceRow(stringResource(R.string.choice_add, typed)) { onAdd(typed) } }
                    }
                    if (options.isEmpty() || (filter.isNotBlank() && shown.isEmpty() && !(onAdd != null && isNew))) {
                        item { Text(stringResource(R.string.choice_nothing_found), Modifier.padding(vertical = 12.dp)) }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.choice_cancel)) } },
    )
}

private const val FILTER_FROM = 8

/** Whether two names are the same apart from case and the spaces around the colon between parent and child. */
private fun samePath(first: String, second: String): Boolean {
    fun tidy(path: String) = path.split(':').joinToString(":") { it.trim() }
    return tidy(first).equals(tidy(second), ignoreCase = true)
}

@Composable
private fun ChoiceHeading(label: String) {
    Text(
        label,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
    )
}

/** With [expanded], the row has children, true when they are showing, and [onToggle] shows or hides them. */
@Composable
private fun ChoiceRow(
    label: String,
    indented: Boolean = false,
    expanded: Boolean? = null,
    hint: String? = null,
    onToggle: () -> Unit = {},
    onClick: () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).clickable(onClick = onClick).padding(start = if (indented) 20.dp else 0.dp, top = 12.dp, bottom = 12.dp)) {
            Text(label)
            if (hint != null) Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (expanded != null) ExpandButton(label, expanded, onToggle)
    }
}

/** The arrow that shows or hides what is under [name]. It is wide, so that it is hard to hit the name beside it by mistake. */
@Composable
fun ExpandButton(name: String, expanded: Boolean, onToggle: () -> Unit) {
    Row(Modifier.height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
        VerticalDivider(Modifier.height(28.dp))
        Box(
            Modifier.width(72.dp).heightIn(min = 52.dp).clickable(role = Role.Button, onClick = onToggle),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                contentDescription = stringResource(if (expanded) R.string.choice_hide_children else R.string.choice_show_children, name),
            )
        }
    }
}

/** A date shown in the device's medium style, chosen from a calendar, which has a Today button. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateField(label: String, date: LocalDate, onChange: (LocalDate) -> Unit, modifier: Modifier = Modifier) {
    var open by rememberSaveable { mutableStateOf(false) }
    val format = remember { DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM) }
    PickerField(label, date.format(format), modifier) { open = true }
    if (open) {
        // The picker counts in milliseconds at midnight UTC, so no time zone can move the date.
        val picker = rememberDatePickerState(initialSelectedDateMillis = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
        DatePickerDialog(
            onDismissRequest = { open = false },
            // Today alone on the left, as Android places a button that does not close; Cancel and OK on the right,
            // where every other dialog has them. The dialog keeps 6 dp after OK; as much goes before Today.
            confirmButton = {
                Row(Modifier.fillMaxWidth().padding(start = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = {
                        // Selects today and shows its month; OK still confirms.
                        val today = LocalDate.now().atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
                        picker.selectedDateMillis = today
                        picker.displayedMonthMillis = today
                    }) { Text(stringResource(R.string.choice_today)) }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { open = false }) { Text(stringResource(R.string.choice_cancel)) }
                    TextButton(onClick = {
                        picker.selectedDateMillis?.let { onChange(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) }
                        open = false
                    }) { Text(stringResource(R.string.choice_ok)) }
                }
            },
        ) { DatePicker(picker) }
    }
}
