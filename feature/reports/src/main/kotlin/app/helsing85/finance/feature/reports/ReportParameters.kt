package app.helsing85.finance.feature.reports

import androidx.annotation.StringRes
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.ui.state.ToggleableState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.helsing85.finance.core.model.AccountPicking
import app.helsing85.finance.core.model.PickAccount
import app.helsing85.finance.core.designsystem.MultiChoiceDialog
import app.helsing85.finance.core.designsystem.MultiOption
import app.helsing85.finance.core.designsystem.accountOptions
import app.helsing85.finance.core.data.ReportLabel
import app.helsing85.finance.core.data.ReportLabels
import app.helsing85.finance.core.designsystem.ChoiceSheet
import app.helsing85.finance.core.designsystem.DateField
import app.helsing85.finance.core.designsystem.currencyName
import app.helsing85.finance.core.designsystem.PickerField
import app.helsing85.finance.core.domain.foldForSearch
import app.helsing85.finance.core.domain.report.DateRange
import app.helsing85.finance.core.domain.report.ReportPeriod
import app.helsing85.finance.core.domain.report.ReportType
import app.helsing85.finance.core.domain.report.SignFilter
import app.helsing85.finance.core.domain.report.TransferMode
import java.time.LocalDate

/** The key that stands for "none": no category, no project or no payee. */
const val NONE_KEY = "\u0000none"

/** Categories or projects, each parent followed by its children, with "none" first. */
internal fun treeOptions(labels: Map<Long, ReportLabel>, none: String): List<MultiOption> {
    val children = labels.values.filter { it.parentId != null }.groupBy { it.parentId }
    val top = labels.values.filter { it.parentId == null || it.parentId !in labels }.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
    return listOf(MultiOption(NONE_KEY, none)) + top.flatMap { parent ->
        listOf(MultiOption(parent.id.toString(), parent.name)) +
            children[parent.id].orEmpty().sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
                .map { MultiOption(it.id.toString(), it.name, indented = true) }
    }
}

/** The accounts as given, or, before they are known, by their names alone. */
internal fun AccountPicking.orNames(labels: ReportLabels): AccountPicking = if (accounts.isNotEmpty()) this else
    AccountPicking(labels.accounts.values.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name }).map { PickAccount(it.id, it.name, "") })

/**
 * Chosen tree keys as filter choices. A top-level item takes its children along, since choosing a parent means the
 * whole of it; a child stands alone.
 */
internal fun treeChoices(keys: Set<String>, labels: Map<Long, ReportLabel>): List<ChoiceSpec> =
    keys.filter { it != NONE_KEY }.mapNotNull { it.toLongOrNull() }.sorted().map { id -> ChoiceSpec(id, withChildren = labels[id]?.parentId == null) }

private enum class PeriodKind(val text: Int) {
    THIS_MONTH(R.string.report_period_this_month),
    LAST_MONTH(R.string.report_period_last_month),
    THIS_YEAR(R.string.report_period_this_year),
    LAST_YEAR(R.string.report_period_last_year),
    DAYS(R.string.report_period_days),
    CUSTOM(R.string.report_period_custom),
}

private fun kindOf(period: ReportPeriod) = when (period) {
    ReportPeriod.ThisMonth -> PeriodKind.THIS_MONTH
    ReportPeriod.LastMonth -> PeriodKind.LAST_MONTH
    ReportPeriod.ThisYear -> PeriodKind.THIS_YEAR
    ReportPeriod.LastYear -> PeriodKind.LAST_YEAR
    is ReportPeriod.Days -> PeriodKind.DAYS
    is ReportPeriod.Custom -> PeriodKind.CUSTOM
}

/** The period of [kind], keeping the dates shown now where the kind allows it. */
private fun periodOf(kind: PeriodKind, current: ReportPeriod, today: LocalDate): ReportPeriod = when (kind) {
    PeriodKind.THIS_MONTH -> ReportPeriod.ThisMonth
    PeriodKind.LAST_MONTH -> ReportPeriod.LastMonth
    PeriodKind.THIS_YEAR -> ReportPeriod.ThisYear
    PeriodKind.LAST_YEAR -> ReportPeriod.LastYear
    PeriodKind.DAYS -> current as? ReportPeriod.Days ?: ReportPeriod.Days(-30, 0)
    PeriodKind.CUSTOM -> ReportPeriod.Custom(current.range(today))
}

private enum class FilterKind { ACCOUNTS, CATEGORIES, PROJECTS, PAYEES, CURRENCIES }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReportParametersScreen(
    draft: ReportSpec,
    labels: ReportLabels,
    onChange: (ReportSpec) -> Unit,
    onApply: () -> Unit,
    onCancel: () -> Unit,
    today: LocalDate = LocalDate.now(),
    /** "Show", or "Save" when applying also saves the report, as after a saved report's Edit settings. */
    @StringRes applyLabel: Int = R.string.report_parameters_apply,
    /** The accounts to filter by, under their groups when Settings asks to pick them so. */
    accounts: AccountPicking = AccountPicking(),
) {
    BackHandler(onBack = onCancel)
    var picking by remember { mutableStateOf<String?>(null) }
    var filtering by remember { mutableStateOf<FilterKind?>(null) }
    val period = ReportPeriod.fromCode(draft.period)
    val type = ReportType.fromCode(draft.type)
    val all = stringResource(R.string.report_parameter_all)
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.report_settings)) },
                navigationIcon = {
                    IconButton(onClick = onCancel) { Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.report_parameters_cancel)) }
                },
                actions = { TextButton(onClick = onApply) { Text(stringResource(applyLabel)) } },
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            PickerField(stringResource(R.string.report_parameter_type), stringResource(type.titleRes()), Modifier.fillMaxWidth()) { picking = "type" }
            // The period, one line scrolled sideways: the chip of the period the report keeps is selected. A preset stays
            // relative, so a saved report moves with the calendar; Chosen dates keeps the dates shown below as they are.
            // It opens scrolled to the selected chip, the one before it still showing, so the report's period is in sight.
            val chips = rememberLazyListState(initialFirstVisibleItemIndex = (kindOf(period).ordinal - 1).coerceAtLeast(0))
            LazyRow(Modifier.fillMaxWidth(), chips, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(PeriodKind.entries) { kind ->
                    FilterChip(kindOf(period) == kind, { onChange(draft.copy(period = periodOf(kind, period, today).code)) }, { Text(stringResource(kind.text)) })
                }
            }
            // The dates always show: a preset fills them in, and changing either one makes them the report's own dates.
            val dates = period.range(today)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                DateField(stringResource(R.string.report_period_start), dates.start, { start ->
                    onChange(draft.copy(period = ReportPeriod.Custom(DateRange(start, maxOf(start, dates.end))).code))
                }, Modifier.weight(1f))
                DateField(stringResource(R.string.report_period_end), dates.end, { end ->
                    onChange(draft.copy(period = ReportPeriod.Custom(DateRange(minOf(end, dates.start), end)).code))
                }, Modifier.weight(1f))
            }
            if (period is ReportPeriod.Days) DaysFields(period) { onChange(draft.copy(period = it.code)) }
            val counts = mapOf(
                FilterKind.ACCOUNTS to draft.accounts.size,
                FilterKind.CATEGORIES to draft.categories.size + (if (draft.noCategory) 1 else 0),
                FilterKind.PROJECTS to draft.projects.size + (if (draft.noProject) 1 else 0),
                FilterKind.PAYEES to draft.payees.size,
                FilterKind.CURRENCIES to draft.currencies.size,
            )
            @Composable
            fun filter(kind: FilterKind, modifier: Modifier) {
                val count = counts.getValue(kind)
                PickerField(stringResource(filterTitle(kind)), if (count == 0) all else stringResource(R.string.report_parameter_count, count), modifier) { filtering = kind }
            }
            // Short fields two to a line, each pair about one thing.
            // What counts: the sign and the transfers.
            Pair({
                PickerField(stringResource(R.string.report_parameter_sign), stringResource(signText(SignFilter.fromCode(draft.sign))), it) { picking = "sign" }
            }, {
                PickerField(stringResource(R.string.report_parameter_transfers), stringResource(transferText(draft.transfers)), it) { picking = "transfers" }
            })
            // Currencies: the one the report is shown in, and those of the accounts counted.
            Pair({
                PickerField(stringResource(R.string.report_parameter_currency), draft.currency.orEmpty(), it) { picking = "currency" }
            }, { filter(FilterKind.CURRENCIES, it) })
            // Where the money went and with whom.
            Pair({ filter(FilterKind.ACCOUNTS, it) }, { filter(FilterKind.PAYEES, it) })
            // Choosing categories means nothing when only transfers count, so that field steps aside and Projects takes the line.
            if (draft.transfers == TransferMode.ONLY || draft.transfers == TransferMode.ONLY_OUTSIDE) filter(FilterKind.PROJECTS, Modifier.fillMaxWidth())
            else Pair({ filter(FilterKind.CATEGORIES, it) }, { filter(FilterKind.PROJECTS, it) })
        }
    }
    val close = { picking = null }
    when (picking) {
        "type" -> ChoiceSheet(stringResource(R.string.report_parameter_type), ReportType.entries, type, { stringResource(it.titleRes()) }, icon = { it.icon() }, onPick = { newType ->
            val newPeriod = if (newType.defaultPeriod != type.defaultPeriod && (newType == ReportType.CASH_FLOW || newType == ReportType.MONTHLY)) newType.defaultPeriod.code else draft.period
            onChange(draft.copy(type = newType.code, period = newPeriod))
        }, onDismiss = close)
        "currency" -> ChoiceSheet(stringResource(R.string.report_parameter_currency), labels.currencies, draft.currency, { it }, { code ->
            onChange(draft.copy(currency = code))
        }, close, hint = { currencyName(it) })
        "sign" -> ChoiceSheet(stringResource(R.string.report_parameter_sign), SignFilter.entries, SignFilter.fromCode(draft.sign), { stringResource(signText(it)) }, { sign ->
            onChange(draft.copy(sign = sign.code))
        }, close)
        "transfers" -> ChoiceSheet(stringResource(R.string.report_parameter_transfers), OFFERED_TRANSFER_MODES, draft.transfers, { stringResource(transferText(it)) }, { mode ->
            onChange(draft.copy(transfers = mode))
        }, close, hint = { stringResource(transferHint(it)) })
    }
    val none = stringResource(R.string.report_none)
    val clear = stringResource(R.string.report_choose_clear)
    when (filtering) {
        FilterKind.ACCOUNTS -> MultiChoiceDialog(
            stringResource(R.string.report_parameter_accounts),
            accountOptions(accounts.orNames(labels)),
            draft.accounts.map { it.toString() }.toSet(),
            clearLabel = clear,
            onDismiss = { filtering = null },
        ) { keys -> onChange(draft.copy(accounts = keys.mapNotNull { it.toLongOrNull() }.sorted(), insideAccounts = null)) }
        FilterKind.CATEGORIES -> MultiChoiceDialog(
            stringResource(R.string.report_parameter_categories),
            treeOptions(labels.categories, none),
            draft.categories.map { it.id.toString() }.toSet() + listOfNotNull(NONE_KEY.takeIf { draft.noCategory }),
            clearLabel = clear,
            onDismiss = { filtering = null },
        ) { keys -> onChange(draft.copy(categories = treeChoices(keys, labels.categories), noCategory = NONE_KEY in keys)) }
        FilterKind.PROJECTS -> MultiChoiceDialog(
            stringResource(R.string.report_parameter_projects),
            treeOptions(labels.projects, none),
            draft.projects.map { it.id.toString() }.toSet() + listOfNotNull(NONE_KEY.takeIf { draft.noProject }),
            clearLabel = clear,
            onDismiss = { filtering = null },
        ) { keys -> onChange(draft.copy(projects = treeChoices(keys, labels.projects), noProject = NONE_KEY in keys)) }
        FilterKind.PAYEES -> MultiChoiceDialog(
            stringResource(R.string.report_parameter_payees),
            listOf(MultiOption(NONE_KEY, none)) + labels.payees.map { MultiOption(it, it) },
            draft.payees.map { if (it.isEmpty()) NONE_KEY else it }.toSet(),
            clearLabel = clear,
            onDismiss = { filtering = null },
        ) { keys -> onChange(draft.copy(payees = keys.map { if (it == NONE_KEY) "" else it }.sorted())) }
        FilterKind.CURRENCIES -> MultiChoiceDialog(
            stringResource(R.string.report_parameter_currencies),
            labels.currencies.map { MultiOption(it, it) },
            draft.currencies.toSet(),
            clearLabel = clear,
            onDismiss = { filtering = null },
        ) { keys -> onChange(draft.copy(currencies = keys.sorted(), insideAccounts = null)) }
        null -> Unit
    }
}

private fun signText(sign: SignFilter) = when (sign) {
    SignFilter.ALL -> R.string.report_sign_all
    SignFilter.EXPENSES -> R.string.report_sign_expenses
    SignFilter.INCOMES -> R.string.report_sign_incomes
}

/** Budgets' NEVER is not a report's choice. */
private val OFFERED_TRANSFER_MODES = listOf(TransferMode.INCLUDE, TransferMode.EXCLUDE, TransferMode.ONLY, TransferMode.ONLY_OUTSIDE)

internal fun transferText(mode: TransferMode) = when (mode) {
    TransferMode.INCLUDE -> R.string.report_transfers_include
    TransferMode.EXCLUDE, TransferMode.NEVER -> R.string.report_transfers_exclude
    TransferMode.ONLY -> R.string.report_transfers_only
    TransferMode.ONLY_OUTSIDE -> R.string.report_transfers_only_outside
}

internal fun transferHint(mode: TransferMode) = when (mode) {
    TransferMode.INCLUDE -> R.string.report_transfers_include_hint
    TransferMode.EXCLUDE, TransferMode.NEVER -> R.string.report_transfers_exclude_hint
    TransferMode.ONLY -> R.string.report_transfers_only_hint
    TransferMode.ONLY_OUTSIDE -> R.string.report_transfers_only_outside_hint
}

private fun filterTitle(kind: FilterKind) = when (kind) {
    FilterKind.ACCOUNTS -> R.string.report_parameter_accounts
    FilterKind.CATEGORIES -> R.string.report_parameter_categories
    FilterKind.PROJECTS -> R.string.report_parameter_projects
    FilterKind.PAYEES -> R.string.report_parameter_payees
    FilterKind.CURRENCIES -> R.string.report_parameter_currencies
}

/** Two fields side by side, each half the line. */
@Composable
private fun Pair(first: @Composable (Modifier) -> Unit, second: @Composable (Modifier) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        first(Modifier.weight(1f))
        second(Modifier.weight(1f))
    }
}

/** Two whole numbers of days around today; a field that does not hold a number keeps the last good range. */
@Composable
private fun DaysFields(period: ReportPeriod.Days, onChange: (ReportPeriod.Days) -> Unit) {
    var from by rememberSaveable { mutableStateOf(period.startOffset.toString()) }
    var to by rememberSaveable { mutableStateOf(period.endOffset.toString()) }
    fun update() {
        val start = from.trim().toIntOrNull() ?: return
        val end = to.trim().toIntOrNull() ?: return
        if (start <= end) onChange(ReportPeriod.Days(start, end))
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(
                from, { from = it; update() }, Modifier.weight(1f),
                label = { Text(stringResource(R.string.report_period_days_from)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
            OutlinedTextField(
                to, { to = it; update() }, Modifier.weight(1f),
                label = { Text(stringResource(R.string.report_period_days_to)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
        }
        Text(stringResource(R.string.report_period_days_help), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
