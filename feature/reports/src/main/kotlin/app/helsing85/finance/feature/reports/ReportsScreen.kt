package app.helsing85.finance.feature.reports

import app.helsing85.finance.core.designsystem.SheetAction
import androidx.annotation.StringRes
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import app.helsing85.finance.core.designsystem.TalarekIcons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Balance
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.helsing85.finance.core.data.SavedReport
import app.helsing85.finance.core.domain.report.ReportType
import kotlinx.coroutines.launch
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.HorizontalDivider
import app.helsing85.finance.core.designsystem.BottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.text.style.TextOverflow



@StringRes
private fun ReportType.hintRes(): Int = when (this) {
    ReportType.BY_CATEGORY -> R.string.report_type_by_category_hint
    ReportType.BY_SUBCATEGORY -> R.string.report_type_by_subcategory_hint
    ReportType.BY_PROJECT -> R.string.report_type_by_project_hint
    ReportType.BY_SUBPROJECT -> R.string.report_type_by_subproject_hint
    ReportType.BY_PAYEE -> R.string.report_type_by_payee_hint
    ReportType.BY_ACCOUNT -> R.string.report_type_by_account_hint
    ReportType.BY_CURRENCY -> R.string.report_type_by_currency_hint
    ReportType.EXPENSE_INCOME -> R.string.report_type_expense_income_hint
    ReportType.CASH_FLOW -> R.string.report_type_cash_flow_hint
    ReportType.MONTHLY -> R.string.report_type_monthly_hint
    ReportType.TRANSACTIONS -> R.string.report_type_transactions_hint
}

/** The icon each report type has wherever it is offered: the reports list, a period's sheet and a row's sheet. */
internal fun ReportType.icon(): ImageVector = when (this) {
    ReportType.BY_CATEGORY -> TalarekIcons.Category
    ReportType.BY_SUBCATEGORY -> TalarekIcons.Subcategory
    ReportType.BY_PROJECT -> TalarekIcons.Project
    ReportType.BY_SUBPROJECT -> TalarekIcons.Subproject
    ReportType.BY_PAYEE -> TalarekIcons.Payee
    ReportType.BY_ACCOUNT -> TalarekIcons.Account
    ReportType.BY_CURRENCY -> TalarekIcons.Currency
    // Scales: money out weighed against money in. The up and down arrows are Export and import's, in Settings.
    ReportType.EXPENSE_INCOME -> Icons.Filled.Balance
    ReportType.CASH_FLOW -> Icons.AutoMirrored.Filled.ShowChart
    ReportType.MONTHLY -> Icons.Filled.BarChart
    ReportType.TRANSACTIONS -> Icons.AutoMirrored.Filled.ReceiptLong
}

@Composable
fun ReportsRoute(
    onBack: () -> Unit,
    onOpen: (ReportSpec) -> Unit,
    onOpenEditing: (ReportSpec) -> Unit,
    viewModel: ReportsViewModel = hiltViewModel(),
) {
    val saved by viewModel.saved.collectAsStateWithLifecycle()
    val collapsed by viewModel.collapsed.collectAsStateWithLifecycle()
    // Until the folded types are read, no saved report shows, so that a folded type never opens for a moment.
    ReportsScreen(
        onBack, onOpen, if (collapsed == null) emptyList() else saved,
        collapsed = collapsed.orEmpty(),
        onToggle = viewModel::toggle,
        onOpenSaved = { viewModel.open(it, onOpen) },
        onEditSaved = { viewModel.open(it, onOpenEditing) },
        onDelete = viewModel::delete,
    )
}

/**
 * The eleven report types, each with its saved reports under it. A long press on a saved report opens its sheet: open,
 * edit, delete.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ReportsScreen(
    onBack: () -> Unit,
    onOpen: (ReportSpec) -> Unit,
    saved: List<SavedReport> = emptyList(),
    onOpenSaved: (SavedReport) -> Unit = {},
    onEditSaved: (SavedReport) -> Unit = {},
    onDelete: (SavedReport) -> Unit = {},
    collapsed: Set<String> = emptySet(),
    onToggle: (ReportType) -> Unit = {},
) {
    var deleting by remember { mutableStateOf<SavedReport?>(null) }
    var actionsFor by remember { mutableStateOf<SavedReport?>(null) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.reports_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.reports_back))
                    }
                },
            )
        },
    ) { padding ->
        val summaries = ReportType.entries.filter { it.isSummary }
        val overTime = ReportType.entries.filterNot { it.isSummary }
        LazyColumn(Modifier.fillMaxSize().padding(padding)) {
            // Each type, then its saved reports under it, unless they are folded away.
            fun group(types: List<ReportType>) = types.forEach { type ->
                val own = saved.filter { it.type == type }
                val expanded = type.code !in collapsed
                item(key = "type-${type.code}") { TypeRow(type, onOpen, own.size, expanded) { onToggle(type) } }
                if (expanded) items(own, key = { "saved-${it.id}" }) { report ->
                    SavedRow(report, onOpen = { onOpenSaved(report) }, onActions = { actionsFor = report })
                }
            }
            item { Heading(R.string.reports_summaries) }
            group(summaries)
            item { Heading(R.string.reports_over_time) }
            group(overTime)
        }
    }
    actionsFor?.let { report ->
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
            SavedReportSheet(
                report,
                onOpen = { then { onOpenSaved(report) } },
                onEdit = { then { onEditSaved(report) } },
                onDelete = { then { deleting = report } },
            )
        }
    }
    deleting?.let { report ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.reports_delete_title, report.name)) },
            text = { Text(stringResource(R.string.reports_delete_body)) },
            confirmButton = {
                TextButton(onClick = {
                    onDelete(report)
                    deleting = null
                }) { Text(stringResource(R.string.reports_delete)) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.report_parameters_cancel)) } },
        )
    }
}

// Every sheet that offers reports (a row's, a budget period's, a saved report's) starts with ReportSheetHeader and
// offers each report with ReportTypeAction, so they look alike; the report picker of the settings shows the same icons.

/** A report sheet's header: its [title], with [trailing] (such as a total) at its end, and [subtitle] under it. */
@Composable
internal fun ReportSheetHeader(title: String, subtitle: String? = null, trailing: @Composable (() -> Unit)? = null) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            trailing?.invoke()
        }
        if (subtitle != null) {
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** A report offered in a sheet: its icon and [label], by default the report's name. */
@Composable
internal fun ReportTypeAction(type: ReportType, onClick: () -> Unit, label: String = stringResource(type.titleRes())) =
    SheetAction(type.icon(), label, onClick)

/** A saved report's name and type, then what can be done with it; deleting last, in the error color, and still asked. */
@Composable
internal fun SavedReportSheet(report: SavedReport, onOpen: () -> Unit, onEdit: () -> Unit, onDelete: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
        ReportSheetHeader(report.name, stringResource(report.type.titleRes()))
        ReportTypeAction(report.type, onOpen, stringResource(R.string.reports_open))
        SheetAction(Icons.Filled.Tune, stringResource(R.string.reports_edit_settings), onEdit)
        HorizontalDivider(Modifier.padding(vertical = 4.dp))
        SheetAction(Icons.Filled.Delete, stringResource(R.string.reports_delete), onDelete, color = MaterialTheme.colorScheme.error)
    }
}

@Composable
private fun Heading(@StringRes text: Int) {
    Text(
        stringResource(text),
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp),
    )
}

/** A saved report under its type: indented to the type's name, and showing only its own name. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SavedRow(report: SavedReport, onOpen: () -> Unit, onActions: () -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .combinedClickable(
                onClick = onOpen,
                onLongClick = onActions,
                onLongClickLabel = stringResource(R.string.reports_saved_actions),
            )
            .padding(start = 56.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(Icons.Filled.Bookmark, contentDescription = null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
        Text(report.name, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * A report type: a tap opens a new report of it. With [savedCount] saved reports it ends with their number and an arrow
 * that folds them away or shows them again; the arrow points down while they are folded, as a picker's does.
 */
@Composable
private fun TypeRow(type: ReportType, onOpen: (ReportSpec) -> Unit, savedCount: Int = 0, expanded: Boolean = true, onToggle: () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().clickable { onOpen(ReportSpec.of(type)) }
            .padding(start = 16.dp, end = if (savedCount > 0) 4.dp else 16.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Icon(type.icon(), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Column(Modifier.weight(1f)) {
            Text(stringResource(type.titleRes()), style = MaterialTheme.typography.bodyLarge)
            Text(stringResource(type.hintRes()), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (savedCount > 0) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(savedCount.toString(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                IconButton(onClick = onToggle) {
                    Icon(
                        if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                        contentDescription = stringResource(if (expanded) R.string.reports_saved_hide else R.string.reports_saved_show),
                    )
                }
            }
        }
    }
}
