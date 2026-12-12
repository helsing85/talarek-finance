package app.helsing85.finance.feature.transactions

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.helsing85.finance.core.designsystem.BottomSheet
import app.helsing85.finance.core.designsystem.DateField
import app.helsing85.finance.core.designsystem.MultiChoiceDialog
import app.helsing85.finance.core.designsystem.NumberTextField
import app.helsing85.finance.core.designsystem.accountOptions
import app.helsing85.finance.core.designsystem.statusIcon
import app.helsing85.finance.core.designsystem.statusName
import app.helsing85.finance.core.domain.report.DateRange
import app.helsing85.finance.core.domain.report.ReportPeriod
import app.helsing85.finance.core.model.AccountPicking
import app.helsing85.finance.core.model.TransactionStatus
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.launch

/** The advanced search's choices and what changes them; a payee's or memo's list has none. */
class SearchFiltering(
    val options: SearchOptions,
    /** Whether the account filter is offered: only when searching every account. */
    val withAccounts: Boolean,
    val accounts: AccountPicking = AccountPicking(),
    val onChange: ((SearchOptions) -> SearchOptions) -> Unit = {},
    val onClear: () -> Unit = {},
)

@Composable
private fun fieldName(field: SearchField): String = stringResource(
    when (field) {
        SearchField.PAYEE -> R.string.editor_payee
        SearchField.MEMO -> R.string.editor_memo
        SearchField.CATEGORY -> R.string.editor_category
        SearchField.PROJECT -> R.string.editor_project
    },
)

@Composable
private fun kindName(kind: SearchKind): String = stringResource(
    when (kind) {
        SearchKind.EXPENSE -> R.string.search_kind_expenses
        SearchKind.INCOME -> R.string.search_kind_incomes
        SearchKind.TRANSFER -> R.string.search_kind_transfers
    },
)

/** The date presets, in their chips' order; null is any time. */
private val PERIODS: List<ReportPeriod?> = listOf(null, ReportPeriod.ThisMonth, ReportPeriod.LastMonth, ReportPeriod.ThisYear, ReportPeriod.LastYear)

@Composable
private fun periodName(period: ReportPeriod?): String = stringResource(
    when (period) {
        null -> R.string.search_period_any
        ReportPeriod.ThisMonth -> R.string.search_period_this_month
        ReportPeriod.LastMonth -> R.string.search_period_last_month
        ReportPeriod.ThisYear -> R.string.search_period_this_year
        ReportPeriod.LastYear -> R.string.search_period_last_year
        else -> R.string.search_period_custom
    },
)

/** A chip's words for the period: a preset's name, or chosen dates as they are. */
@Composable
private fun periodLabel(period: ReportPeriod): String {
    if (period !is ReportPeriod.Custom) return periodName(period)
    val format = remember { DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT) }
    val range = period.range(LocalDate.now())
    return "${range.start.format(format)} – ${range.end.format(format)}"
}

/** The chosen accounts in words: their names when one or two, otherwise how many; all accounts when none. */
@Composable
private fun accountsLabel(chosen: Set<Long>, picking: AccountPicking): String {
    val names = picking.accounts.filter { it.id in chosen }.map { it.name }
    return when {
        chosen.isEmpty() -> stringResource(R.string.search_accounts_all)
        names.size == chosen.size && names.size <= 2 -> names.joinToString(", ")
        else -> pluralStringResource(R.plurals.search_accounts_count, chosen.size, chosen.size)
    }
}

/** Each filter that is on, as a chip's words and what removes it, in the sheet's order. */
@Composable
private fun activeFilters(filtering: SearchFiltering): List<Pair<String, (SearchOptions) -> SearchOptions>> {
    val options = filtering.options
    val chips = mutableListOf<Pair<String, (SearchOptions) -> SearchOptions>>()
    if (options.limitsFields) {
        chips += SearchField.entries.filter { it in options.fields }.map { fieldName(it) }.joinToString(", ") to { o: SearchOptions -> o.copy(fields = SearchField.entries.toSet()) }
    }
    options.period?.let { chips += periodLabel(it) to { o: SearchOptions -> o.copy(period = null) } }
    if (filtering.withAccounts && options.accounts.isNotEmpty()) {
        chips += accountsLabel(options.accounts, filtering.accounts) to { o: SearchOptions -> o.copy(accounts = emptySet()) }
    }
    if (options.kinds.isNotEmpty()) {
        chips += SearchKind.entries.filter { it in options.kinds }.map { kindName(it) }.joinToString(", ") to { o: SearchOptions -> o.copy(kinds = emptySet()) }
    }
    if (options.limitsAmount) {
        val from = options.amountFrom.trim()
        val to = options.amountTo.trim()
        val label = when {
            from.isNotEmpty() && to.isNotEmpty() -> stringResource(R.string.search_amount_between, from, to)
            from.isNotEmpty() -> stringResource(R.string.search_amount_at_least, from)
            else -> stringResource(R.string.search_amount_at_most, to)
        }
        chips += label to { o: SearchOptions -> o.copy(amountFrom = "", amountTo = "") }
    }
    if (options.statuses.isNotEmpty()) {
        chips += TransactionStatus.entries.filter { it in options.statuses }.map { statusName(it) }.joinToString(", ") to { o: SearchOptions -> o.copy(statuses = emptySet()) }
    }
    return chips
}

/**
 * The filters that are on, one sideways row under the search field: a tap on a chip opens the filters, its × removes
 * that filter, and Clear all at the end removes them all. Nothing shows while no filter is on.
 */
@Composable
internal fun ActiveFilterChips(filtering: SearchFiltering, onOpen: () -> Unit) {
    val chips = activeFilters(filtering)
    if (chips.isEmpty()) return
    LazyRow(Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(chips, key = { it.first }) { (label, remove) ->
            InputChip(
                selected = true,
                onClick = onOpen,
                label = { Text(label, maxLines = 1) },
                trailingIcon = {
                    Icon(
                        Icons.Filled.Close,
                        contentDescription = stringResource(R.string.search_remove_filter, label),
                        modifier = Modifier.size(18.dp).clickable { filtering.onChange(remove) },
                    )
                },
            )
        }
        item { AssistChip(onClick = filtering.onClear, label = { Text(stringResource(R.string.search_clear_all)) }) }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 8.dp))
}

/**
 * Every filter of the search, in a sheet, the likeliest first: where words are looked for (beside the words), the
 * date, the accounts (only when searching every account), the kind, the amount (after the kind its help names) and
 * the status. Changes apply at once; [count] is how many results they give, null when there is nothing to search for
 * yet. The buttons stay in view below the filters.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SearchFiltersSheet(filtering: SearchFiltering, count: Int?, onDismiss: () -> Unit) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val close: () -> Unit = { scope.launch { sheetState.hide() }.invokeOnCompletion { onDismiss() } }
    var pickingAccounts by remember { mutableStateOf(false) }
    BottomSheet(onDismiss, sheetState, footer = { SearchFiltersButtons(filtering, count, onShow = close) }) {
        SearchFiltersContent(filtering) { pickingAccounts = true }
    }
    if (pickingAccounts) {
        MultiChoiceDialog(
            stringResource(R.string.search_accounts),
            accountOptions(filtering.accounts),
            filtering.options.accounts.map { it.toString() }.toSet(),
            clearLabel = stringResource(R.string.search_accounts_all),
            onDismiss = { pickingAccounts = false },
        ) { keys ->
            pickingAccounts = false
            filtering.onChange { it.copy(accounts = keys.mapNotNull(String::toLongOrNull).toSet()) }
        }
    }
}

/** The filters of the sheet, without its window and buttons, so that screenshots can show them. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SearchFiltersContent(filtering: SearchFiltering, onPickAccounts: () -> Unit) {
    val options = filtering.options
    val change = filtering.onChange
    Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.search_filters), style = MaterialTheme.typography.titleLarge)

        SectionTitle(stringResource(R.string.search_look_in))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SearchField.entries.forEach { field ->
                FilterChip(
                    selected = field in options.fields,
                    // The last field on stays on, or words would be looked for nowhere.
                    onClick = { change { o -> (if (field in o.fields) o.fields - field else o.fields + field).let { if (it.isEmpty()) o else o.copy(fields = it) } } },
                    label = { Text(fieldName(field)) },
                )
            }
        }

        SectionTitle(stringResource(R.string.search_date))
        PeriodChooser(options.period) { period -> change { it.copy(period = period) } }

        if (filtering.withAccounts) {
            SectionTitle(stringResource(R.string.search_accounts))
            // One chip, as the other filters are chips: the accounts chosen, and a tap opens the list to choose them.
            FilterChip(
                selected = options.accounts.isNotEmpty(),
                onClick = onPickAccounts,
                label = { Text(accountsLabel(options.accounts, filtering.accounts), maxLines = 1) },
                trailingIcon = { Icon(Icons.Filled.ArrowDropDown, contentDescription = null, modifier = Modifier.size(FilterChipDefaults.IconSize)) },
            )
        }

        SectionTitle(stringResource(R.string.search_kind))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SearchKind.entries.forEach { kind ->
                FilterChip(
                    selected = kind in options.kinds,
                    onClick = { change { o -> o.copy(kinds = if (kind in o.kinds) o.kinds - kind else o.kinds + kind) } },
                    label = { Text(kindName(kind)) },
                )
            }
        }

        SectionTitle(stringResource(R.string.search_amount))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AmountBound(stringResource(R.string.search_from), options.amountFrom, { text -> change { it.copy(amountFrom = text) } }, Modifier.weight(1f))
            AmountBound(stringResource(R.string.search_to), options.amountTo, { text -> change { it.copy(amountTo = text) } }, Modifier.weight(1f))
        }
        Text(stringResource(R.string.search_amount_help), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

        SectionTitle(stringResource(R.string.search_status))
        // One line scrolled sideways, as the date presets, each with the icon the editor's status switch shows.
        LazyRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(TransactionStatus.entries) { status ->
                FilterChip(
                    selected = status in options.statuses,
                    onClick = { change { o -> o.copy(statuses = if (status in o.statuses) o.statuses - status else o.statuses + status) } },
                    label = { Text(statusName(status)) },
                    leadingIcon = {
                        Icon(
                            statusIcon(status),
                            contentDescription = null,
                            tint = if (status == TransactionStatus.RECONCILED) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(FilterChipDefaults.IconSize),
                        )
                    },
                )
            }
        }
    }
}

/** The sheet's buttons, kept in view below the filters: Clear all, and Show with the number of results. */
@Composable
internal fun SearchFiltersButtons(filtering: SearchFiltering, count: Int?, onShow: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextButton(onClick = filtering.onClear) { Text(stringResource(R.string.search_clear_all)) }
        Button(onClick = onShow) { Text(count?.let { stringResource(R.string.search_show, it) } ?: stringResource(R.string.search_done)) }
    }
}

@Composable
private fun AmountBound(label: String, text: String, onChange: (String) -> Unit, modifier: Modifier) {
    val bad = badBound(text)
    NumberTextField(
        value = text,
        onValueChange = onChange,
        label = { Text(label) },
        isError = bad,
        supportingText = if (bad) ({ Text(stringResource(R.string.search_amount_bad)) }) else null,
        modifier = modifier,
    )
}

/**
 * The date presets as one sideways row of chips, as on Report settings, with From and To below once a period is
 * chosen. Changing a date makes the dates chosen ones; Chosen dates starts from the period shown, or the last 30 days.
 */
@Composable
private fun PeriodChooser(period: ReportPeriod?, onChange: (ReportPeriod?) -> Unit) {
    val today = LocalDate.now()
    val selected = PERIODS.indexOf(period).takeIf { it >= 0 } ?: PERIODS.size
    val chips = rememberLazyListState(initialFirstVisibleItemIndex = (selected - 1).coerceAtLeast(0))
    LazyRow(Modifier.fillMaxWidth(), chips, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(PERIODS.size + 1) { index ->
            val preset = PERIODS.getOrNull(index)
            val custom = index == PERIODS.size
            FilterChip(
                selected = index == selected,
                onClick = {
                    onChange(if (custom) ReportPeriod.Custom(period?.range(today) ?: DateRange(today.minusDays(29), today)) else preset)
                },
                label = { Text(if (custom) stringResource(R.string.search_period_custom) else periodName(preset)) },
            )
        }
    }
    if (period != null) {
        val dates = period.range(today)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            DateField(stringResource(R.string.search_from), dates.start, { start ->
                onChange(ReportPeriod.Custom(DateRange(start, maxOf(start, dates.end))))
            }, Modifier.weight(1f))
            DateField(stringResource(R.string.search_to), dates.end, { end ->
                onChange(ReportPeriod.Custom(DateRange(minOf(end, dates.start), end)))
            }, Modifier.weight(1f))
        }
    }
}
