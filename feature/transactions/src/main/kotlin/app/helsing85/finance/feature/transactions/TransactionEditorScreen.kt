package app.helsing85.finance.feature.transactions

import app.helsing85.finance.core.designsystem.TalarekIcons
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.helsing85.finance.core.data.DraftField
import app.helsing85.finance.core.data.DraftProblems
import app.helsing85.finance.core.data.EntryDraft
import app.helsing85.finance.core.data.EntryKind
import app.helsing85.finance.core.data.FieldProblem
import app.helsing85.finance.core.data.ScheduleDraft
import app.helsing85.finance.core.data.TransactionDraft
import androidx.navigation3.runtime.NavKey
import app.helsing85.finance.core.data.currency
import app.helsing85.finance.core.data.linesTotal
import app.helsing85.finance.core.data.remainingToShow
import app.helsing85.finance.core.database.AccountOverviewRow
import app.helsing85.finance.core.designsystem.Choice
import app.helsing85.finance.core.designsystem.DateField
import app.helsing85.finance.core.designsystem.TalarekTheme
import app.helsing85.finance.core.designsystem.formatMoney
import app.helsing85.finance.core.domain.TransactionViolation
import app.helsing85.finance.core.model.TransactionStatus
import java.time.LocalDate



@Composable
fun TransactionEditorRoute(key: NavKey, onClose: () -> Unit, onMakeSchedule: (accountId: Long, transactionId: Long) -> Unit = { _, _ -> }) {
    val viewModel = hiltViewModel<TransactionEditorViewModel, TransactionEditorViewModel.Factory>(key = key.toString()) { it.create(key) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val finished by viewModel.finished.collectAsStateWithLifecycle()
    LaunchedEffect(finished) { if (finished) onClose() }
    TransactionEditorScreen(
        state,
        EditorActions(
            onClose = onClose,
            onSave = viewModel::save,
            onCopy = viewModel::copy,
            onMakeSchedule = {
                (state as? EditorUiState.Ready)?.draft?.let { draft -> draft.id?.let { onMakeSchedule(draft.accountId, it) } }
            },
            onSaveThenCopy = viewModel::saveThenCopy,
            onDelete = viewModel::delete,
            onChangeEntry = viewModel::changeEntry,
            onChooseCategory = viewModel::chooseCategory,
            onAddCategory = viewModel::addCategory,
            onAddProject = viewModel::addProject,
            onChangeKind = viewModel::changeKind,
            onMakeSplit = viewModel::makeSplit,
            onAddLine = viewModel::addSplitLine,
            onFillRemaining = viewModel::fillRemainingAmount,
            onCopyLine = viewModel::copySplitLine,
            onRemoveLine = viewModel::removeSplitLine,
            onChangeDate = viewModel::changeDate,
            onChangeAccount = viewModel::changeAccount,
            onChangePayee = viewModel::changePayee,
            onChangeStatus = viewModel::changeStatus,
            onChangeSchedule = viewModel::changeSchedule,
        ),
    )
}

class EditorActions(
    val onClose: () -> Unit = {},
    val onSave: (addAnother: Boolean) -> Unit = {},
    val onCopy: () -> Unit = {},
    /** A new schedule from this saved transaction. */
    val onMakeSchedule: () -> Unit = {},
    val onSaveThenCopy: () -> Unit = {},
    val onDelete: () -> Unit = {},
    val onChangeEntry: (Int, (EntryDraft) -> EntryDraft) -> Unit = { _, _ -> },
    val onChooseCategory: (Int, Long?) -> Unit = { _, _ -> },
    val onAddCategory: (Int, String) -> Unit = { _, _ -> },
    val onAddProject: (Int, String) -> Unit = { _, _ -> },
    val onChangeKind: (Int, EntryKind) -> Unit = { _, _ -> },
    val onMakeSplit: () -> Unit = {},
    val onAddLine: () -> Unit = {},
    /** Puts the split's remaining amount into a line. */
    val onFillRemaining: (lineKey: Int?) -> Unit = {},
    val onCopyLine: (Int) -> Unit = {},
    val onRemoveLine: (Int) -> Unit = {},
    val onChangeDate: (LocalDate) -> Unit = {},
    val onChangeAccount: (Long) -> Unit = {},
    val onChangePayee: (String) -> Unit = {},
    val onChangeStatus: (TransactionStatus) -> Unit = {},
    val onChangeSchedule: ((ScheduleDraft) -> ScheduleDraft) -> Unit = {},
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TransactionEditorScreen(state: EditorUiState, actions: EditorActions) {
    var askToDiscard by rememberSaveable { mutableStateOf(false) }
    var askToDelete by rememberSaveable { mutableStateOf(false) }
    var askBeforeCopy by rememberSaveable { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    val ready = state as? EditorUiState.Ready
    val close = { if (ready?.hasChanges == true) askToDiscard = true else actions.onClose() }
    BackHandler(enabled = ready?.hasChanges == true) { askToDiscard = true }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        stringResource(
                            when (ready?.kind) {
                                EditorKind.SCHEDULE -> when (ready.mode) {
                                    EditorMode.EDIT -> R.string.schedule_title_edit
                                    EditorMode.COPY -> R.string.schedule_title_copy
                                    else -> R.string.schedule_title_new
                                }
                                EditorKind.REPETITION -> R.string.schedule_title_enter
                                else -> when (ready?.mode) {
                                    EditorMode.EDIT -> R.string.editor_title_edit
                                    EditorMode.COPY -> R.string.editor_title_copy
                                    else -> R.string.editor_title_new
                                }
                            },
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = close) {
                        Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.editor_close))
                    }
                },
                actions = {
                    if (ready != null) {
                        TextButton(onClick = { actions.onSave(false) }, enabled = !ready.stale) {
                            Text(stringResource(if (ready.mode == EditorMode.COPY) R.string.editor_save_copy else R.string.editor_save))
                        }
                    }
                    if (ready?.mode == EditorMode.EDIT && ready.kind != EditorKind.REPETITION) {
                        Box {
                            IconButton(onClick = { menuOpen = true }) {
                                Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.editor_more))
                            }
                            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.editor_copy)) },
                                    leadingIcon = { Icon(Icons.Filled.ContentCopy, contentDescription = null) },
                                    onClick = {
                                        menuOpen = false
                                        // A copy starts from the saved row, so changes not yet saved need a decision first.
                                        if (ready.hasChanges) askBeforeCopy = true else actions.onCopy()
                                    },
                                )
                                if (ready.kind == EditorKind.TRANSACTION) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.editor_make_schedule)) },
                                        leadingIcon = { Icon(TalarekIcons.Schedules, contentDescription = null) },
                                        onClick = {
                                            menuOpen = false
                                            actions.onMakeSchedule()
                                        },
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.editor_delete), color = MaterialTheme.colorScheme.error) },
                                    leadingIcon = { Icon(Icons.Filled.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
                                    onClick = {
                                        menuOpen = false
                                        askToDelete = true
                                    },
                                )
                            }
                        }
                    }
                },
            )
        },
    ) { padding ->
        if (ready == null) {
            Column(
                Modifier.fillMaxSize().padding(padding),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) { CircularProgressIndicator() }
        } else {
            Column(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()) {
                // The split line open for editing, if any: the remaining amount goes into it.
                var openLine by rememberSaveable { mutableStateOf<Int?>(null) }
                Messages(ready) { actions.onFillRemaining(openLine) }
                EditorForm(ready, actions, openLine, { openLine = it }, Modifier.weight(1f))
            }
        }
    }

    if (askToDiscard) {
        AlertDialog(
            onDismissRequest = { askToDiscard = false },
            text = { Text(stringResource(if (ready?.mode == EditorMode.COPY) R.string.editor_discard_copy_question else R.string.editor_discard_question)) },
            confirmButton = {
                TextButton(onClick = {
                    askToDiscard = false
                    actions.onClose()
                }) { Text(stringResource(R.string.editor_discard)) }
            },
            dismissButton = {
                TextButton(onClick = { askToDiscard = false }) { Text(stringResource(R.string.editor_keep_editing)) }
            },
        )
    }
    if (askBeforeCopy) {
        AlertDialog(
            onDismissRequest = { askBeforeCopy = false },
            text = { Text(stringResource(R.string.editor_copy_unsaved_question)) },
            confirmButton = {
                Column(horizontalAlignment = Alignment.End) {
                    TextButton(onClick = {
                        askBeforeCopy = false
                        actions.onSaveThenCopy()
                    }) { Text(stringResource(R.string.editor_save_and_copy)) }
                    TextButton(onClick = {
                        askBeforeCopy = false
                        actions.onCopy()
                    }) { Text(stringResource(R.string.editor_discard_and_copy)) }
                    TextButton(onClick = { askBeforeCopy = false }) { Text(stringResource(R.string.editor_cancel)) }
                }
            },
        )
    }
    if (askToDelete) {
        AlertDialog(
            onDismissRequest = { askToDelete = false },
            icon = { Icon(Icons.Filled.Delete, contentDescription = null) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(if (ready?.kind == EditorKind.SCHEDULE) R.string.schedule_delete_question else R.string.editor_delete_question))
                    val draft = ready?.draft
                    if (ready?.kind != EditorKind.SCHEDULE && draft != null && (draft.main.kind.isTransfer || draft.lines.any { it.kind.isTransfer })) {
                        Text(stringResource(R.string.editor_delete_transfer_note))
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    askToDelete = false
                    actions.onDelete()
                }) { Text(stringResource(R.string.editor_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { askToDelete = false }) { Text(stringResource(R.string.editor_cancel)) }
            },
        )
    }
}

/** Outside the scrolling form, so that a message cannot be scrolled out of sight, however many lines a split has. */
@Composable
private fun Messages(state: EditorUiState.Ready, onFillRemaining: () -> Unit = {}) {
    // Editing and copying look alike otherwise, and a mix-up would change the wrong row.
    val notice = when {
        state.mode == EditorMode.COPY -> stringResource(R.string.editor_copy_notice)
        state.kind == EditorKind.REPETITION -> stringResource(R.string.schedule_enter_notice)
        else -> null
    }
    if (notice != null) {
        Surface(color = MaterialTheme.colorScheme.tertiaryContainer, modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Filled.Info, contentDescription = null, tint = MaterialTheme.colorScheme.onTertiaryContainer)
                Text(notice, color = MaterialTheme.colorScheme.onTertiaryContainer)
            }
        }
    }
    val account = state.accounts.firstOrNull { it.id == state.draft.accountId }
    val currency = account?.currency()
    val money = { minor: Long -> formatMoney(minor, account?.currencyCode.orEmpty(), account?.exponent ?: 0) }
    val total = currency?.let { linesTotal(state.draft, it) }
    val remaining = currency?.let { remainingToShow(state.draft, it) }?.takeIf { it != 0L }
    val fillHint = stringResource(R.string.editor_fill_remaining)
    val remainingText = remaining?.let { stringResource(R.string.editor_remaining, money(it)) }
    val messages = buildList {
        if (state.stale) add(stringResource(R.string.schedule_enter_stale))
        if (state.saveFailed) add(stringResource(R.string.editor_save_failed))
        if (state.draft.isSplit && total == null) add(stringResource(R.string.editor_total_unknown))
        if (remainingText != null) add(remainingText)
        // Only as the answer to pressing Save. What is wrong may be out of sight further down the form.
        if (state.saveRefused) add(stringResource(R.string.editor_not_saved))
        state.problems.violations
            // The remaining amount says this already, and says by how much.
            .filterNot { it == TransactionViolation.SPLITS_DO_NOT_ADD_UP && remaining != null }
            .forEach { add(ruleText(it)) }
    }
    if (messages.isNotEmpty()) {
        Surface(color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Filled.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.onErrorContainer)
                Column {
                    messages.forEach { message ->
                        if (message == remainingText) {
                            // Tapping the remaining amount puts it into a line.
                            Text(
                                "$message · $fillHint",
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline,
                                modifier = Modifier.clickable(onClick = onFillRemaining),
                            )
                        } else {
                            Text(message, color = MaterialTheme.colorScheme.onErrorContainer)
                        }
                    }
                }
            }
        }
    } else {
        // With no amount typed at the top, what the lines add up to becomes the amount.
        val info = when {
            state.justSaved -> stringResource(R.string.editor_saved)
            state.draft.isSplit && state.draft.main.amountText.isBlank() && total != null -> stringResource(R.string.editor_lines_total, money(total))
            else -> null
        }
        if (info != null) {
            Surface(color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
                Text(info, Modifier.padding(horizontal = 16.dp, vertical = 8.dp), color = MaterialTheme.colorScheme.onSecondaryContainer)
            }
        }
    }
}

@Composable
private fun ruleText(violation: TransactionViolation): String = stringResource(
    when (violation) {
        TransactionViolation.SPLITS_DO_NOT_ADD_UP -> R.string.editor_rule_splits
        TransactionViolation.SPLIT_PARENT_HAS_CATEGORY -> R.string.editor_rule_split_category
        TransactionViolation.SPLIT_PARENT_HAS_TRANSFER -> R.string.editor_rule_split_transfer
        TransactionViolation.TRANSFER_HAS_CATEGORY -> R.string.editor_rule_transfer_category
        TransactionViolation.TRANSFER_TO_SAME_ACCOUNT -> R.string.editor_rule_same_account
        TransactionViolation.TRANSFER_SIGNS_NOT_OPPOSITE -> R.string.editor_rule_signs
        TransactionViolation.TRANSFER_AMOUNTS_DIFFER -> R.string.editor_rule_amounts_differ
    },
)

@Composable
private fun EditorForm(
    state: EditorUiState.Ready,
    actions: EditorActions,
    openLine: Int?,
    onOpenLine: (Int?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val draft = state.draft
    val mainSwitch = @Composable { switchModifier: Modifier ->
        KindSwitch(
            modifier = switchModifier,
            selected = when {
                // A split's own amount is still an expense or an income, so both show as chosen.
                draft.isSplit -> setOf(KindTab.SPLIT, if (draft.main.kind == EntryKind.INCOME) KindTab.INCOME else KindTab.EXPENSE)
                draft.main.kind == EntryKind.EXPENSE -> setOf(KindTab.EXPENSE)
                draft.main.kind == EntryKind.INCOME -> setOf(KindTab.INCOME)
                else -> setOf(KindTab.TRANSFER)
            },
            tabs = KindTab.entries,
            // Transfers in a split belong to its lines, and a split ends when its last line is removed.
            disabled = if (draft.isSplit) setOf(KindTab.TRANSFER, KindTab.SPLIT) else emptySet(),
            onSelect = { tab ->
                when (tab) {
                    // In a split these change only the sign of the amount, and every line stays.
                    KindTab.EXPENSE -> actions.onChangeKind(draft.main.key, EntryKind.EXPENSE)
                    KindTab.INCOME -> actions.onChangeKind(draft.main.key, EntryKind.INCOME)
                    KindTab.TRANSFER -> if (!draft.main.kind.isTransfer) actions.onChangeKind(draft.main.key, EntryKind.TRANSFER_TO)
                    KindTab.SPLIT -> actions.onMakeSplit()
                }
            },
        )
    }
    // One line is open for editing at a time, and a line not seen before has just been added, so it opens.
    var seenLines by remember { mutableStateOf(draft.lines.map { it.key }.toSet()) }
    val newLine = draft.lines.firstOrNull { it.key !in seenLines }?.key
    val shownOpen = newLine ?: openLine
    val justBecameSplit = draft.lines.size == 1 && newLine != null
    LaunchedEffect(draft.lines) {
        if (newLine != null) onOpenLine(newLine)
        seenLines = draft.lines.map { it.key }.toSet()
    }
    val scroll = rememberScrollState()
    // A new row starts at the top of the form, where its kind is chosen.
    LaunchedEffect(state.justSaved) { if (state.justSaved) scroll.scrollTo(0) }
    Column(
        modifier.fillMaxWidth().verticalScroll(scroll).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Editing the whole transaction closes the open split line, so the lines show compact meanwhile.
        val closeLine = Modifier.onFocusChanged { if (it.hasFocus && draft.isSplit) onOpenLine(null) }
        Box(closeLine) { PayeeField(draft.payee, state.payees, actions.onChangePayee) { fieldModifier ->
            DateField(stringResource(R.string.editor_date), draft.date, actions.onChangeDate, fieldModifier)
        } }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AccountField(
                label = stringResource(R.string.editor_account),
                selected = draft.accountId,
                accounts = state.accounts,
                groups = state.accountGroups,
                excluded = null,
                error = null,
                onPick = actions.onChangeAccount,
                modifier = Modifier.weight(1f),
            )
            StatusField(stringResource(R.string.editor_status), draft.status, actions.onChangeStatus, Modifier.weight(1f))
        }
        if (draft.isSplit) {
            val account = state.accounts.firstOrNull { it.id == draft.accountId }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AmountField(
                    label = stringResource(if (draft.main.kind == EntryKind.INCOME) R.string.editor_amount_income else R.string.editor_amount_expense),
                    text = draft.main.amountText,
                    currencyCode = account?.currencyCode.orEmpty(),
                    problem = state.problems.fields[draft.main.key to DraftField.AMOUNT],
                    onChange = { text -> actions.onChangeEntry(draft.main.key) { it.copy(amountText = text) } },
                    modifier = Modifier.weight(1f).then(closeLine),
                    // The full amount comes first, so it gets the cursor if it is still missing.
                    focus = remember { draft.main.amountText.isBlank() },
                )
                mainSwitch(Modifier.weight(1f))
            }
            draft.lines.forEach { line ->
                key(line.key) {
                    if (line.key == shownOpen) {
                        OpenLine(
                            line,
                            state,
                            actions,
                            // The cursor goes where a value is still missing, and the amount at the top comes first.
                            focusAmount = remember { line.amountText.isBlank() && !(justBecameSplit && draft.main.amountText.isBlank()) },
                            onDone = { onOpenLine(null) },
                        )
                    } else {
                        ClosedLine(line, state) { onOpenLine(line.key) }
                    }
                }
            }
            OutlinedButton(onClick = actions.onAddLine, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.editor_add_line))
            }
        } else {
            EntryFields(
                draft.main,
                state,
                actions,
                focusAmount = state.mode == EditorMode.NEW && state.kind != EditorKind.REPETITION,
                focusToken = state.newRowNumber,
                kindSwitch = mainSwitch,
            )
        }
        MemoField(draft.main.memo, state.memos) { memo -> actions.onChangeEntry(draft.main.key) { it.copy(memo = memo) } }
        state.schedule?.let { ScheduleSection(it, state.scheduleProblems, draft.date, actions.onChangeSchedule) }
        if (state.mode != EditorMode.EDIT && state.kind == EditorKind.TRANSACTION) {
            OutlinedButton(onClick = { actions.onSave(true) }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.editor_save_and_new))
            }
        }
    }
}

private fun previewAccount(id: Long, name: String, code: String) = AccountOverviewRow(id, 0, false, name, "Bank", code, 2, 0)

private val previewAccounts = listOf(previewAccount(1, "Checking", "PLN"), previewAccount(2, "Savings", "PLN"), previewAccount(3, "Travel", "EUR"))

private val previewCategories = listOf(Choice(1, "Food"), Choice(2, "Food: Snacks", parentId = 1, shortLabel = "Snacks"), Choice(3, "Household"))

internal val previewEditorExpense = EditorUiState.Ready(
    mode = EditorMode.NEW,
    draft = TransactionDraft(
        date = LocalDate.of(2026, 3, 15),
        accountId = 1,
        payee = "Corner shop",
        main = EntryDraft(key = 0, amountText = "12.50", categoryId = 2, memo = "Weekly"),
    ),
    accounts = previewAccounts,
    categories = previewCategories,
    projects = listOf(Choice(1, "Holiday")),
    payees = listOf("Corner shop"),
)

internal val previewEditorSplit = previewEditorExpense.copy(
    mode = EditorMode.EDIT,
    categoryColors = mapOf(1L to 0xFF2E7D32.toInt(), 3L to 0xFFEF6C00.toInt()),
    draft = previewEditorExpense.draft.copy(
        id = 9,
        main = EntryDraft(key = 0, amountText = "100.00", memo = "Weekly"),
        lines = listOf(
            EntryDraft(key = 1, amountText = "30.00", categoryId = 1),
            EntryDraft(key = 2, kind = EntryKind.TRANSFER_TO, amountText = "40.00", targetAccountId = 3, targetAmountText = "9.00"),
            EntryDraft(key = 3, categoryId = 3),
        ),
    ),
)

internal val previewEditorProblems = previewEditorExpense.copy(
    draft = previewEditorExpense.draft.copy(main = EntryDraft(key = 0, kind = EntryKind.TRANSFER_TO, amountText = "1.234")),
    problems = DraftProblems(
        fields = mapOf(
            (0 to DraftField.AMOUNT) to FieldProblem.TOO_MANY_DECIMALS,
            (0 to DraftField.TARGET_ACCOUNT) to FieldProblem.REQUIRED,
        ),
        violations = setOf(TransactionViolation.TRANSFER_SIGNS_NOT_OPPOSITE),
    ),
    saveRefused = true,
)

@Preview
@Composable
private fun EditorPreview() {
    TalarekTheme(dynamicColor = false) { TransactionEditorScreen(previewEditorExpense, EditorActions()) }
}

/** A day and month only, in the language's own order. */
internal val shortDate: java.time.format.DateTimeFormatter
    get() = java.time.format.DateTimeFormatter.ofPattern(android.text.format.DateFormat.getBestDateTimePattern(java.util.Locale.getDefault(), "d MMM"))
