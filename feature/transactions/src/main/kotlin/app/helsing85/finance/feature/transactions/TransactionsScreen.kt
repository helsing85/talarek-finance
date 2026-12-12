package app.helsing85.finance.feature.transactions

import app.helsing85.finance.core.designsystem.SheetHeader
import app.helsing85.finance.core.designsystem.SheetAction
import app.helsing85.finance.core.designsystem.R as DesignR
import app.helsing85.finance.core.designsystem.RowWords
import app.helsing85.finance.core.designsystem.datedAheadIcon
import app.helsing85.finance.core.designsystem.RoomForAddButton
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Visibility
import app.helsing85.finance.core.domain.schedule.Occurrence
import app.helsing85.finance.core.designsystem.TalarekIcons
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.filled.Event
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material3.Button
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.material3.rememberModalBottomSheetState
import app.helsing85.finance.core.designsystem.BottomSheet
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.Checkbox
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Close
import androidx.compose.foundation.background
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.helsing85.finance.core.designsystem.DotText
import app.helsing85.finance.core.designsystem.PayeeLine
import app.helsing85.finance.core.designsystem.ScheduledDateLine
import app.helsing85.finance.core.designsystem.scheduledRowColor
import app.helsing85.finance.core.designsystem.categoryColor
import app.helsing85.finance.core.designsystem.isDarkTheme
import app.helsing85.finance.core.designsystem.transferDotColor
import app.helsing85.finance.core.designsystem.AmountWithStatus
import app.helsing85.finance.core.designsystem.MoneyText
import app.helsing85.finance.core.designsystem.TalarekTheme
import app.helsing85.finance.core.designsystem.formatMoney
import app.helsing85.finance.core.model.TransactionStatus
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import app.helsing85.finance.core.designsystem.FastScroller

@Composable
fun TransactionsRoute(
    accountId: Long,
    onBack: () -> Unit,
    onOpen: (Long) -> Unit,
    onCopy: (Long) -> Unit,
    onAdd: () -> Unit,
    onEditAccount: () -> Unit,
    onSearch: () -> Unit,
    onCashFlow: (currencyCode: String) -> Unit = {},
    onEnterRepetition: (scheduleId: Long, occurrence: Occurrence) -> Unit = { _, _ -> },
    onEditSchedule: (scheduleId: Long) -> Unit = {},
    onReconcile: () -> Unit = {},
) {
    val viewModel = hiltViewModel<TransactionsViewModel, TransactionsViewModel.Factory>(key = "account $accountId") { it.create(accountId) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val deleting by viewModel.deleting.collectAsStateWithLifecycle()
    val deletingMany by viewModel.deletingMany.collectAsStateWithLifecycle()
    val marked by viewModel.marked.collectAsStateWithLifecycle()
    val filter by viewModel.filter.collectAsStateWithLifecycle()
    TransactionsScreen(
        state,
        onBack,
        onOpen,
        onAdd,
        onEditAccount,
        onSearch = onSearch,
        onCashFlow = onCashFlow,
        onReconcile = onReconcile,
        filter = filter,
        onFilter = viewModel::setFilter,
        scheduled = ScheduledActions(
            onEnter = { onEnterRepetition(it.scheduleId, it.occurrence) },
            onSkip = viewModel::askToSkip,
            onEdit = { onEditSchedule(it.scheduleId) },
            onShow = viewModel::setShowScheduled,
        ),
        marked = marked,
        selection = TransactionSelection(
            onStart = viewModel::startSelecting,
            onToggle = viewModel::toggle,
            onToggleAll = viewModel::toggleAll,
            onCancel = viewModel::stopSelecting,
            onCopy = { txnId ->
                viewModel.stopSelecting()
                onCopy(txnId)
            },
            onDelete = viewModel::askToDeleteMarked,
        ),
    )
    val skipping by viewModel.skipping.collectAsStateWithLifecycle()
    skipping?.let { line ->
        AlertDialog(
            onDismissRequest = viewModel::cancelSkip,
            text = { Text(stringResource(R.string.transactions_skip_question, line.date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)))) },
            confirmButton = { TextButton(onClick = viewModel::confirmSkip) { Text(stringResource(R.string.transactions_skip)) } },
            dismissButton = { TextButton(onClick = viewModel::cancelSkip) { Text(stringResource(R.string.editor_cancel)) } },
        )
    }
    deleting?.let { DeleteDialog(it, state, onConfirm = viewModel::confirmDelete, onCancel = viewModel::cancelDelete) }
    deletingMany?.let { ManyDeleteDialog(it, onConfirm = viewModel::confirmDeleteMany, onCancel = viewModel::cancelDelete) }
}

/** What selecting transactions can ask for. Selection is by transaction, so all its lines go together. */
class TransactionSelection(
    /** Starts selecting, with [first] marked if given. */
    val onStart: (first: Long?) -> Unit = {},
    val onToggle: (Long) -> Unit = {},
    /** Marks all of them, or unmarks them all when every one is already marked. */
    val onToggleAll: (Collection<Long>) -> Unit = {},
    val onCancel: () -> Unit = {},
    val onCopy: (Long) -> Unit = {},
    /** Asks about deleting the marked transactions; given every line, to describe them. */
    val onDelete: (List<TransactionLine>) -> Unit = {},
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TransactionsScreen(
    state: TransactionsUiState,
    onBack: () -> Unit,
    onOpen: (Long) -> Unit,
    onAdd: () -> Unit,
    onEditAccount: () -> Unit,
    onSearch: () -> Unit = {},
    /** Opens this account's cash flow, in its own currency. */
    onCashFlow: (currencyCode: String) -> Unit = {},
    onReconcile: () -> Unit = {},
    filter: LineFilter = LineFilter.ALL,
    onFilter: (LineFilter) -> Unit = {},
    scheduled: ScheduledActions = ScheduledActions(),
    marked: Set<Long>? = null,
    selection: TransactionSelection = TransactionSelection(),
) {
    val lines = (state as? TransactionsUiState.Ready)?.lines.orEmpty()
    // A transaction deleted elsewhere meanwhile cannot stay marked.
    val present = remember(marked, lines) { marked?.intersect(lines.map { it.txnId }.toSet()) }
    var actionsFor by remember { mutableStateOf<ScheduledLine?>(null) }
    val shown = remember(lines, filter) { filterLines(lines, filter, LocalDate.now()) }
    BackHandler(enabled = present != null) { selection.onCancel() }
    Scaffold(
        topBar = {
            if (present != null) {
                TopAppBar(
                    title = { Text(pluralStringResource(R.plurals.transactions_selected, present.size, present.size)) },
                    navigationIcon = {
                        IconButton(onClick = selection.onCancel) {
                            Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.transactions_select_done))
                        }
                    },
                    actions = {
                        if (present.size == 1) {
                            IconButton(onClick = { selection.onCopy(present.single()) }) {
                                Icon(Icons.Filled.ContentCopy, contentDescription = stringResource(R.string.editor_copy))
                            }
                        }
                        IconButton(onClick = { selection.onToggleAll(shown.map { it.txnId }.distinct()) }, enabled = shown.isNotEmpty()) {
                            Icon(Icons.Filled.SelectAll, contentDescription = stringResource(R.string.transactions_select_all))
                        }
                        IconButton(onClick = { selection.onDelete(lines) }, enabled = present.isNotEmpty()) {
                            Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.editor_delete))
                        }
                    },
                )
                return@Scaffold
            }
            TopAppBar(
                title = {
                    Column {
                        Text(state.accountName, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (state is TransactionsUiState.Ready) {
                            MoneyText(state.balanceMinor, state.currencyCode, state.exponent, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.transactions_back))
                    }
                },
                actions = {
                    // Two icons at most, so the account's name keeps its room; everything else goes under More.
                    if (state is TransactionsUiState.Ready) {
                        IconButton(onClick = { onCashFlow(state.currencyCode) }) {
                            Icon(Icons.AutoMirrored.Filled.ShowChart, contentDescription = stringResource(R.string.transactions_cash_flow))
                        }
                    }
                    IconButton(onClick = onSearch) {
                        Icon(Icons.Filled.Search, contentDescription = stringResource(R.string.search_title))
                    }
                    Box {
                        var menuOpen by remember { mutableStateOf(false) }
                        IconButton(onClick = { menuOpen = true }) {
                            Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.editor_more))
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            if (lines.isNotEmpty()) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.transactions_select)) },
                                    leadingIcon = { Icon(Icons.Filled.Checklist, contentDescription = null) },
                                    onClick = {
                                        menuOpen = false
                                        selection.onStart(null)
                                    },
                                )
                            }
                            if (state is TransactionsUiState.Ready) {
                                val show = state.showScheduled
                                DropdownMenuItem(
                                    text = { Text(stringResource(if (show) R.string.transactions_hide_scheduled else R.string.transactions_show_scheduled)) },
                                    leadingIcon = { Icon(if (show) Icons.Filled.VisibilityOff else Icons.Filled.Visibility, contentDescription = null) },
                                    onClick = {
                                        menuOpen = false
                                        scheduled.onShow(!show)
                                    },
                                )
                            }
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.reconcile_title)) },
                                leadingIcon = { Icon(Icons.Filled.DoneAll, contentDescription = null) },
                                onClick = {
                                    menuOpen = false
                                    onReconcile()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.transactions_edit_account)) },
                                leadingIcon = { Icon(Icons.Filled.Edit, contentDescription = null) },
                                onClick = {
                                    menuOpen = false
                                    onEditAccount()
                                },
                            )
                        }
                    }
                },
            )
        },
        floatingActionButton = {
            if (present == null) {
                FloatingActionButton(onClick = onAdd) {
                    Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.transactions_add))
                }
            }
        },
    ) { padding ->
        when (state) {
            is TransactionsUiState.Loading -> Column(
                Modifier.fillMaxSize().padding(padding),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) { CircularProgressIndicator() }
            is TransactionsUiState.Ready -> if (state.lines.isEmpty() && state.scheduled.isEmpty()) {
                Column(
                    Modifier.fillMaxSize().padding(padding),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) { Text(stringResource(R.string.transactions_empty)) }
            } else {
                // Room below the last line, so that the add button never covers it.
                val layout = LocalLayoutDirection.current
                val listPadding = PaddingValues(
                    start = padding.calculateStartPadding(layout),
                    end = padding.calculateEndPadding(layout),
                    bottom = padding.calculateBottomPadding() + RoomForAddButton,
                )
                val listState = rememberLazyListState()
                // A list holds on to the row it shows first, so a new row at the top would stay just out of sight.
                LaunchedEffect(shown.firstOrNull()?.key) {
                    if (listState.firstVisibleItemIndex <= 1) listState.scrollToItem(0)
                }
                // Showing or hiding coming repetitions changes what is at the top, so the list goes there to show it.
                // Only a change counts, so coming back from the editor keeps the place.
                var shownScheduled by rememberSaveable { mutableStateOf(state.showScheduled) }
                LaunchedEffect(state.showScheduled) {
                    if (shownScheduled != state.showScheduled) {
                        shownScheduled = state.showScheduled
                        listState.scrollToItem(0)
                    }
                }
                Column(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding())) {
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        LineFilter.entries.forEach { option ->
                            FilterChip(selected = option == filter, onClick = { onFilter(option) }, label = { Text(filterName(option)) })
                        }
                    }
                    // Coming repetitions filter like transactions, but cannot be selected, so they hide while selecting.
                    val coming = if (present == null) filterScheduled(state.scheduled, filter, LocalDate.now()) else emptyList()
                    if (shown.isEmpty() && coming.isEmpty()) {
                        Column(
                            Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) { Text(stringResource(R.string.transactions_filter_empty)) }
                    } else {
                        // Transactions dated ahead come first, newest first; a line marks where today starts, if there are any.
                        val today = LocalDate.now()
                        val todayLineKey = if (shown.firstOrNull()?.let { it.date > today } == true) shown.firstOrNull { it.date <= today }?.key else null
                        // Each place in the list by its date, for the fast-scroll bubble; a heading takes the date below it.
                        val dates = remember(coming, shown) {
                            buildList {
                                if (coming.isNotEmpty()) {
                                    add(coming.first().date)
                                    coming.forEach { add(it.date) }
                                    if (shown.isNotEmpty()) add(shown.first().date)
                                }
                                shown.forEach { add(it.date) }
                            }
                        }
                        val bubbleFormat = remember { DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM) }
                        Box(Modifier.fillMaxSize()) {
                            LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = listPadding) {
                                if (coming.isNotEmpty()) {
                                    item(key = "scheduled heading") { ListHeading(stringResource(R.string.transactions_scheduled)) }
                                    items(coming, key = { it.key }) { line ->
                                        ScheduledRow(line, state.currencyCode, state.exponent) { actionsFor = line }
                                        HorizontalDivider()
                                    }
                                    if (shown.isNotEmpty()) item(key = "lines heading") { ListHeading(stringResource(R.string.transactions_entered)) }
                                }
                                items(shown, key = { it.key }) { line ->
                                    if (line.key == todayLineKey) TodayLine()
                                    LineRow(
                                        line,
                                        state.currencyCode,
                                        state.exponent,
                                        marked = present?.let { line.txnId in it },
                                        onClick = { if (present != null) selection.onToggle(line.txnId) else onOpen(line.txnId) },
                                        onLongClick = { if (present != null) selection.onToggle(line.txnId) else selection.onStart(line.txnId) },
                                    )
                                    HorizontalDivider()
                                }
                            }
                            FastScroller(listState, Modifier.matchParentSize().padding(listPadding)) { index -> dates.getOrNull(index)?.format(bubbleFormat) }
                        }
                    }
                }
            }
        }
    }
    actionsFor?.let { line ->
        val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val scope = rememberCoroutineScope()
        val then = { action: () -> Unit ->
            scope.launch { sheet.hide() }.invokeOnCompletion {
                actionsFor = null
                action()
            }
            Unit
        }
        BottomSheet(onDismissRequest = { actionsFor = null }, sheetState = sheet) {
            ScheduledSheet(
                line,
                (state as? TransactionsUiState.Ready)?.currencyCode.orEmpty(),
                (state as? TransactionsUiState.Ready)?.exponent ?: 2,
                onEnter = { then { scheduled.onEnter(line) } },
                onSkip = { then { scheduled.onSkip(line) } },
                onEdit = { then { scheduled.onEdit(line) } },
            )
        }
    }
}

@Composable
private fun filterName(filter: LineFilter): String = stringResource(
    when (filter) {
        LineFilter.ALL -> R.string.transactions_filter_all
        LineFilter.UNRECONCILED -> DesignR.string.status_unreconciled
        LineFilter.THIS_MONTH -> R.string.transactions_filter_this_month
        LineFilter.LAST_MONTH -> R.string.transactions_filter_last_month
    },
)

@Composable
private fun LineRow(
    line: TransactionLine,
    currencyCode: String,
    exponent: Int,
    /** Null when not selecting; otherwise whether this line's transaction is marked. */
    marked: Boolean?,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val dateFormat = remember { DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM) }
    Row(
        Modifier.fillMaxWidth()
            .background(if (marked == true) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
                onLongClickLabel = stringResource(R.string.transactions_select),
            )
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        if (marked != null) {
            Checkbox(checked = marked, onCheckedChange = null, modifier = Modifier.align(Alignment.CenterVertically).padding(end = 16.dp))
        }
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            DotText(line.date.format(dateFormat), null, datedAheadIcon(line.date))
            DetailLines(line.payee, kindText(line.kind), kindColor(line.kind), line.project, line.memo)
        }
        Column(horizontalAlignment = Alignment.End) {
            // The mark goes on the date's line, the amount beside the payee.
            AmountWithStatus(line.amountMinor, currencyCode, exponent, line.status)
            // Only the amount shows; a screen reader still says what it is.
            val balance = formatMoney(line.balanceMinor, currencyCode, exponent)
            val spoken = stringResource(R.string.transactions_balance_after, balance)
            Text(
                balance,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.semantics { contentDescription = spoken },
            )
        }
    }
}

/**
 * The lines below the date: the payee, then what it was for with the project, then the memo. With no payee, what it
 * was for takes the payee's place, and the project stays on the line below.
 */
@Composable
private fun DetailLines(payee: String?, kind: String, dot: Color?, project: String?, memo: String?) {
    PayeeLine(payee, kind, dot)
    val shownKind = kind.takeIf { payee != null }
    if (shownKind != null || project != null) DotText(shownKind, dot.takeIf { payee != null }, project = project)
    memo?.let { DotText(it, null) }
}

/** The dot beside what a line was for: its category's color, or the transfer color. A split has none here. */
@Composable
internal fun kindColor(kind: LineKind): Color? = when (kind) {
    is LineKind.Category -> kind.color?.let { categoryColor(it, isDarkTheme()) }
    is LineKind.TransferTo, is LineKind.TransferFrom -> transferDotColor()
    LineKind.Uncategorized, is LineKind.Split -> null
}

@Composable
internal fun ManyDeleteDialog(question: ManyDeleteQuestion, onConfirm: () -> Unit, onCancel: () -> Unit) {
    AlertDialog(
        onDismissRequest = onCancel,
        icon = { Icon(Icons.Filled.Delete, contentDescription = null) },
        title = { Text(pluralStringResource(R.plurals.transactions_delete_many, question.txnIds.size, question.txnIds.size)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (question.splitLines) Text(stringResource(R.string.search_delete_split_lines))
                if (question.transfers > 0) {
                    Text(pluralStringResource(R.plurals.transactions_delete_many_transfers, question.transfers, question.transfers))
                }
            }
        },
        confirmButton = { TextButton(onClick = onConfirm) { Text(stringResource(R.string.editor_delete)) } },
        dismissButton = { TextButton(onClick = onCancel) { Text(stringResource(R.string.editor_cancel)) } },
    )
}

/** The dialog covers the row, so it says which row this is, and everything that goes with it. */
@Composable
internal fun DeleteDialog(question: DeleteQuestion, state: TransactionsUiState, onConfirm: () -> Unit, onCancel: () -> Unit) {
    val line = question.line
    val ready = state as? TransactionsUiState.Ready
    val dateFormat = remember { DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM) }
    AlertDialog(
        onDismissRequest = onCancel,
        icon = { Icon(Icons.Filled.Delete, contentDescription = null) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.editor_delete_question))
                Text(
                    listOfNotNull(
                        line.payee ?: kindText(line.kind),
                        line.date.format(dateFormat),
                        ready?.let { formatMoney(line.amountMinor, it.currencyCode, it.exponent) },
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium,
                )
                question.splitAccount?.let { Text(stringResource(R.string.transactions_delete_whole_split, it, question.splitLines)) }
                if (question.isTransfer) Text(stringResource(R.string.editor_delete_transfer_note))
            }
        },
        confirmButton = { TextButton(onClick = onConfirm) { Text(stringResource(R.string.editor_delete)) } },
        dismissButton = { TextButton(onClick = onCancel) { Text(stringResource(R.string.editor_cancel)) } },
    )
}

@Composable
internal fun kindText(kind: LineKind): String = when (kind) {
    is LineKind.Category -> kind.name
    LineKind.Uncategorized -> RowWords.noCategory()
    is LineKind.Split -> RowWords.splitInto(kind.parts)
    is LineKind.TransferTo -> RowWords.transferTo(kind.account)
    is LineKind.TransferFrom -> RowWords.transferFrom(kind.account)
}


internal val previewTransactions = TransactionsUiState.Ready(
    "Checking", "PLN", 2, 989300,
    listOf(
        TransactionLine("3", 3, LocalDate.of(2026, 3, 15), "Corner shop", "Weekly", LineKind.Split(2), TransactionStatus.CLEARED, -3000, 989300, project = "Holiday"),
        TransactionLine("2", 2, LocalDate.of(2026, 3, 14), null, null, LineKind.TransferTo("Savings"), TransactionStatus.RECONCILED, -2500, 992300),
        TransactionLine("1", 1, LocalDate.of(2026, 3, 13), "Cancelled", null, LineKind.Category("Food: Snacks", 0xFF2E7D32.toInt()), TransactionStatus.VOID, -500, 994800),
    ),
)

@Preview
@Composable
private fun TransactionsPreview() {
    TalarekTheme(dynamicColor = false) { TransactionsScreen(previewTransactions, {}, {}, {}, {}) }
}

/** What a coming repetition on an account's list can do. */
class ScheduledActions(
    val onEnter: (ScheduledLine) -> Unit = {},
    val onSkip: (ScheduledLine) -> Unit = {},
    val onEdit: (ScheduledLine) -> Unit = {},
    /** Shows or hides coming repetitions on every account's list. */
    val onShow: (Boolean) -> Unit = {},
)

/** Between the transactions dated ahead and the rest: where today starts, so where the balance of today stands. */
@Composable
private fun TodayLine() {
    val color = MaterialTheme.colorScheme.primary
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.transactions_today), style = MaterialTheme.typography.labelMedium, color = color)
        HorizontalDivider(Modifier.weight(1f).padding(start = 8.dp), color = color)
    }
}

@Composable
private fun ListHeading(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
    )
}

/**
 * Like a transaction's row, but tinted across its width with the schedule icon by its date, so it is told apart
 * anywhere in a long list; an overdue date is red, and there is no balance.
 */
@Composable
internal fun ScheduledRow(line: ScheduledLine, currencyCode: String, exponent: Int, onClick: () -> Unit) {
    val dateFormat = remember { DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM) }
    val overdue = line.date < LocalDate.now()
    Row(
        Modifier.fillMaxWidth()
            .background(scheduledRowColor())
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            ScheduledDateLine(line.date.format(dateFormat), overdue, stringResource(R.string.transactions_scheduled), bell = line.reminderDue)
            DetailLines(line.payee, kindText(line.kind), kindColor(line.kind), line.project, line.memo)
        }
        Column(horizontalAlignment = Alignment.End) {
            // The mark goes on the date's line, the amount beside the payee.
            AmountWithStatus(line.amountMinor, currencyCode, exponent, line.status)
        }
    }
}

/**
 * A coming repetition's actions, below a header like the Schedules screen's sheet: the payee, what it is for with its
 * small dot and the project, then the due date by a calendar icon, red when overdue as on the list. The account is the
 * one whose list this is, so it is left out.
 */
@Composable
internal fun ScheduledSheet(
    line: ScheduledLine,
    currencyCode: String,
    exponent: Int,
    onEnter: () -> Unit,
    onSkip: () -> Unit,
    onEdit: () -> Unit,
    today: LocalDate = LocalDate.now(),
) {
    val dateFormat = remember { DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM) }
    val faint = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
        SheetHeader(line.payee, kindText(line.kind), kindColor(line.kind), line.project, amount = {
            MoneyText(line.amountMinor, currencyCode, exponent, style = MaterialTheme.typography.titleMedium)
        })
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(Icons.Filled.Event, contentDescription = null, tint = faint, modifier = Modifier.size(18.dp))
            Text(
                stringResource(R.string.transactions_due_on, line.date.format(dateFormat)),
                style = MaterialTheme.typography.bodyMedium,
                color = if (line.date < today) MaterialTheme.colorScheme.error else faint,
            )
        }
        Button(onClick = onEnter, modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp)) {
            Icon(Icons.AutoMirrored.Filled.PlaylistAdd, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.transactions_enter_now))
        }
        HorizontalDivider(Modifier.padding(top = 12.dp, bottom = 4.dp))
        SheetAction(Icons.Filled.SkipNext, stringResource(R.string.transactions_skip), onSkip, hint = stringResource(R.string.transactions_skip_hint))
        SheetAction(TalarekIcons.Schedules, stringResource(R.string.transactions_edit_schedule), onEdit)
    }
}
