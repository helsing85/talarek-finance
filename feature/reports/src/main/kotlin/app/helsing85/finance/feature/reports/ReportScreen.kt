package app.helsing85.finance.feature.reports

import app.helsing85.finance.core.designsystem.RowWords
import app.helsing85.finance.core.designsystem.datedAheadIcon
import androidx.compose.material3.Checkbox
import androidx.compose.foundation.background
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.saveable.rememberSaveable
import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import app.helsing85.finance.core.designsystem.BottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.VerticalDivider
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.helsing85.finance.core.charts.BarChart
import app.helsing85.finance.core.data.CatalogProblem
import app.helsing85.finance.core.charts.ChartBar
import app.helsing85.finance.core.charts.ChartPoint
import app.helsing85.finance.core.charts.ChartSlice
import app.helsing85.finance.core.charts.DonutChart
import app.helsing85.finance.core.charts.StepLineChart
import app.helsing85.finance.core.designsystem.Dot
import app.helsing85.finance.core.designsystem.DotText
import app.helsing85.finance.core.designsystem.PayeeLine
import app.helsing85.finance.core.designsystem.ScheduledDateLine
import app.helsing85.finance.core.designsystem.scheduledRowColor
import app.helsing85.finance.core.designsystem.LocalMoneyColors
import app.helsing85.finance.core.designsystem.AmountWithStatus
import app.helsing85.finance.core.designsystem.MoneyText
import app.helsing85.finance.core.designsystem.rowAmountStyle
import app.helsing85.finance.core.designsystem.categoryColor
import app.helsing85.finance.core.designsystem.formatMoney
import app.helsing85.finance.core.designsystem.isDarkTheme
import app.helsing85.finance.core.designsystem.transferDotColor
import app.helsing85.finance.core.domain.report.ReportType
import app.helsing85.finance.core.platform.ExportResult
import java.math.BigDecimal
import java.text.NumberFormat
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.util.Locale
import app.helsing85.finance.core.designsystem.FastScroller
import androidx.compose.foundation.lazy.rememberLazyListState

@StringRes
fun ReportType.titleRes(): Int = when (this) {
    ReportType.BY_CATEGORY -> R.string.report_type_by_category
    ReportType.BY_SUBCATEGORY -> R.string.report_type_by_subcategory
    ReportType.BY_PROJECT -> R.string.report_type_by_project
    ReportType.BY_SUBPROJECT -> R.string.report_type_by_subproject
    ReportType.BY_PAYEE -> R.string.report_type_by_payee
    ReportType.BY_ACCOUNT -> R.string.report_type_by_account
    ReportType.BY_CURRENCY -> R.string.report_type_by_currency
    ReportType.EXPENSE_INCOME -> R.string.report_type_expense_income
    ReportType.CASH_FLOW -> R.string.report_type_cash_flow
    ReportType.MONTHLY -> R.string.report_type_monthly
    ReportType.TRANSACTIONS -> R.string.report_type_transactions
}

@Composable
fun ReportRoute(
    key: ReportRouteKey,
    onBack: () -> Unit,
    onOpenReport: (ReportSpec) -> Unit,
    onOpenTransaction: (accountId: Long, transactionId: Long) -> Unit,
) {
    val viewModel = hiltViewModel<ReportViewModel, ReportViewModel.Factory>(key = key.toString()) { it.create(key.spec) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val editing by viewModel.editing.collectAsStateWithLifecycle()
    val saving by viewModel.saving.collectAsStateWithLifecycle()
    val exported by viewModel.exported.collectAsStateWithLifecycle()
    val exportNaming by viewModel.exportNaming.collectAsStateWithLifecycle()
    val accountPicking by viewModel.accountPicking.collectAsStateWithLifecycle()
    /** The name being chosen for an export; null while none is. */
    var exportName by rememberSaveable { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    // Opened to change a saved report's settings: show them once, before the report, and saving them replaces the saved
    // report. Going back from them shows the report unchanged; later changes are shown only, as for any report.
    var editedFirst by rememberSaveable { mutableStateOf(false) }
    var savesEdit by rememberSaveable { mutableStateOf(key.editFirst) }
    LaunchedEffect(Unit) {
        if (key.editFirst && !editedFirst) {
            editedFirst = true
            viewModel.edit()
        }
    }
    val draft = editing
    if (draft != null) {
        ReportParametersScreen(
            draft, state.labels, viewModel::change,
            onApply = {
                viewModel.apply(save = savesEdit)
                savesEdit = false
            },
            onCancel = {
                viewModel.cancelEditing()
                savesEdit = false
            },
            applyLabel = if (savesEdit) R.string.report_save else R.string.report_parameters_apply,
            accounts = accountPicking,
        )
    } else {
        ReportScreen(
            state,
            onBack = onBack,
            onSettings = viewModel::edit,
            onDrill = { target, type -> state.drill(target, type)?.let(onOpenReport) },
            onOpenTransaction = onOpenTransaction,
            onSave = viewModel::startSaving,
            onExport = {
                // The name first, editable, with the dates and the moment as options (the user's wish, 2026-11-20).
                exportName = state.spec.savedName ?: context.getString(state.type.titleRes())
            },
        )
        exportName?.let { name ->
            val (withRange, withTime) = exportNaming
            ExportNameDialog(
                name,
                withRange,
                withTime,
                preview = { now -> exportFileName(name, state.range, withRange, now.takeIf { withTime }) },
                onChange = { exportName = it },
                onOptions = viewModel::setExportNaming,
                onExport = {
                    // The file is always UTF-8 (the user's choice): it causes no trouble these days.
                    val file = exportFileName(name, state.range, withRange, java.time.LocalDateTime.now().takeIf { withTime })
                    exportName = null
                    reportCsv(state) { it.resolve(context) }?.let { viewModel.export(file, it) }
                },
                onDismiss = { exportName = null },
            )
        }
        exported?.let { ExportedDialog(it, viewModel::dismissExported) }
        saving?.let { SaveDialog(it, viewModel::renameSaved, { viewModel.save() }, { viewModel.save(asNew = true) }, viewModel::dismissSaving) }
    }
}

/**
 * Naming a report export: the name, and whether the report's dates and the moment of export are added, remembered for
 * next time. A preview shows the whole file name.
 */
@Composable
private fun ExportNameDialog(
    name: String,
    withRange: Boolean,
    withTime: Boolean,
    preview: (java.time.LocalDateTime) -> String,
    onChange: (String) -> Unit,
    onOptions: (withRange: Boolean, withTime: Boolean) -> Unit,
    onExport: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.report_export)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = onChange,
                    label = { Text(stringResource(R.string.report_export_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                ExportOption(stringResource(R.string.report_export_with_range), withRange) { onOptions(it, withTime) }
                ExportOption(stringResource(R.string.report_export_with_time), withTime) { onOptions(withRange, it) }
                Text(
                    preview(java.time.LocalDateTime.now()),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = { TextButton(onClick = onExport, enabled = name.isNotBlank()) { Text(stringResource(R.string.report_export_action)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.report_parameters_cancel)) } },
    )
}

@Composable
private fun ExportOption(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(checked, role = androidx.compose.ui.semantics.Role.Checkbox, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = null)
        Text(label, Modifier.padding(start = 8.dp))
    }
}

@Composable
private fun ExportedDialog(result: ExportResult, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (result is ExportResult.Done) R.string.report_exported else R.string.report_export_failed_title)) },
        text = {
            Text(
                when (result) {
                    is ExportResult.Done -> stringResource(R.string.report_exported_to, result.path)
                    ExportResult.NoFolder -> stringResource(R.string.report_export_no_folder)
                    ExportResult.Failed -> stringResource(R.string.report_export_failed)
                },
            )
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.report_ok)) } },
    )
}

/** The words for [Label] outside composition, such as for an export. */
fun Label.resolve(context: Context): String = when (this) {
    is Label.Text -> text
    Label.None -> context.getString(R.string.report_none)
    Label.Transfers -> context.getString(R.string.report_transfers)
    Label.Expenses -> context.getString(R.string.report_expenses)
    Label.Incomes -> context.getString(R.string.report_incomes)
}

/**
 * Names the report to save. For an open saved report it says that Save replaces it, and offers Save as new, alone at
 * the left, apart from Cancel and Save (the user's choice, 2026-12-07).
 */
@Composable
internal fun SaveDialog(draft: SaveDraft, onRename: (String) -> Unit, onSave: () -> Unit, onSaveAsNew: () -> Unit, onDismiss: () -> Unit) {
    val error = when {
        draft.failed -> stringResource(R.string.report_save_failed)
        draft.problem == CatalogProblem.NAME_TAKEN -> stringResource(R.string.report_save_name_taken)
        draft.problem == CatalogProblem.NAME_BLANK -> stringResource(R.string.report_save_name_blank)
        else -> null
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.report_save_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.report_save_help), style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(
                    draft.name,
                    onRename,
                    label = { Text(stringResource(R.string.report_save_name)) },
                    singleLine = true,
                    isError = error != null,
                    supportingText = error?.let { { Text(it) } },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.fillMaxWidth(),
                )
                // What the buttons do, just above them, in the help text's style.
                draft.replacing?.let { Text(stringResource(R.string.report_save_replaces, it), style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            val named = draft.name.isNotBlank()
            if (draft.replacing == null) {
                TextButton(onClick = onSave, enabled = named) { Text(stringResource(R.string.report_save)) }
            } else {
                Row(Modifier.fillMaxWidth()) {
                    TextButton(onClick = onSaveAsNew, enabled = named) { Text(stringResource(R.string.report_save_as_new)) }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = onDismiss) { Text(stringResource(R.string.report_parameters_cancel)) }
                    TextButton(onClick = onSave, enabled = named) { Text(stringResource(R.string.report_save)) }
                }
            }
        },
        dismissButton = if (draft.replacing == null) {
            { TextButton(onClick = onDismiss) { Text(stringResource(R.string.report_parameters_cancel)) } }
        } else {
            null
        },
    )
}

@Composable
internal fun Label.text(): String = when (this) {
    is Label.Text -> text
    Label.None -> stringResource(R.string.report_none)
    Label.Transfers -> stringResource(R.string.report_transfers)
    Label.Expenses -> stringResource(R.string.report_expenses)
    Label.Incomes -> stringResource(R.string.report_incomes)
}

@Composable
private fun Swatch.color(): Color = when (this) {
    is Swatch.Argb -> categoryColor(argb, isDarkTheme())
    Swatch.Transfer -> transferDotColor()
    Swatch.Nothing -> MaterialTheme.colorScheme.outline
    Swatch.Income -> LocalMoneyColors.current.income
    Swatch.Expense -> LocalMoneyColors.current.expense
}

private val dateFormat: DateTimeFormatter get() = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)

private fun monthName(month: YearMonth): String {
    val name = month.month.getDisplayName(TextStyle.FULL_STANDALONE, Locale.getDefault())
    return "${name.replaceFirstChar { it.titlecase(Locale.getDefault()) }} ${month.year}"
}

private fun shortMonth(month: YearMonth): String = month.month.getDisplayName(TextStyle.SHORT_STANDALONE, Locale.getDefault())

/** Whole major units for chart axes, where cents would only crowd. */
private fun axisValue(minor: Double, exponent: Int): String =
    NumberFormat.getIntegerInstance().format(BigDecimal.valueOf(minor).movePointLeft(exponent).toLong())

private fun percent(share: Double): String = NumberFormat.getPercentInstance().apply { maximumFractionDigits = 1 }.format(share)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReportScreen(
    state: ReportUiState,
    onBack: () -> Unit,
    onSettings: () -> Unit,
    onDrill: (DrillTarget, ReportType) -> Unit,
    onOpenTransaction: (Long, Long) -> Unit,
    onSave: () -> Unit = {},
    onExport: () -> Unit = {},
) {
    var choosing by remember { mutableStateOf<DrillChoice?>(null) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    val saved = state.spec.savedName
                    if (saved == null) {
                        Text(stringResource(state.type.titleRes()))
                    } else {
                        Column {
                            Text(saved, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(stringResource(state.type.titleRes()), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.reports_back))
                    }
                },
                actions = {
                    IconButton(onClick = onSave) {
                        Icon(Icons.Filled.BookmarkAdd, contentDescription = stringResource(R.string.report_save))
                    }
                    IconButton(onClick = onSettings) {
                        Icon(Icons.Filled.Tune, contentDescription = stringResource(R.string.report_settings))
                    }
                    IconButton(onClick = onExport, enabled = state.body != null) {
                        Icon(Icons.Filled.FileDownload, contentDescription = stringResource(R.string.report_export))
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            val range = state.range
            if (range != null) {
                Text(
                    stringResource(R.string.report_range, range.start.format(dateFormat), range.end.format(dateFormat)),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }
            if (state.unconverted > 0) {
                Text(
                    pluralStringResource(R.plurals.report_unconverted, state.unconverted, state.unconverted, state.currency),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }
            when (val body = state.body) {
                null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                is ReportBody.Summary -> SummaryBody(state, body, onTap = { row -> onDrill(row.target, DrillDown.tapType(state.definition!!, row.target)) }) { row, name ->
                    choosing = DrillChoice(row.target, name, row.totalMinor)
                }
                is ReportBody.Monthly -> MonthlyBody(state, body) { month ->
                    choosing = DrillChoice(DrillTarget.Month(month), monthName(month), body.months.firstOrNull { it.month == month }?.totalMinor)
                }
                is ReportBody.CashFlow -> CashFlowBody(state, body)
                is ReportBody.Transactions -> TransactionsBody(state, body, onOpenTransaction)
            }
        }
    }
    val chosen = choosing
    val definition = state.definition
    if (chosen != null && definition != null) {
        DrillSheet(chosen, state, DrillDown.drillChoices(definition, chosen.target), onPick = { type ->
            choosing = null
            onDrill(chosen.target, type)
        }, onDismiss = { choosing = null })
    }
}

/** The row or month a long press (a tap, on the Monthly report) asks about: what to look into it with. */
private data class DrillChoice(val target: DrillTarget, val name: String, val totalMinor: Long?)

/**
 * The reports to look into a row or a month with, as a sheet like a budget period's: the row's name and total, then each
 * report with its icon. The sheet's own content is apart, so that a screenshot can show it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DrillSheet(choice: DrillChoice, state: ReportUiState, choices: List<ReportType>, onPick: (ReportType) -> Unit, onDismiss: () -> Unit) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    BottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        DrillSheetContent(choice.name, choice.totalMinor, state.currency, state.exponent, choices) { type ->
            scope.launch { sheetState.hide() }.invokeOnCompletion { onPick(type) }
        }
    }
}

@Composable
internal fun DrillSheetContent(name: String, totalMinor: Long?, currency: String, exponent: Int, choices: List<ReportType>, onPick: (ReportType) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
        ReportSheetHeader(name, trailing = totalMinor?.let { { MoneyText(it, currency, exponent, style = MaterialTheme.typography.titleMedium) } })
        choices.forEach { type -> ReportTypeAction(type, { onPick(type) }) }
    }
}

@Composable
private fun EmptyReport() {
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(stringResource(R.string.report_empty), textAlign = TextAlign.Center)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SummaryBody(state: ReportUiState, body: ReportBody.Summary, onTap: (GroupRow) -> Unit, onLongPress: (GroupRow, String) -> Unit) {
    if (body.rows.isEmpty()) return EmptyReport()
    val names = body.rows.map { it.label.text() }
    val colors = body.rows.map { it.swatch.color() }
    val largest = body.rows.first()
    val description = stringResource(
        R.string.report_chart_summary,
        body.rows.size,
        names.first(),
        formatMoney(largest.totalMinor, state.currency, state.exponent),
    )
    ChartAndList(chart = { modifier, _ ->
        // The ring is square, as large as the space allows, and centred in it.
        Box(modifier, contentAlignment = Alignment.Center) {
            DonutChart(
                slices = body.rows.mapIndexed { index, row -> ChartSlice(row.totalMinor.toDouble(), colors[index]) },
                description = description,
                modifier = Modifier.padding(horizontal = 48.dp, vertical = 12.dp),
                onSliceClick = { onTap(body.rows[it]) },
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(stringResource(R.string.report_total), style = MaterialTheme.typography.labelMedium)
                    MoneyText(body.totalMinor, state.currency, state.exponent, style = MaterialTheme.typography.titleLarge)
                }
            }
        }
    }) {
        items(body.rows.size) { index ->
            val row = body.rows[index]
            Row(
                Modifier.fillMaxWidth()
                    .combinedClickable(onClick = { onTap(row) }, onLongClick = { onLongPress(row, names[index]) })
                    .padding(horizontal = 16.dp, vertical = 6.dp)
                    .heightIn(min = 52.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Dot(colors[index])
                Text(names[index], Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                // The share goes under the amount, small and grey, as a balance does on a list of transactions.
                Column(horizontalAlignment = Alignment.End) {
                    MoneyText(row.totalMinor, state.currency, state.exponent, style = rowAmountStyle())
                    Text(
                        percent(row.share),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            HorizontalDivider()
        }
    }
}

/**
 * A report's chart, which stays in view, and its list, which scrolls by itself: the chart above the list, taking at most
 * half the height, or at the list's left when the space is wider than tall, as on a phone turned sideways. [chart] gets
 * its modifier and whether it stands beside the list.
 */
@Composable
private fun ChartAndList(chart: @Composable (Modifier, Boolean) -> Unit, list: LazyListScope.() -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val height = maxHeight
        if (maxWidth > height) {
            Row(Modifier.fillMaxSize()) {
                chart(Modifier.weight(1f).fillMaxHeight(), true)
                VerticalDivider()
                LazyColumn(Modifier.weight(1f).fillMaxHeight(), content = list)
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                chart(Modifier.fillMaxWidth().heightIn(max = height / 2), false)
                HorizontalDivider()
                LazyColumn(Modifier.fillMaxWidth().weight(1f), content = list)
            }
        }
    }
}

@Composable
private fun TotalLine(label: String, minor: Long, state: ReportUiState) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
        MoneyText(minor, state.currency, state.exponent, style = MaterialTheme.typography.titleSmall)
    }
}

@Composable
private fun MonthlyBody(state: ReportUiState, body: ReportBody.Monthly, onChoose: (YearMonth) -> Unit) {
    val money = LocalMoneyColors.current
    val average = formatMoney(body.averageMinor, state.currency, state.exponent)
    val description = stringResource(
        R.string.report_chart_monthly,
        body.months.size,
        formatMoney(body.totalMinor, state.currency, state.exponent),
        average,
    )
    ChartAndList(chart = { modifier, beside ->
        Column(modifier) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                Column {
                    Text(stringResource(R.string.report_sum), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    MoneyText(body.totalMinor, state.currency, state.exponent, style = MaterialTheme.typography.titleMedium)
                }
                Column {
                    Text(stringResource(R.string.report_average), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    MoneyText(body.averageMinor, state.currency, state.exponent, style = MaterialTheme.typography.titleMedium)
                }
            }
            BarChart(
                bars = body.months.map { ChartBar(it.totalMinor.toDouble(), shortMonth(it.month)) },
                average = body.averageMinor.toDouble(),
                averageLabel = null,
                positiveColor = money.income,
                negativeColor = money.expense,
                formatValue = { axisValue(it, state.exponent) },
                formatMarker = { index ->
                    body.months.getOrNull(index)?.let { "${monthName(it.month)}: ${formatMoney(it.totalMinor, state.currency, state.exponent)}" }.orEmpty()
                },
                description = description,
                // Beside the list it takes the height the totals leave.
                modifier = Modifier.fillMaxWidth().then(if (beside) Modifier.weight(1f) else Modifier.height(260.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            )
        }
    }) {
        items(body.months, key = { it.month.toString() }) { month ->
            Row(
                Modifier.fillMaxWidth().combinedClickable(onClick = { onChoose(month.month) }).padding(horizontal = 16.dp).heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(monthName(month.month), Modifier.weight(1f))
                MoneyText(month.totalMinor, state.currency, state.exponent, style = rowAmountStyle())
            }
            HorizontalDivider()
        }
    }
}

@Composable
private fun CashFlowBody(state: ReportUiState, body: ReportBody.CashFlow) {
    val range = state.range ?: return
    val description = stringResource(R.string.report_chart_cash_flow, range.start.format(dateFormat), range.end.format(dateFormat))
    Column(Modifier.fillMaxSize().padding(bottom = 8.dp)) {
        // The chart takes all the height the two totals leave, but never less than a readable size.
        StepLineChart(
            opening = body.openingMinor.toDouble(),
            points = body.points.map { (date, balance) -> ChartPoint(date.toEpochDay().toDouble(), balance.toDouble()) },
            xFrom = range.start.toEpochDay().toDouble(),
            xTo = range.end.toEpochDay().toDouble(),
            lineColor = MaterialTheme.colorScheme.primary,
            formatValue = { axisValue(it, state.exponent) },
            formatX = { LocalDate.ofEpochDay(it.toLong()).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT)) },
            formatMarker = { x, y ->
                // Chart values are minor units, exact as doubles up to 2^53.
                val minor = Math.round(y)
                "${LocalDate.ofEpochDay(x.toLong()).format(dateFormat)}: ${formatMoney(minor, state.currency, state.exponent)}"
            },
            description = description,
            modifier = Modifier.fillMaxWidth().weight(1f).heightIn(min = 260.dp).padding(horizontal = 12.dp, vertical = 8.dp),
            markX = state.today.toEpochDay().toDouble(),
        )
        // The start's total at the left and the end's at the right, under the chart's two ends.
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
            EdgeTotal(stringResource(R.string.report_opening), body.openingMinor, state, Alignment.Start)
            Spacer(Modifier.weight(1f))
            EdgeTotal(stringResource(R.string.report_closing), body.closingMinor, state, Alignment.End)
        }
    }
}

/** An amount with its label below it, both aligned to [alignment]: one end of the Cash flow chart. */
@Composable
private fun EdgeTotal(label: String, minor: Long, state: ReportUiState, alignment: Alignment.Horizontal) {
    Column(horizontalAlignment = alignment) {
        MoneyText(minor, state.currency, state.exponent, style = MaterialTheme.typography.titleMedium)
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun TransactionsBody(state: ReportUiState, body: ReportBody.Transactions, onOpen: (Long, Long) -> Unit) {
    if (body.lines.isEmpty()) return EmptyReport()
    val list = rememberLazyListState()
    // The total stays in view, like the period above it; only the lines scroll.
    TotalLine(stringResource(R.string.report_total), body.totalMinor, state)
    HorizontalDivider()
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), state = list) {
            items(body.lines.size) { index ->
                val line = body.lines[index]
                val scheduled = line.scheduleId != null
                Row(
                    Modifier.fillMaxWidth()
                        .then(if (scheduled) Modifier.background(scheduledRowColor()) else Modifier)
                        .combinedClickable(enabled = !scheduled, onClick = { onOpen(line.accountId, line.transactionId) })
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    // As in an account's list: date and account, payee, what it was for, then the memo.
                    Column(Modifier.weight(1f)) {
                        val dateLine = listOf(line.date.format(dateFormat), line.account).joinToString(" · ")
                        if (scheduled) {
                            ScheduledDateLine(dateLine, line.date < state.today, stringResource(R.string.report_scheduled))
                        } else {
                            DotText(dateLine, null, datedAheadIcon(line.date, state.today))
                        }
                        val kind = line.otherAccount?.let { if (line.incoming) RowWords.transferFrom(it) else RowWords.transferTo(it) }
                            ?: line.category ?: RowWords.noCategory()
                        val dot = line.swatch.takeIf { it != Swatch.Nothing }?.color()
                        val payee = (line.title as? Label.Text)?.text
                        PayeeLine(payee, kind, dot)
                        // As in search: the project follows what it was for, on the same line.
                        val shownKind = kind.takeIf { payee != null }
                        if (shownKind != null || line.project != null) DotText(shownKind, dot.takeIf { payee != null }, project = line.project)
                        line.memo?.takeIf { it.isNotBlank() }?.let { DotText(it, null) }
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        // The mark goes on the date's line, the amount beside the payee.
                        AmountWithStatus(line.amountMinor, state.currency, state.exponent, line.status)
                        MoneyText(line.runningMinor, state.currency, state.exponent, style = MaterialTheme.typography.bodySmall, colored = false)
                    }
                }
                HorizontalDivider()
            }
        }
        FastScroller(list, Modifier.matchParentSize()) { index -> body.lines.getOrNull(index)?.date?.format(dateFormat) }
    }
}
