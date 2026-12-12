package app.helsing85.finance.core.designsystem

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.RadioButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.semantics.Role
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

// The parts the bottom sheets of actions share, so that they look alike wherever a row opens one.

/**
 * A bottom sheet whose content scrolls when it is taller than the screen, as on a phone turned sideways, so no action
 * is ever out of reach. Every sheet in the app is one of these; its content must not scroll by itself. A [footer],
 * such as the sheet's buttons, stays at the bottom, always in view, while the content above it scrolls.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BottomSheet(
    onDismissRequest: () -> Unit,
    sheetState: SheetState,
    footer: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismissRequest, sheetState = sheetState) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), content = content)
        footer?.invoke()
    }
}

/**
 * One choice of several in a sheet: a radio button, its name, and a [hint] below when given. With an [icon], the row
 * starts with the icon, as an action of a sheet does, and the radio button moves to its end. Put the rows in a
 * `Column(Modifier.selectableGroup())`, so screen readers hear them as one group.
 */
@Composable
fun SheetRadio(label: String, selected: Boolean, onClick: () -> Unit, hint: String? = null, icon: ImageVector? = null) {
    val radio = @Composable { RadioButton(selected = selected, onClick = null) }
    ListItem(
        headlineContent = { Text(label) },
        supportingContent = hint?.let { { Text(it) } },
        leadingContent = if (icon != null) {
            { Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant) }
        } else {
            radio
        },
        trailingContent = if (icon != null) radio else null,
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.selectable(selected = selected, role = Role.RadioButton, onClick = onClick).padding(horizontal = 8.dp),
    )
}

/**
 * A short choice as a sheet: its [title], then each option with a radio button, the current one marked. A tap picks
 * the option and closes the sheet; Back or a tap outside leaves it as it was. Settings' choices use it. A [note] under
 * the title explains the choice as a whole.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <T> ChoiceSheet(
    title: String,
    options: List<T>,
    selected: T?,
    name: @Composable (T) -> String,
    onPick: (T) -> Unit,
    onDismiss: () -> Unit,
    hint: @Composable (T) -> String? = { null },
    icon: ((T) -> ImageVector)? = null,
    note: String? = null,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    BottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        ChoiceSheetContent(title, options, selected, name, hint, icon, note) { option ->
            scope.launch { sheetState.hide() }.invokeOnCompletion {
                onDismiss()
                onPick(option)
            }
        }
    }
}

/** A [ChoiceSheet]'s content alone, so that a screenshot can show it; a sheet has a window of its own. */
@Composable
fun <T> ChoiceSheetContent(
    title: String,
    options: List<T>,
    selected: T?,
    name: @Composable (T) -> String,
    hint: @Composable (T) -> String? = { null },
    icon: ((T) -> ImageVector)? = null,
    note: String? = null,
    onPick: (T) -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
        Text(title, Modifier.padding(horizontal = 24.dp).padding(bottom = 8.dp), style = MaterialTheme.typography.titleLarge)
        if (note != null) {
            Text(
                note,
                Modifier.padding(horizontal = 24.dp).padding(bottom = 8.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Column(Modifier.selectableGroup()) {
            options.forEach { option -> SheetRadio(name(option), option == selected, { onPick(option) }, hint(option), icon?.invoke(option)) }
        }
    }
}

/** A currency's name in the app's language, from Android, such as "Polish Zloty" for PLN; null for an unknown code. */
@Composable
fun currencyName(code: String): String? {
    val locale = LocalConfiguration.current.locales[0]
    return runCatching { java.util.Currency.getInstance(code).getDisplayName(locale) }.getOrNull()?.takeIf { it != code }
}

/**
 * A number of [unit]s as a sheet: its [title], a [NumberStepper] kept within [range], and what it means as a [hint].
 * Each change takes effect at once, so it has no buttons; Back or a tap outside closes it, as with [ChoiceSheet].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NumberSheet(
    title: String,
    value: Int,
    range: IntRange,
    unit: String,
    onValueChange: (Int) -> Unit,
    onDismiss: () -> Unit,
    hint: String? = null,
) {
    BottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        NumberSheetContent(title, value, range, unit, onValueChange, hint)
    }
}

/** A [NumberSheet]'s content alone, so that a screenshot can show it; a sheet has a window of its own. */
@Composable
fun NumberSheetContent(
    title: String,
    value: Int,
    range: IntRange,
    unit: String,
    onValueChange: (Int) -> Unit,
    hint: String? = null,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 32.dp)) {
        Text(title, style = MaterialTheme.typography.titleLarge)
        Row(Modifier.padding(vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            NumberStepper(value, onValueChange, range, Modifier.offset(x = (-12).dp))
            Text(unit, style = MaterialTheme.typography.bodyLarge)
        }
        if (hint != null) {
            Text(hint, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/**
 * One action in a sheet: its icon and name, with a [hint] below when given. [color] marks one apart, as the error
 * color does for deleting; a disabled action is greyed.
 */
@Composable
fun SheetAction(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    hint: String? = null,
    enabled: Boolean = true,
    color: Color = Color.Unspecified,
) {
    val disabled = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
    ListItem(
        headlineContent = { Text(label, color = if (enabled) color else disabled) },
        supportingContent = hint?.let { { Text(it) } },
        leadingContent = {
            val tint = when {
                !enabled -> disabled
                color == Color.Unspecified -> MaterialTheme.colorScheme.onSurfaceVariant
                else -> color
            }
            Icon(icon, contentDescription = null, tint = tint)
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable(enabled = enabled, onClick = onClick).padding(horizontal = 8.dp),
    )
}

/**
 * A transaction's or schedule's sheet starts as its row does, larger: the [account] (when the list spans accounts)
 * above the payee and the [amount], then what it was for with its small dot, and the project. With no payee, what it
 * was for takes the payee's place, with its dot.
 */
@Composable
fun SheetHeader(
    payee: String?,
    kind: String,
    dot: Color?,
    project: String?,
    amount: @Composable () -> Unit,
    account: String? = null,
) {
    val faint = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp)) {
        if (account != null) {
            Text(account, style = MaterialTheme.typography.bodyMedium, color = faint, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                if (payee == null && dot != null) Dot(dot, Modifier.padding(end = 8.dp), size = 10.dp)
                Text(payee ?: kind, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            amount()
        }
        val shownKind = kind.takeIf { payee != null }
        if (shownKind != null || project != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (payee != null && dot != null) Dot(dot, Modifier.padding(end = 6.dp), size = 8.dp)
                WithProject(shownKind, project, style = MaterialTheme.typography.bodyMedium, color = faint)
            }
        }
    }
}
