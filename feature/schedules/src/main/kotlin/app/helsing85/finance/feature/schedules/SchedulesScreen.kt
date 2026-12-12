package app.helsing85.finance.feature.schedules

import app.helsing85.finance.core.designsystem.SheetHeader
import app.helsing85.finance.core.designsystem.SheetAction
import app.helsing85.finance.core.designsystem.RowWords
import app.helsing85.finance.core.designsystem.RoomForAddButton
import androidx.compose.foundation.layout.PaddingValues
import app.helsing85.finance.core.platform.Reminders
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.LaunchedEffect
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.rememberLauncherForActivityResult
import android.os.Build
import android.Manifest
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material3.Button
import app.helsing85.finance.core.designsystem.BottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.helsing85.finance.core.designsystem.DotText
import app.helsing85.finance.core.designsystem.PayeeLine
import app.helsing85.finance.core.designsystem.MoneyText
import app.helsing85.finance.core.designsystem.rowAmountStyle
import app.helsing85.finance.core.designsystem.categoryColor
import app.helsing85.finance.core.designsystem.isDarkTheme
import app.helsing85.finance.core.designsystem.transferDotColor
import app.helsing85.finance.core.domain.schedule.Ending
import app.helsing85.finance.core.domain.schedule.Occurrence
import app.helsing85.finance.core.domain.schedule.Repeat
import java.time.DayOfWeek
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.util.Locale

class ScheduleActions(
    val onBack: () -> Unit = {},
    val onAdd: (accountId: Long) -> Unit = {},
    val onEdit: (id: Long, accountId: Long) -> Unit = { _, _ -> },
    val onCopy: (id: Long, accountId: Long) -> Unit = { _, _ -> },
    val onEnter: (id: Long, occurrence: Occurrence) -> Unit = { _, _ -> },
    val onSkip: (id: Long, occurrence: Occurrence) -> Unit = { _, _ -> },
    val onDelete: (id: Long) -> Unit = {},
)

@Composable
fun SchedulesRoute(
    onBack: () -> Unit,
    onAdd: (accountId: Long) -> Unit,
    onEdit: (id: Long, accountId: Long) -> Unit,
    onCopy: (id: Long, accountId: Long) -> Unit,
    onEnter: (id: Long, occurrence: Occurrence) -> Unit,
    viewModel: SchedulesViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val skipFailed by viewModel.skipFailed.collectAsStateWithLifecycle()
    // Android 13 and later need leave to show reminders; this asks once, where reminders are set up.
    val ask by viewModel.askForNotifications.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(ask) {
        if (ask && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            viewModel.markAskedForNotifications()
            if (!Reminders.canNotify(context)) request.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    SchedulesScreen(state, ScheduleActions(onBack, onAdd, onEdit, onCopy, onEnter, viewModel::skip, viewModel::delete))
    if (skipFailed) {
        AlertDialog(
            onDismissRequest = viewModel::dismissSkipFailed,
            text = { Text(stringResource(R.string.schedules_skip_stale)) },
            confirmButton = { TextButton(onClick = viewModel::dismissSkipFailed) { Text(stringResource(R.string.schedules_ok)) } },
        )
    }
}

private val dateFormat = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SchedulesScreen(state: SchedulesUiState, actions: ScheduleActions) {
    val ready = state as? SchedulesUiState.Ready
    var askToSkip by remember { mutableStateOf<ScheduleRow?>(null) }
    var askToDelete by remember { mutableStateOf<ScheduleRow?>(null) }
    var actionsFor by remember { mutableStateOf<ScheduleRow?>(null) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.schedules_title)) },
                navigationIcon = {
                    IconButton(onClick = actions.onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.schedules_back))
                    }
                },
            )
        },
        floatingActionButton = {
            val account = ready?.firstAccountId
            if (account != null) {
                FloatingActionButton(onClick = { actions.onAdd(account) }) {
                    Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.schedules_add))
                }
            }
        },
    ) { padding ->
        when {
            ready == null -> Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            ready.groups.isEmpty() -> Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.schedules_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            // Room below the last row, so that the add button never covers it.
            else -> LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(bottom = RoomForAddButton)) {
                ready.groups.forEach { group ->
                    item(key = group.due.toString()) { Heading(group.due) }
                    items(group.rows, key = { it.id }) { row ->
                        ScheduleRowItem(row, overdue = group.due == DueGroup.Overdue) { actionsFor = row }
                        HorizontalDivider()
                    }
                }
            }
        }
    }

    actionsFor?.let { row ->
        val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val scope = rememberCoroutineScope()
        // Closes the sheet with its animation, then acts.
        val then = { action: () -> Unit ->
            scope.launch { sheet.hide() }.invokeOnCompletion {
                actionsFor = null
                action()
            }
            Unit
        }
        BottomSheet(onDismissRequest = { actionsFor = null }, sheetState = sheet) {
            ScheduleActionsSheet(
                row,
                onEnter = row.next?.let { next -> { then { actions.onEnter(row.id, next) } } },
                onSkip = row.next?.let { { then { askToSkip = row } } },
                onEdit = { then { actions.onEdit(row.id, row.accountId) } },
                onCopy = { then { actions.onCopy(row.id, row.accountId) } },
                onDelete = { then { askToDelete = row } },
            )
        }
    }
    askToSkip?.let { row ->
        val next = row.next ?: return@let
        AlertDialog(
            onDismissRequest = { askToSkip = null },
            text = { Text(stringResource(R.string.schedules_skip_question, next.date.format(dateFormat))) },
            confirmButton = {
                TextButton(onClick = {
                    askToSkip = null
                    actions.onSkip(row.id, next)
                }) { Text(stringResource(R.string.schedules_skip)) }
            },
            dismissButton = { TextButton(onClick = { askToSkip = null }) { Text(stringResource(R.string.schedules_cancel)) } },
        )
    }
    askToDelete?.let { row ->
        AlertDialog(
            onDismissRequest = { askToDelete = null },
            text = { Text(stringResource(R.string.schedules_delete_question)) },
            confirmButton = {
                TextButton(onClick = {
                    askToDelete = null
                    actions.onDelete(row.id)
                }) { Text(stringResource(R.string.schedules_delete)) }
            },
            dismissButton = { TextButton(onClick = { askToDelete = null }) { Text(stringResource(R.string.schedules_cancel)) } },
        )
    }
}

@Composable
private fun Heading(due: DueGroup) {
    val text = when (due) {
        DueGroup.Overdue -> stringResource(R.string.schedules_overdue)
        DueGroup.Today -> stringResource(R.string.schedules_today)
        DueGroup.ThisMonth -> stringResource(R.string.schedules_this_month)
        DueGroup.NextMonth -> stringResource(R.string.schedules_next_month)
        is DueGroup.InMonths -> pluralStringResource(R.plurals.schedules_in_months, due.months, due.months)
        DueGroup.NextYear -> stringResource(R.string.schedules_next_year)
        is DueGroup.InYears -> pluralStringResource(R.plurals.schedules_in_years, due.years, due.years)
        DueGroup.NothingLeft -> stringResource(R.string.schedules_nothing_left)
    }
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = if (due == DueGroup.Overdue) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
    )
}

/** A tap opens the row's actions. As in an account's list: date, account and how it repeats; payee; what it is for; memo. */
@Composable
private fun ScheduleRowItem(row: ScheduleRow, overdue: Boolean, onClick: () -> Unit) {
    val kind = kindText(row.kind)
    val dot = swatchColor(row.swatch)
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp)) {
        // The date, red when overdue, then the account and how often it repeats, on one line across the row; the days
        // and the ending are in the sheet a tap opens. A reminder that has started rings at the line's right end, where
        // a transaction's status mark stands in an account's list.
        val faint = MaterialTheme.colorScheme.onSurfaceVariant
        val error = MaterialTheme.colorScheme.error
        val date = row.next?.date?.format(dateFormat)
        val rest = listOfNotNull(row.account, periodText(row.repeat)).joinToString(" · ")
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                buildAnnotatedString {
                    if (date != null) {
                        withStyle(SpanStyle(color = if (overdue) error else faint)) { append(date) }
                        append(" · ")
                    }
                    append(rest)
                },
                style = MaterialTheme.typography.bodySmall,
                color = faint,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (row.reminderDue) {
                Icon(
                    Icons.Filled.NotificationsActive,
                    contentDescription = stringResource(R.string.schedules_reminder_due),
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 8.dp).size(16.dp),
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(Modifier.weight(1f)) {
                PayeeLine(row.payee, kind, dot)
                val shownKind = kind.takeIf { row.payee != null }
                if (shownKind != null || row.project != null) DotText(shownKind, dot.takeIf { row.payee != null }, project = row.project)
                row.memo?.let { DotText(it, null) }
            }
            MoneyText(row.amountMinor, row.currencyCode, row.exponent, style = rowAmountStyle())
        }
    }
}

/**
 * What can be done with a schedule, below a summary of it: entering the next repetition first, as the usual reason to
 * open it, then the rest with icons, and deleting last, in the error color.
 */
@Composable
internal fun ScheduleActionsSheet(
    row: ScheduleRow,
    onEnter: (() -> Unit)?,
    onSkip: (() -> Unit)?,
    onEdit: () -> Unit,
    onCopy: () -> Unit,
    onDelete: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
        SheetHeader(row.payee, kindText(row.kind), swatchColor(row.swatch), row.project, account = row.account, amount = {
            MoneyText(row.amountMinor, row.currencyCode, row.exponent, style = MaterialTheme.typography.titleMedium)
        })
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // The icon stays beside the first line, the next date; the whole rule, with its days and ending, goes below.
            Icon(
                Icons.Filled.Event,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 1.dp).size(18.dp),
            )
            Column {
                Text(
                    row.next?.date?.let { stringResource(R.string.schedules_next_on, it.format(dateFormat)) }
                        ?: stringResource(R.string.schedules_nothing_left),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    ruleText(row.repeat, row.ending),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (onEnter != null) {
            Button(onClick = onEnter, modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp)) {
                Icon(Icons.AutoMirrored.Filled.PlaylistAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.schedules_enter))
            }
        }
        HorizontalDivider(Modifier.padding(top = 12.dp, bottom = 4.dp))
        if (onSkip != null) {
            SheetAction(Icons.Filled.SkipNext, stringResource(R.string.schedules_skip), onSkip, hint = stringResource(R.string.schedules_skip_hint))
        }
        SheetAction(Icons.Filled.Edit, stringResource(R.string.schedules_edit), onEdit)
        SheetAction(Icons.Filled.ContentCopy, stringResource(R.string.schedules_copy), onCopy)
        SheetAction(Icons.Filled.Delete, stringResource(R.string.schedules_delete), onDelete, color = MaterialTheme.colorScheme.error)
    }
}

/** The dot beside what a schedule is for: its category's color, or the transfer color; none otherwise. */
@Composable
private fun swatchColor(swatch: RowSwatch): Color? = when (swatch) {
    is RowSwatch.Argb -> categoryColor(swatch.argb, isDarkTheme())
    RowSwatch.Transfer -> transferDotColor()
    RowSwatch.Nothing -> null
}

@Composable
private fun kindText(kind: RowKind): String = when (kind) {
    is RowKind.Category -> kind.name
    RowKind.Uncategorized -> RowWords.noCategory()
    is RowKind.Split -> RowWords.splitInto(kind.parts)
    is RowKind.TransferTo -> RowWords.transferTo(kind.account)
}

/** Only how often: "Every 2 weeks", "Every month", "Once", without the days or the ending, for the list's rows. */
@Composable
internal fun periodText(repeat: Repeat): String = when (repeat) {
    Repeat.Once -> stringResource(R.string.schedules_once)
    is Repeat.Days -> pluralStringResource(R.plurals.schedules_every_days, repeat.step, repeat.step)
    is Repeat.Months -> pluralStringResource(R.plurals.schedules_every_months, repeat.step, repeat.step)
    is Repeat.Weeks -> pluralStringResource(R.plurals.schedules_every_weeks, repeat.step, repeat.step)
}

/** "Every 2 weeks on Mon, Thu · 3 times left", in words. */
@Composable
internal fun ruleText(repeat: Repeat, ending: Ending): String {
    val locale = Locale.getDefault()
    val every = when (repeat) {
        is Repeat.Weeks -> {
            val weeks = periodText(repeat)
            if (repeat.days.isEmpty()) {
                weeks
            } else {
                val days = DayOfWeek.entries.filter { it in repeat.days }.joinToString(", ") { it.getDisplayName(TextStyle.SHORT, locale) }
                stringResource(R.string.schedules_on_days, weeks, days)
            }
        }
        else -> periodText(repeat)
    }
    val end = when (ending) {
        Ending.Never -> null
        is Ending.After -> pluralStringResource(R.plurals.schedules_times_left, ending.count, ending.count)
        is Ending.On -> stringResource(R.string.schedules_until, ending.date.format(dateFormat))
    }
    return listOfNotNull(every, end.takeIf { repeat != Repeat.Once }).joinToString(" · ")
}
