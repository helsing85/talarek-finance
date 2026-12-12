package app.helsing85.finance.feature.transactions

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.helsing85.finance.core.model.AccountPickGroup
import app.helsing85.finance.core.model.AccountPicking
import app.helsing85.finance.core.data.toPick
import app.helsing85.finance.core.designsystem.accountChoices
import app.helsing85.finance.core.data.DraftField
import app.helsing85.finance.core.data.EntryDraft
import app.helsing85.finance.core.data.EntryKind
import app.helsing85.finance.core.data.FieldProblem
import app.helsing85.finance.core.data.currency
import app.helsing85.finance.core.data.otherAmountAt
import app.helsing85.finance.core.data.rateBetween
import app.helsing85.finance.core.data.splitPath
import app.helsing85.finance.core.database.AccountOverviewRow
import app.helsing85.finance.core.designsystem.CalculatorButton
import app.helsing85.finance.core.designsystem.CalculatorDialog
import app.helsing85.finance.core.designsystem.Choice
import app.helsing85.finance.core.designsystem.ChoiceDialog
import app.helsing85.finance.core.designsystem.NumberTextField
import app.helsing85.finance.core.designsystem.PickerField
import app.helsing85.finance.core.domain.invertRate
import app.helsing85.finance.core.domain.parseRate
import app.helsing85.finance.core.domain.typedDecimal
import app.helsing85.finance.core.model.CurrencyCode

// The editor's fields: amounts, payee and memo with their suggestions, the account and choice pickers, and the
// fields of one entry (the whole transaction or one split line).

/** Free text with suggestions from earlier memos, as for payees. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun MemoField(memo: String, memos: List<String>, onChange: (String) -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val suggestions = remember(memo, memos, focused) { if (focused) suggestionsFor(memo, memos) else emptyList() }
    // This field is low on the form, so its suggestions could open underneath the keyboard.
    val inView = remember { BringIntoViewRequester() }
    LaunchedEffect(suggestions.isNotEmpty()) {
        if (suggestions.isNotEmpty()) {
            withFrameNanos {}
            inView.bringIntoView()
        }
    }
    Column(Modifier.bringIntoViewRequester(inView)) {
        OutlinedTextField(
            value = memo,
            onValueChange = onChange,
            label = { Text(stringResource(R.string.editor_memo)) },
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            modifier = Modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused },
        )
        SuggestionChips(suggestions, onChange)
    }
}

/**
 * The other account's amount beside a transfer's exchange rate, of the other account's currency for one unit of this
 * one's. The field always shows the rate: typing one fills in the other amount ([onRate]), changing this amount keeps
 * the rate and fills in the other amount again, and typing the other amount changes the rate (done by the caller).
 */
@Composable
private fun RateRow(
    entry: EntryDraft,
    own: AccountOverviewRow,
    target: AccountOverviewRow,
    rateText: String,
    onRate: (String) -> Unit,
    otherAmount: @Composable (Modifier) -> Unit,
) {
    LaunchedEffect(entry.amountText) { if (rateText.isNotBlank()) onRate(rateText) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        otherAmount(Modifier.weight(1f))
        NumberTextField(
            value = rateText,
            onValueChange = onRate,
            label = { Text(stringResource(R.string.editor_rate, own.currencyCode, target.currencyCode), maxLines = 1) },
            isError = rateText.isNotBlank() && parseRate(rateText) == null,
            modifier = Modifier.weight(1f),
        )
    }
}

/** The newest stored rate: its date on the left, and both ways round in the same form, "1 PLN = 0.232558 EUR". */
@Composable
private fun SuggestedRate(suggested: app.helsing85.finance.core.domain.report.RateOn, own: String, target: String, modifier: Modifier, onUse: () -> Unit) {
    // Four decimals to read, so both lines fit beside the buttons; a tap types the rate in full.
    val shown = suggested.rate.setScale(4, java.math.RoundingMode.HALF_UP).stripTrailingZeros()
    val inverse = invertRate(suggested.rate)?.setScale(4, java.math.RoundingMode.HALF_UP)?.stripTrailingZeros()
    val color = MaterialTheme.colorScheme.primary
    Row(
        modifier.clickable(onClick = onUse).padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(shortDate.format(suggested.date), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Column(horizontalAlignment = Alignment.End) {
            Text(
                stringResource(R.string.editor_rate_line, own, typedDecimal(shown), target),
                style = MaterialTheme.typography.labelSmall,
                color = color,
                textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline,
                maxLines = 1,
            )
            if (inverse != null) {
                Text(
                    stringResource(R.string.editor_rate_line, target, typedDecimal(inverse), own),
                    style = MaterialTheme.typography.labelSmall,
                    color = color,
                    textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline,
                    maxLines = 1,
                )
            }
        }
    }
}

/** The amount and its kind, where the money goes, and the project, for the whole transaction or for one split line. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EntryFields(
    entry: EntryDraft,
    state: EditorUiState.Ready,
    actions: EditorActions,
    focusAmount: Boolean = false,
    focusToken: Int = 0,
    /** Takes the modifier that gives it half the row, as the fields below have. */
    kindSwitch: @Composable (Modifier) -> Unit,
) {
    val own = state.accounts.firstOrNull { it.id == state.draft.accountId }
    val target = state.accounts.firstOrNull { it.id == entry.targetAccountId }
    val fields = state.problems.fields
    val crossCurrency = entry.kind.isTransfer && target != null && target.currencyCode != own?.currencyCode
    val change = { transform: (EntryDraft) -> EntryDraft -> actions.onChangeEntry(entry.key, transform) }

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        AmountField(
            label = remainingLabel(entry, state) ?: stringResource(
                when {
                    crossCurrency -> R.string.editor_amount_sent
                    entry.kind.isTransfer -> R.string.editor_amount_transfer
                    entry.kind == EntryKind.INCOME -> R.string.editor_amount_income
                    else -> R.string.editor_amount_expense
                },
            ),
            text = entry.amountText,
            currencyCode = own?.currencyCode.orEmpty(),
            problem = fields[entry.key to DraftField.AMOUNT],
            onChange = { text -> change { it.copy(amountText = text) } },
            modifier = Modifier.weight(1f),
            focus = focusAmount,
            focusToken = focusToken,
        )
        kindSwitch(Modifier.weight(1f))
    }
    if (entry.kind.isTransfer) {
        // The rate is never stored, only the two amounts, so it starts as the rate they make. It is kept here so that the
        // suggested rate beside the buttons, and the other amount, can change it.
        val madeRate = { amount: String, other: String ->
            if (own != null && target != null) rateBetween(amount, other, own.currency(), target.currency())?.let(::typedDecimal) else null
        }
        var rateText by rememberSaveable(entry.key, target?.id) { mutableStateOf(madeRate(entry.amountText, entry.targetAmountText).orEmpty()) }
        val fillRate = { rate: String ->
            if (own != null && target != null) {
                otherAmountAt(entry.amountText, rate, own.currency(), target.currency())?.let { other -> change { it.copy(targetAmountText = other) } }
            }
        }
        val suggested = if (crossCurrency && own != null) {
            state.rates?.latest(CurrencyCode(own.currencyCode), CurrencyCode(target.currencyCode), state.draft.date)
        } else {
            null
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            FilterChip(
                selected = entry.kind == EntryKind.TRANSFER_TO,
                onClick = { actions.onChangeKind(entry.key, EntryKind.TRANSFER_TO) },
                label = { Text(stringResource(R.string.editor_send_to)) },
            )
            FilterChip(
                selected = entry.kind == EntryKind.TRANSFER_FROM,
                onClick = { actions.onChangeKind(entry.key, EntryKind.TRANSFER_FROM) },
                label = { Text(stringResource(R.string.editor_receive_from)) },
            )
            // The newest stored rate, beside the buttons where there is room; a tap types it, and it stays as reference.
            if (suggested != null && own != null && target != null) {
                SuggestedRate(suggested, own.currencyCode, target.currencyCode, Modifier.weight(1f)) {
                    val text = typedDecimal(suggested.rate)
                    rateText = text
                    fillRate(text)
                }
            }
        }
        if (crossCurrency && own != null) {
            RateRow(entry, own, target, rateText, { rateText = it; fillRate(it) }) { fieldModifier ->
                AmountField(
                    label = stringResource(if (entry.kind == EntryKind.TRANSFER_TO) R.string.editor_amount_received else R.string.editor_amount_sent),
                    text = entry.targetAmountText,
                    currencyCode = target.currencyCode,
                    problem = fields[entry.key to DraftField.TARGET_AMOUNT],
                    onChange = { text ->
                        change { it.copy(targetAmountText = text) }
                        // The other amount typed by hand gives the rate.
                        madeRate(entry.amountText, text)?.let { rateText = it }
                    },
                    modifier = fieldModifier,
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AccountField(
                label = stringResource(if (entry.kind == EntryKind.TRANSFER_TO) R.string.editor_to_account else R.string.editor_from_account),
                selected = entry.targetAccountId,
                accounts = state.accounts,
                groups = state.accountGroups,
                excluded = state.draft.accountId,
                error = fields[entry.key to DraftField.TARGET_ACCOUNT],
                onPick = { id -> change { it.copy(targetAccountId = id) } },
                modifier = Modifier.weight(1f),
            )
            StatusField(stringResource(R.string.editor_other_side_status), entry.targetStatus, { status ->
                change { it.copy(targetStatus = status) }
            }, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ChoiceField(
                stringResource(R.string.editor_project),
                entry.projectId,
                state.projects,
                Modifier.weight(1f),
                onAdd = { actions.onAddProject(entry.key, it) },
            ) { id -> change { it.copy(projectId = id) } }
            Spacer(Modifier.weight(1f))
        }
    } else {
        val auto = state.autoCategories[entry.key]
        val autoText = auto?.let { autoCategoryText(it) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ChoiceField(
                stringResource(R.string.editor_category),
                entry.categoryId,
                state.categories,
                Modifier.weight(1f),
                marked = autoText,
                onAdd = { actions.onAddCategory(entry.key, it) },
            ) { actions.onChooseCategory(entry.key, it) }
            ChoiceField(
                stringResource(R.string.editor_project),
                entry.projectId,
                state.projects,
                Modifier.weight(1f),
                onAdd = { actions.onAddProject(entry.key, it) },
            ) { id -> change { it.copy(projectId = id) } }
        }
    }
}

@Composable
private fun autoCategoryText(source: CategorySource): String = stringResource(
    when (source) {
        CategorySource.PAYEE -> R.string.editor_auto_from_payee
        CategorySource.MEMO -> R.string.editor_auto_from_memo
    },
)

@Composable
internal fun AmountField(
    label: String,
    text: String,
    currencyCode: String,
    problem: FieldProblem?,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    focus: Boolean = false,
    focusToken: Int = 0,
) {
    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(focus, focusToken) {
        if (focus) {
            focusRequester.requestFocus()
            // The field may already have the cursor with the keyboard closed, and then focus alone would not open it.
            keyboard?.show()
        }
    }
    var calculating by rememberSaveable { mutableStateOf(false) }
    NumberTextField(
        value = text,
        onValueChange = onChange,
        label = { Text(label) },
        suffix = { Text(currencyCode) },
        // The calculator, as on the old app's amount fields; its result replaces the amount.
        trailingIcon = { CalculatorButton { calculating = true } },
        isError = problem != null,
        supportingText = problem?.let { { Text(problemText(it)) } },
        modifier = modifier.focusRequester(focusRequester),
    )
    if (calculating) {
        CalculatorDialog(
            initial = text,
            currencyCode = currencyCode,
            onResult = {
                calculating = false
                onChange(it)
            },
            onDismiss = { calculating = false },
        )
    }
}

@Composable
internal fun problemText(problem: FieldProblem): String = stringResource(
    when (problem) {
        FieldProblem.REQUIRED -> R.string.editor_required
        FieldProblem.NOT_A_NUMBER -> R.string.editor_not_a_number
        FieldProblem.TOO_MANY_DECIMALS -> R.string.editor_too_many_decimals
        FieldProblem.TOO_LARGE -> R.string.editor_too_large
    },
)

/** Earlier entries holding [text], most recently used first, those starting with it ahead of the rest. */
private fun suggestionsFor(text: String, history: List<String>): List<String> {
    val typed = text.trim()
    if (typed.isEmpty()) return emptyList()
    return history.filter { it.contains(typed, ignoreCase = true) && !it.equals(typed, ignoreCase = true) }
        .sortedBy { !it.startsWith(typed, ignoreCase = true) }
        .take(MAX_SUGGESTIONS)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SuggestionChips(suggestions: List<String>, onPick: (String) -> Unit) {
    if (suggestions.isEmpty()) return
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        suggestions.forEach { suggestion ->
            AssistChip(
                onClick = { onPick(suggestion) },
                label = { Text(suggestion, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            )
        }
    }
}

/** Free text with suggestions from earlier payees, and room beside it for a field of a third of the width. */
@Composable
internal fun PayeeField(payee: String, payees: List<String>, onChange: (String) -> Unit, beside: @Composable (Modifier) -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val suggestions = remember(payee, payees, focused) { if (focused) suggestionsFor(payee, payees) else emptyList() }
    Column {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = payee,
                onValueChange = onChange,
                label = { Text(stringResource(R.string.editor_payee)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.weight(PAYEE_WEIGHT).onFocusChanged { focused = it.isFocused },
            )
            // A text field keeps room above its box for the label, so this lines up with the box.
            beside(Modifier.weight(1f).padding(top = 8.dp))
        }
        SuggestionChips(suggestions, onChange)
    }
}

/** Closed accounts cannot be chosen, unless one is already in use. */
@Composable
internal fun AccountField(
    label: String,
    selected: Long?,
    accounts: List<AccountOverviewRow>,
    excluded: Long?,
    error: FieldProblem?,
    onPick: (Long) -> Unit,
    modifier: Modifier = Modifier,
    groups: List<AccountPickGroup> = emptyList(),
) {
    var open by rememberSaveable { mutableStateOf(false) }
    val account = accounts.firstOrNull { it.id == selected }
    val value = account?.name ?: if (selected == null) stringResource(R.string.editor_choose_account) else ""
    PickerField(label, value, modifier, error?.let { problemText(it) }) { open = true }
    if (open) {
        ChoiceDialog(
            title = label,
            options = accountChoices(AccountPicking(accounts.filter { (!it.closed || it.id == selected) && it.id != excluded }.map { it.toPick() }, groups)),
            noneLabel = null,
            onPick = {
                open = false
                if (it != null) onPick(it)
            },
            onDismiss = { open = false },
        )
    }
}

@Composable
private fun ChoiceField(
    label: String,
    selected: Long?,
    options: List<Choice>,
    modifier: Modifier = Modifier,
    marked: String? = null,
    onAdd: (String) -> Unit,
    onPick: (Long?) -> Unit,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    val none = stringResource(R.string.editor_none)
    PickerField(label, options.firstOrNull { it.id == selected }?.label ?: none, modifier, marked = marked) { open = true }
    if (open) {
        ChoiceDialog(
            title = label,
            options = options,
            noneLabel = none,
            onPick = {
                open = false
                onPick(it)
            },
            onDismiss = { open = false },
            selected = selected,
            canAdd = { splitPath(it) != null },
            onAdd = {
                open = false
                onAdd(it)
            },
        )
    }
}

private const val MAX_SUGGESTIONS = 4

/** Wider than the date by this much, which still leaves the date room for a medium-length format. */
private const val PAYEE_WEIGHT = 1.8f
