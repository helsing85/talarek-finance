package app.helsing85.finance.feature.reports.budgets

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.helsing85.finance.core.data.ReportLabel
import app.helsing85.finance.core.data.ReportLabels
import app.helsing85.finance.core.designsystem.ChoiceSheet
import app.helsing85.finance.core.designsystem.DateField
import app.helsing85.finance.core.designsystem.labelInGapAbove
import app.helsing85.finance.core.designsystem.currencyName
import app.helsing85.finance.core.designsystem.NumberTextField
import app.helsing85.finance.core.designsystem.PickerField
import app.helsing85.finance.core.domain.report.Choice
import app.helsing85.finance.core.model.AccountId
import app.helsing85.finance.core.model.CategoryId
import app.helsing85.finance.core.model.ProjectId
import app.helsing85.finance.core.designsystem.MultiChoiceDialog
import app.helsing85.finance.feature.reports.orNames
import app.helsing85.finance.feature.reports.NONE_KEY
import app.helsing85.finance.core.designsystem.accountOptions
import app.helsing85.finance.feature.reports.R
import app.helsing85.finance.feature.reports.treeOptions

class BudgetEditorActions(
    val onBack: () -> Unit = {},
    val onChange: ((BudgetDraft) -> BudgetDraft) -> Unit = {},
    val onSave: () -> Unit = {},
    val onDelete: () -> Unit = {},
)

@Composable
fun BudgetEditorRoute(key: BudgetEditorRouteKey, onClose: () -> Unit) {
    val viewModel = hiltViewModel<BudgetEditorViewModel, BudgetEditorViewModel.Factory>(key = key.toString()) { it.create(key.budgetId) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(state.done) { if (state.done) onClose() }
    BudgetEditorScreen(state, BudgetEditorActions(onClose, viewModel::change, viewModel::save, viewModel::delete))
}

private enum class Picking { CURRENCY, UNIT, END, ACCOUNTS, CATEGORIES, PROJECTS }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BudgetEditorScreen(state: BudgetEditorUiState, actions: BudgetEditorActions) {
    val draft = state.draft
    var picking by rememberSaveable { mutableStateOf<Picking?>(null) }
    var askToLeave by rememberSaveable { mutableStateOf(false) }
    var askToDelete by rememberSaveable { mutableStateOf(false) }
    val leave = { if (state.changed) askToLeave = true else actions.onBack() }
    BackHandler(onBack = leave)
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(if (draft?.id == null) R.string.budget_new else R.string.budget_edit)) },
                navigationIcon = {
                    IconButton(onClick = leave) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.budgets_back))
                    }
                },
                actions = {
                    if (draft?.id != null) {
                        IconButton(onClick = { askToDelete = true }) {
                            Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.budgets_delete), tint = MaterialTheme.colorScheme.error)
                        }
                    }
                    TextButton(onClick = actions.onSave, enabled = draft != null) { Text(stringResource(R.string.budget_save)) }
                },
            )
        },
    ) { padding ->
        if (draft == null) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            return@Scaffold
        }
        val problems = if (state.showProblems) state.problems else emptySet()
        val texts = DraftProblem.entries.associateWith { problemText(it) }
        fun error(vararg wanted: DraftProblem): String? = wanted.firstOrNull { it in problems }?.let(texts::getValue)
        val change = actions.onChange
        Column(
            Modifier.fillMaxSize().padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val nameError = error(DraftProblem.NAME_BLANK, DraftProblem.NAME_TAKEN)
            OutlinedTextField(
                draft.name,
                { text -> change { it.copy(name = text) } },
                Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.budget_name)) },
                singleLine = true,
                isError = nameError != null,
                supportingText = nameError?.let { { Text(it) } },
            )
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                SegmentedButton(draft.expense, { change { it.copy(expense = true) } }, SegmentedButtonDefaults.itemShape(0, 2)) {
                    Text(stringResource(R.string.budget_expenses))
                }
                SegmentedButton(!draft.expense, { change { it.copy(expense = false) } }, SegmentedButtonDefaults.itemShape(1, 2)) {
                    Text(stringResource(R.string.budget_incomes))
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val amountError = error(DraftProblem.AMOUNT_EMPTY, DraftProblem.AMOUNT_INVALID, DraftProblem.AMOUNT_ZERO)
                NumberTextField(
                    draft.amountText,
                    { text -> change { it.copy(amountText = text) } },
                    Modifier.weight(2f),
                    label = { Text(stringResource(R.string.budget_amount)) },
                    isError = amountError != null,
                    supportingText = amountError?.let { { Text(it) } },
                )
                PickerField(stringResource(R.string.budget_currency), draft.currency.code.value, Modifier.weight(1f).padding(top = 8.dp)) {
                    picking = Picking.CURRENCY
                }
            }
            DateField(stringResource(R.string.budget_start), draft.start, { date -> change { it.copy(start = date) } }, Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val stepError = error(DraftProblem.STEP_INVALID)
                OutlinedTextField(
                    draft.stepText,
                    { text -> change { it.copy(stepText = text) } },
                    Modifier.weight(1f),
                    label = { Text(stringResource(R.string.budget_every)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    isError = stepError != null,
                    supportingText = stepError?.let { { Text(it) } },
                )
                PickerField(stringResource(R.string.budget_unit), unitText(draft.unit), Modifier.weight(2f).padding(top = 8.dp)) {
                    picking = Picking.UNIT
                }
            }
            // Ends and, unless it never does, how: the number of periods or the last period's date, on one line.
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PickerField(stringResource(R.string.budget_ends), endShortText(draft.endKind), Modifier.weight(1f)) { picking = Picking.END }
                when (draft.endKind) {
                    EndKind.NEVER -> Unit
                    EndKind.AFTER -> {
                        val countError = error(DraftProblem.COUNT_INVALID)
                        OutlinedTextField(
                            draft.countText,
                            { text -> change { it.copy(countText = text) } },
                            // Its label hangs into the gap above, so the line stays where it is for every end.
                            Modifier.weight(1f).labelInGapAbove(),
                            label = { Text(stringResource(R.string.budget_periods)) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            isError = countError != null,
                            supportingText = countError?.let { { Text(it) } },
                        )
                    }
                    EndKind.ON -> DateField(stringResource(R.string.budget_end_date), draft.endDate, { date -> change { it.copy(endDate = date) } }, Modifier.weight(1f))
                }
            }
            Text(stringResource(R.string.budget_counts), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
            val all = stringResource(R.string.budget_all)
            val none = stringResource(R.string.budget_none)
            // One chosen item shows its name, more show how many, as in Report settings.
            val context = LocalContext.current
            val many = { count: Int -> context.getString(R.string.report_parameter_count, count) }
            PickerField(stringResource(R.string.budget_accounts), chosenText(accountNames(draft, state.labels), all, many), Modifier.fillMaxWidth()) {
                picking = Picking.ACCOUNTS
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PickerField(
                    stringResource(R.string.budget_categories),
                    chosenText(treeNames(draft.categories.map { it.id.value }, draft.noCategory, state.labels.categories, none), all, many),
                    Modifier.weight(1f),
                ) { picking = Picking.CATEGORIES }
                PickerField(
                    stringResource(R.string.budget_projects),
                    chosenText(treeNames(draft.projects.map { it.id.value }, draft.noProject, state.labels.projects, none), all, many),
                    Modifier.weight(1f),
                ) { picking = Picking.PROJECTS }
            }
            OutlinedTextField(
                draft.description,
                { text -> change { it.copy(description = text) } },
                Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.budget_description)) },
                minLines = 2,
            )
        }
    }
    if (draft != null) {
        val close = { picking = null }
        when (picking) {
            Picking.CURRENCY -> ChoiceSheet(stringResource(R.string.budget_currency), state.currencies, draft.currency, { it.code.value }, { currency ->
                actions.onChange { it.copy(currency = currency) }
            }, close, hint = { currencyName(it.code.value) })
            Picking.UNIT -> ChoiceSheet(stringResource(R.string.budget_unit), RepeatUnit.entries, draft.unit, { unitText(it) }, { unit ->
                actions.onChange { it.copy(unit = unit) }
            }, close)
            Picking.END -> ChoiceSheet(stringResource(R.string.budget_ends), EndKind.entries, draft.endKind, { endText(it) }, { kind ->
                actions.onChange { it.copy(endKind = kind) }
            }, close)
            Picking.ACCOUNTS -> {
                val options = accountOptions(state.accounts.orNames(state.labels))
                MultiChoiceDialog(stringResource(R.string.budget_accounts), options, draft.accounts.map { it.value.toString() }.toSet(), stringResource(R.string.report_choose_clear), close) { keys ->
                    actions.onChange { it.copy(accounts = keys.mapNotNull(String::toLongOrNull).map(::AccountId).toSet()) }
                }
            }
            Picking.CATEGORIES -> {
                val options = treeOptions(state.labels.categories, stringResource(R.string.budget_no_category))
                MultiChoiceDialog(stringResource(R.string.budget_categories), options, treeKeys(draft.categories.map { it.id.value }, draft.noCategory), stringResource(R.string.report_choose_clear), close) { keys ->
                    actions.onChange { d ->
                        d.copy(categories = choicesOf(keys, d.categories.associate { it.id.value to it.withChildren }, state.labels.categories).map { Choice(CategoryId(it.id), it.withChildren) }.toSet(), noCategory = NONE_KEY in keys)
                    }
                }
            }
            Picking.PROJECTS -> {
                val options = treeOptions(state.labels.projects, stringResource(R.string.budget_no_project))
                MultiChoiceDialog(stringResource(R.string.budget_projects), options, treeKeys(draft.projects.map { it.id.value }, draft.noProject), stringResource(R.string.report_choose_clear), close) { keys ->
                    actions.onChange { d ->
                        d.copy(projects = choicesOf(keys, d.projects.associate { it.id.value to it.withChildren }, state.labels.projects).map { Choice(ProjectId(it.id), it.withChildren) }.toSet(), noProject = NONE_KEY in keys)
                    }
                }
            }
            null -> Unit
        }
    }
    if (askToLeave) {
        AlertDialog(
            onDismissRequest = { askToLeave = false },
            text = { Text(stringResource(R.string.budget_discard_question)) },
            confirmButton = {
                TextButton(onClick = {
                    askToLeave = false
                    actions.onBack()
                }) { Text(stringResource(R.string.budget_discard)) }
            },
            dismissButton = { TextButton(onClick = { askToLeave = false }) { Text(stringResource(R.string.budgets_cancel)) } },
        )
    }
    if (askToDelete && draft != null) {
        AlertDialog(
            onDismissRequest = { askToDelete = false },
            title = { Text(stringResource(R.string.budgets_delete_title, draft.name)) },
            text = { Text(stringResource(R.string.budgets_delete_body)) },
            confirmButton = {
                TextButton(onClick = {
                    askToDelete = false
                    actions.onDelete()
                }) { Text(stringResource(R.string.budgets_delete), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { askToDelete = false }) { Text(stringResource(R.string.budgets_cancel)) } },
        )
    }
}

@Composable
private fun problemText(problem: DraftProblem): String = stringResource(
    when (problem) {
        DraftProblem.NAME_BLANK -> R.string.budget_problem_name_blank
        DraftProblem.NAME_TAKEN -> R.string.budget_problem_name_taken
        DraftProblem.AMOUNT_EMPTY -> R.string.budget_problem_amount_empty
        DraftProblem.AMOUNT_INVALID -> R.string.budget_problem_amount_invalid
        DraftProblem.AMOUNT_ZERO -> R.string.budget_problem_amount_zero
        DraftProblem.STEP_INVALID, DraftProblem.COUNT_INVALID -> R.string.budget_problem_number
    },
)

@Composable
private fun unitText(unit: RepeatUnit): String = stringResource(
    when (unit) {
        RepeatUnit.DAYS -> R.string.budget_unit_days
        RepeatUnit.WEEKS -> R.string.budget_unit_weeks
        RepeatUnit.MONTHS -> R.string.budget_unit_months
    },
)

@Composable
private fun endText(kind: EndKind): String = stringResource(
    when (kind) {
        EndKind.NEVER -> R.string.budget_ends_never
        EndKind.AFTER -> R.string.budget_ends_after
        EndKind.ON -> R.string.budget_ends_on
    },
)

/** The end in a few words, for the half-width field; the field beside it says the rest. */
@Composable
private fun endShortText(kind: EndKind): String = stringResource(
    when (kind) {
        EndKind.NEVER -> R.string.budget_ends_never
        EndKind.AFTER -> R.string.budget_ends_after_short
        EndKind.ON -> R.string.budget_ends_on_short
    },
)

private fun accountNames(draft: BudgetDraft, labels: ReportLabels): List<String> =
    draft.accounts.mapNotNull { labels.accounts[it.value]?.name }.sortedWith(String.CASE_INSENSITIVE_ORDER)

/** [all] for nothing chosen, the name when one is, and [many]'s count when more are. */
internal fun chosenText(names: List<String>, all: String, many: (Int) -> String): String = when (names.size) {
    0 -> all
    1 -> names.single()
    else -> many(names.size)
}

/** Chosen names, [none] first when "none" is chosen. A name unknown here, such as an imported transfers choice, is left out. */
internal fun treeNames(ids: List<Long>, noneChosen: Boolean, labels: Map<Long, ReportLabel>, none: String): List<String> {
    val names = ids.mapNotNull { id ->
        val label = labels[id] ?: return@mapNotNull null
        label.parentId?.let(labels::get)?.let { "${it.name}: ${label.name}" } ?: label.name
    }.sortedWith(String.CASE_INSENSITIVE_ORDER)
    return (if (noneChosen) listOf(none) else emptyList<String>()).plus(names)
}

internal fun treeKeys(ids: List<Long>, noneChosen: Boolean): Set<String> =
    ids.map { it.toString() }.toSet() + if (noneChosen) setOf(NONE_KEY) else emptySet()

/**
 * Chosen keys as choices. One chosen before keeps whether it took its children; a newly chosen top-level item takes
 * them, since choosing a parent means the whole of it. A chosen id this screen does not list stays chosen.
 */
internal fun choicesOf(keys: Set<String>, before: Map<Long, Boolean>, labels: Map<Long, ReportLabel>): List<IdChoice> =
    keys.filter { it != NONE_KEY }.mapNotNull { it.toLongOrNull() }.sorted().map { id ->
        IdChoice(id, before[id] ?: (labels[id]?.parentId == null && id > 0))
    }

internal data class IdChoice(val id: Long, val withChildren: Boolean)
