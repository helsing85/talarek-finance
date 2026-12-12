package app.helsing85.finance.feature.reports.budgets

import app.helsing85.finance.core.designsystem.RoomForAddButton
import androidx.compose.material.icons.filled.SwapVert
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import app.helsing85.finance.core.designsystem.BottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.helsing85.finance.core.designsystem.LocalMoneyColors
import app.helsing85.finance.core.designsystem.TalarekIcons
import app.helsing85.finance.core.designsystem.formatMoney
import app.helsing85.finance.core.domain.budget.BudgetView
import app.helsing85.finance.core.domain.report.DateRange
import app.helsing85.finance.core.domain.report.ReportType
import app.helsing85.finance.core.domain.schedule.Repeat
import app.helsing85.finance.feature.reports.ReportSheetHeader
import app.helsing85.finance.feature.reports.ReportTypeAction
import app.helsing85.finance.core.designsystem.SheetAction
import app.helsing85.finance.feature.reports.R
import app.helsing85.finance.feature.reports.ReportSpec
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class BudgetActions(
    val onBack: () -> Unit = {},
    val onAdd: () -> Unit = {},
    val onEdit: (id: Long) -> Unit = {},
    val onDelete: (id: Long) -> Unit = {},
    val onChooseView: (BudgetView) -> Unit = {},
    val onOpenReport: (ReportSpec) -> Unit = {},
)

@Composable
fun BudgetsRoute(
    onBack: () -> Unit,
    onAdd: () -> Unit,
    onEdit: (id: Long) -> Unit,
    onOpenReport: (ReportSpec) -> Unit,
    viewModel: BudgetsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    BudgetsScreen(state, BudgetActions(onBack, onAdd, onEdit, viewModel::delete, viewModel::choose, onOpenReport))
}

@StringRes
internal fun BudgetView.titleRes(): Int = when (this) {
    BudgetView.ALL -> R.string.budgets_view_all
    BudgetView.CURRENT -> R.string.budgets_view_current
    BudgetView.THIS_MONTH -> R.string.budgets_view_this_month
    BudgetView.THIS_YEAR -> R.string.budgets_view_this_year
    BudgetView.LAST_MONTH -> R.string.budgets_view_last_month
    BudgetView.LAST_YEAR -> R.string.budgets_view_last_year
    BudgetView.NEXT_MONTH -> R.string.budgets_view_next_month
    BudgetView.NEXT_YEAR -> R.string.budgets_view_next_year
}

/** The reports a period offers, in the order shown. */
private val PERIOD_REPORTS = listOf(
    ReportType.TRANSACTIONS to R.string.budgets_report_transactions,
    ReportType.BY_CATEGORY to R.string.budgets_report_categories,
    ReportType.BY_SUBCATEGORY to R.string.budgets_report_subcategories,
    ReportType.BY_PROJECT to R.string.budgets_report_projects,
    ReportType.BY_PAYEE to R.string.budgets_report_payees,
    ReportType.BY_ACCOUNT to R.string.budgets_report_accounts,
    ReportType.BY_CURRENCY to R.string.budgets_report_currencies,
    ReportType.EXPENSE_INCOME to R.string.budgets_report_expense_income,
    ReportType.MONTHLY to R.string.budgets_report_monthly,
)

private val dateFormat = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)

internal fun DateRange.text(): String = "${dateFormat.format(start)} – ${dateFormat.format(end)}"

/**
 * Budgets by name, each with the periods the chosen view shows. A tap on a budget's name edits it; a tap on a period
 * opens its reports.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BudgetsScreen(state: BudgetsUiState, actions: BudgetActions) {
    val ready = state as? BudgetsUiState.Ready
    var sheetFor by remember { mutableStateOf<Pair<BudgetCard, PeriodRow>?>(null) }
    var askToDelete by remember { mutableStateOf<BudgetCard?>(null) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.budgets_title)) },
                navigationIcon = {
                    IconButton(onClick = actions.onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.budgets_back))
                    }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = actions.onAdd) {
                Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.budgets_new))
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            // Without budgets there is nothing to choose from.
            if (ready != null && ready.budgetCount > 0) ViewChips(ready.view, actions.onChooseView)
            when {
                ready == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                ready.cards.isEmpty() -> Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                    Text(
                        stringResource(if (ready.budgetCount == 0) R.string.budgets_none else R.string.budgets_none_in_view),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                else -> LazyColumn(Modifier.fillMaxSize()) {
                    ready.cards.forEachIndexed { index, card ->
                        if (index > 0) item(key = "divider-${card.id}") { HorizontalDivider() }
                        item(key = "budget-${card.id}") { BudgetHeader(card) { actions.onEdit(card.id) } }
                        items(card.periods, key = { "period-${card.id}-${it.range.start}" }) { period ->
                            PeriodItem(card, period) { sheetFor = card to period }
                        }
                        if (card.unconverted.isNotEmpty()) {
                            item(key = "unconverted-${card.id}") {
                                Text(
                                    stringResource(R.string.budgets_unconverted, card.unconverted.joinToString(", ")),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                                )
                            }
                        }
                    }
                    item { Spacer(Modifier.height(RoomForAddButton)) }
                }
            }
        }
    }
    sheetFor?.let { (card, period) ->
        PeriodSheet(
            card = card,
            period = period,
            onDismiss = { sheetFor = null },
            onReport = { type -> actions.onOpenReport(card.report(period.range, type)) },
            onEdit = { actions.onEdit(card.id) },
            onDelete = { askToDelete = card },
        )
    }
    askToDelete?.let { card ->
        AlertDialog(
            onDismissRequest = { askToDelete = null },
            title = { Text(stringResource(R.string.budgets_delete_title, card.name)) },
            text = { Text(stringResource(R.string.budgets_delete_body)) },
            confirmButton = {
                TextButton(onClick = {
                    actions.onDelete(card.id)
                    askToDelete = null
                }) { Text(stringResource(R.string.budgets_delete), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { askToDelete = null }) { Text(stringResource(R.string.budgets_cancel)) } },
        )
    }
}

/** The likeliest first, so that they show without scrolling. */
private val VIEW_ORDER = listOf(
    BudgetView.CURRENT, BudgetView.THIS_MONTH, BudgetView.THIS_YEAR,
    BudgetView.LAST_MONTH, BudgetView.LAST_YEAR, BudgetView.NEXT_MONTH, BudgetView.NEXT_YEAR, BudgetView.ALL,
)

/** The views in a row that scrolls sideways, as an account's list has its filters. The chosen one is never cut off. */
@Composable
private fun ViewChips(selected: BudgetView, onChoose: (BudgetView) -> Unit) {
    val row = rememberLazyListState()
    LaunchedEffect(selected) {
        val index = VIEW_ORDER.indexOf(selected)
        val layout = snapshotFlow { row.layoutInfo }.first { it.visibleItemsInfo.isNotEmpty() }
        val chip = layout.visibleItemsInfo.find { it.index == index }
        val end = layout.viewportEndOffset - layout.afterContentPadding
        if (chip == null || chip.offset < 0) {
            row.animateScrollToItem(index)
        } else if (chip.offset + chip.size > end) {
            row.animateScrollBy((chip.offset + chip.size - end).toFloat())
        }
    }
    LazyRow(
        Modifier.fillMaxWidth(),
        state = row,
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(VIEW_ORDER, key = { it.code }) { view ->
            FilterChip(selected = view == selected, onClick = { onChoose(view) }, label = { Text(stringResource(view.titleRes())) })
        }
    }
}

@Composable
internal fun repeatText(repeat: Repeat): String = when (repeat) {
    Repeat.Once -> stringResource(R.string.budgets_once)
    is Repeat.Days -> pluralStringResource(R.plurals.budgets_every_days, repeat.step, repeat.step)
    is Repeat.Weeks -> pluralStringResource(R.plurals.budgets_every_weeks, repeat.step, repeat.step)
    is Repeat.Months -> pluralStringResource(R.plurals.budgets_every_months, repeat.step, repeat.step)
}

@Composable
private fun BudgetHeader(card: BudgetCard, onClick: () -> Unit) {
    val planned = formatMoney(Math.abs(card.plannedMinor), card.currency, card.exponent)
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp)) {
        Text(card.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            stringResource(
                if (card.plannedMinor < 0) R.string.budgets_planned_expenses else R.string.budgets_planned_incomes,
                planned,
                repeatText(card.repeat),
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun PeriodItem(card: BudgetCard, period: PeriodRow, onClick: () -> Unit) {
    val standing = standing(period.actualMinor, card.plannedMinor)
    val money = LocalMoneyColors.current
    val barColor: Color = when {
        standing.over -> MaterialTheme.colorScheme.error
        standing.reached -> money.income
        else -> MaterialTheme.colorScheme.primary
    }
    fun amount(minor: Long) = formatMoney(minor, card.currency, card.exponent)
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp)) {
        // Never cut or overlapped: where the two do not fit on one line, as with a large font, the amount takes its own.
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically) {
            Text(
                period.range.text(),
                Modifier.padding(end = 12.dp),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (period.holdsToday) FontWeight.Bold else null,
            )
            Text(
                amount(standing.shownMinor),
                // Between titleLarge (22), too big for the user, and titleMedium (16), the budget's name.
                style = MaterialTheme.typography.titleLarge.copy(fontSize = 18.sp, lineHeight = 24.sp),
                maxLines = 1,
                softWrap = false,
            )
        }
        LinearProgressIndicator(
            progress = { standing.progress },
            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
            color = barColor,
            strokeCap = StrokeCap.Round,
            drawStopIndicator = {},
        )
        val gap = amount(standing.gapMinor)
        val (text, color) = when {
            card.plannedMinor < 0 && standing.over -> stringResource(R.string.budgets_over, gap) to MaterialTheme.colorScheme.error
            card.plannedMinor < 0 -> stringResource(R.string.budgets_left, gap) to MaterialTheme.colorScheme.onSurfaceVariant
            standing.reached && standing.gapMinor > 0 -> stringResource(R.string.budgets_above, gap) to money.income
            standing.reached -> stringResource(R.string.budgets_reached) to money.income
            else -> stringResource(R.string.budgets_to_go, gap) to MaterialTheme.colorScheme.onSurfaceVariant
        }
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically) {
            Text(text, Modifier.padding(end = 12.dp), style = MaterialTheme.typography.bodyMedium, color = color)
            Text(stringResource(R.string.budgets_of, amount(standing.plannedMinor)), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PeriodSheet(
    card: BudgetCard,
    period: PeriodRow,
    onDismiss: () -> Unit,
    onReport: (ReportType) -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    fun close(then: () -> Unit) {
        scope.launch { sheetState.hide() }.invokeOnCompletion {
            onDismiss()
            then()
        }
    }
    BottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        ReportSheetHeader(card.name, period.range.text())
        PERIOD_REPORTS.forEach { (type, label) -> ReportTypeAction(type, { close { onReport(type) } }, stringResource(label)) }
        HorizontalDivider()
        SheetAction(Icons.Filled.Edit, stringResource(R.string.budgets_edit), { close(onEdit) })
        SheetAction(Icons.Filled.Delete, stringResource(R.string.budgets_delete), { close(onDelete) }, color = MaterialTheme.colorScheme.error)
        Spacer(Modifier.height(16.dp))
    }
}
