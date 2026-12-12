package app.helsing85.finance.feature.datatools

import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.helsing85.finance.core.data.FileImportProblem
import app.helsing85.finance.core.data.FileImportResult
import app.helsing85.finance.core.designsystem.ChoiceSheet
import app.helsing85.finance.core.designsystem.DateField
import app.helsing85.finance.core.designsystem.MultiChoiceDialog
import app.helsing85.finance.core.designsystem.accountOptions
import app.helsing85.finance.core.designsystem.PickerField
import app.helsing85.finance.core.domain.interchange.DateStyle
import app.helsing85.finance.core.domain.interchange.FileProblem
import app.helsing85.finance.core.platform.ExportResult
import app.helsing85.finance.core.platform.FileEncoding
import app.helsing85.finance.core.platform.FileFormat

/** Any file, starting in the old app's export folder, where its QIF and CSV files are. */
private object PickExchangeFile : ActivityResultContract<Unit, Uri?>() {
    override fun createIntent(context: android.content.Context, input: Unit): Intent =
        Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("*/*")
            .putExtra(DocumentsContract.EXTRA_INITIAL_URI, storageFolder("Cash Droid/Export"))

    override fun parseResult(resultCode: Int, intent: Intent?): Uri? = intent?.data
}

class FilesActions(
    val onBack: () -> Unit = {},
    val onChangeExport: ((ExportForm) -> ExportForm) -> Unit = {},
    val onExport: () -> Unit = {},
    val onImportEncoding: (FileEncoding) -> Unit = {},
    val onUsDates: (Boolean) -> Unit = {},
    val onPickFile: () -> Unit = {},
    val onFallback: (Long) -> Unit = {},
    val onNewAccountCurrency: (String) -> Unit = {},
    val onImport: () -> Unit = {},
    val onCancelImport: () -> Unit = {},
    val onDismissMessage: () -> Unit = {},
    val onExportNaming: (withRange: Boolean, withTime: Boolean) -> Unit = { _, _ -> },
    val onFillDates: (ExportPeriod) -> Unit = {},
)

@Composable
fun FilesRoute(onBack: () -> Unit, viewModel: FilesViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val picker = rememberLauncherForActivityResult(PickExchangeFile) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        } ?: "file"
        viewModel.onFilePicked(uri, name)
    }
    val actions = FilesActions(
        onBack, viewModel::changeExport, viewModel::export, viewModel::setImportEncoding, viewModel::setUsDates, { picker.launch(Unit) },
        viewModel::chooseFallback, viewModel::chooseNewAccountCurrency, viewModel::import, viewModel::cancelImport, viewModel::dismissMessage,
        viewModel::setExportNaming, viewModel::fillExportDates,
    )
    // A file read waits on its review screen; importing or leaving it comes back here, with the result.
    val read = state.read
    if (read != null) ImportReviewScreen(state, read, actions) else FilesScreen(state, actions)
}

private enum class Choosing { EXPORT_ENCODING, DATE_STYLE, ACCOUNTS }

@Composable
private fun periodText(period: ExportPeriod): String = stringResource(
    when (period) {
        ExportPeriod.TODAY -> R.string.files_period_today
        ExportPeriod.YESTERDAY -> R.string.files_period_yesterday
        ExportPeriod.LAST_7_DAYS -> R.string.files_period_last_7_days
        ExportPeriod.LAST_30_DAYS -> R.string.files_period_last_30_days
        ExportPeriod.EVERYTHING -> R.string.files_period_everything
    },
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FilesScreen(state: FilesUiState, actions: FilesActions) {
    var choosing by rememberSaveable { mutableStateOf<Choosing?>(null) }
    val form = state.export
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.files_title)) },
                navigationIcon = {
                    IconButton(onClick = actions.onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.tools_back))
                    }
                },
            )
        },
    ) { padding ->
        // Above the keyboard, so that the file name field scrolls into view when typed in.
        Column(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()) {
            if (state.working) LinearProgressIndicator(Modifier.fillMaxWidth())
            state.message?.let { message ->
                Card(Modifier.fillMaxWidth().padding(16.dp)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(messageText(message), style = MaterialTheme.typography.bodyMedium)
                        TextButton(actions.onDismissMessage, Modifier.align(Alignment.End)) { Text(stringResource(R.string.tools_dismiss)) }
                    }
                }
            }
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Import first: it is a single button, so it stays in view above the long export form.
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(stringResource(R.string.files_import_title), style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(R.string.files_import_body), style = MaterialTheme.typography.bodyMedium)
                        Button(actions.onPickFile, enabled = !state.working) { Text(stringResource(R.string.files_choose_file)) }
                    }
                }
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(stringResource(R.string.files_export_title), style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(R.string.files_export_body), style = MaterialTheme.typography.bodyMedium)
                        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                            FileFormat.entries.forEachIndexed { i, format ->
                                SegmentedButton(form.format == format, { actions.onChangeExport { it.copy(format = format) } }, SegmentedButtonDefaults.itemShape(i, 2)) {
                                    Text(format.name)
                                }
                            }
                        }
                        // Shortcuts that fill in both dates below, which stay editable; one line, scrolled sideways.
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ExportPeriod.entries.forEach { period ->
                                SuggestionChip({ actions.onFillDates(period) }, { Text(periodText(period)) })
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            DateField(stringResource(R.string.files_from), form.from, { d -> actions.onChangeExport { it.copy(from = d) } }, Modifier.weight(1f))
                            DateField(stringResource(R.string.files_to), form.to, { d -> actions.onChangeExport { it.copy(to = d) } }, Modifier.weight(1f))
                        }
                        if (!form.rangeValid) Text(stringResource(R.string.files_range_invalid), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        val allAccounts = stringResource(R.string.files_all_accounts)
                        PickerField(
                            stringResource(R.string.files_accounts),
                            if (form.accounts.isEmpty()) allAccounts else state.accounts.filter { it.id in form.accounts }.joinToString(", ") { it.name },
                            Modifier.fillMaxWidth(),
                        ) { choosing = Choosing.ACCOUNTS }
                        if (form.format == FileFormat.QIF) {
                            PickerField(stringResource(R.string.files_date_style), form.dateStyle.example, Modifier.fillMaxWidth()) { choosing = Choosing.DATE_STYLE }
                            SwitchRow(stringResource(R.string.files_decimal_comma), form.decimalComma) { v -> actions.onChangeExport { it.copy(decimalComma = v) } }
                            SwitchRow(stringResource(R.string.files_without_accounts), form.withoutAccounts) { v -> actions.onChangeExport { it.copy(withoutAccounts = v) } }
                            SwitchRow(stringResource(R.string.files_transfers_once), form.transfersOnce) { v -> actions.onChangeExport { it.copy(transfersOnce = v) } }
                        }
                        PickerField(stringResource(R.string.files_encoding), form.encoding.label, Modifier.fillMaxWidth()) { choosing = Choosing.EXPORT_ENCODING }
                        OutlinedTextField(
                            form.fileName, { name -> actions.onChangeExport { it.copy(fileName = name) } }, Modifier.fillMaxWidth(),
                            label = { Text(stringResource(R.string.files_file_name)) }, singleLine = true,
                            suffix = { Text(form.format.extension) },
                        )
                        SwitchRow(stringResource(R.string.files_with_range), form.withRange) { actions.onExportNaming(it, form.withTime) }
                        SwitchRow(stringResource(R.string.files_with_time), form.withTime) { actions.onExportNaming(form.withRange, it) }
                        if ((form.withRange || form.withTime) && form.fileName.isNotBlank()) {
                            Text(
                                form.nameAt(java.time.LocalDateTime.now()) + form.format.extension,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Button(actions.onExport, enabled = !state.working && form.rangeValid && form.fileName.isNotBlank()) { Text(stringResource(R.string.files_export)) }
                    }
                }
            }
        }
    }

    val close = { choosing = null }
    when (choosing) {
        Choosing.EXPORT_ENCODING -> ChoiceSheet(stringResource(R.string.files_encoding), FileEncoding.entries, form.encoding, { it.label }, { encoding ->
            actions.onChangeExport { it.copy(encoding = encoding) }
        }, close)
        Choosing.DATE_STYLE -> ChoiceSheet(stringResource(R.string.files_date_style), DateStyle.entries, form.dateStyle, { it.example }, { style ->
            actions.onChangeExport { it.copy(dateStyle = style) }
        }, close)
        Choosing.ACCOUNTS -> MultiChoiceDialog(
            stringResource(R.string.files_accounts),
            accountOptions(state.picking),
            form.accounts.map { it.toString() }.toSet(),
            clearLabel = stringResource(R.string.files_all_accounts),
            onDismiss = close,
        ) { keys -> actions.onChangeExport { it.copy(accounts = keys.mapNotNull(String::toLongOrNull).toSet()) } }
        null -> Unit
    }
}

@Composable
internal fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }, verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Switch(checked, onCheckedChange = onChange)
    }
}

@Composable
internal fun messageText(message: FilesMessage): String = when (message) {
    is FilesMessage.Exported -> when (val result = message.result) {
        is ExportResult.Done -> stringResource(R.string.files_exported, result.path)
        ExportResult.NoFolder -> stringResource(R.string.files_export_no_folder)
        ExportResult.Failed -> stringResource(R.string.files_export_failed)
    }
    is FilesMessage.Unreadable -> message.problem?.let { problem ->
        stringResource(R.string.files_unreadable_at, message.name, problem.line, problemText(problem))
    } ?: stringResource(R.string.files_unreadable, message.name)
    is FilesMessage.Imported -> when (val result = message.result) {
        is FileImportResult.Imported -> stringResource(
            R.string.files_imported, result.added, result.skipped, result.joined, result.newAccounts, result.newCategories, result.newProjects,
        )
        is FileImportResult.Refused -> stringResource(
            R.string.files_import_refused,
            result.line,
            stringResource(
                when (result.problem) {
                    FileImportProblem.NEEDS_ACCOUNT -> R.string.files_problem_needs_account
                    FileImportProblem.TOO_MANY_DECIMALS -> R.string.files_problem_decimals
                    FileImportProblem.NO_RECEIVED_AMOUNT -> R.string.files_problem_received
                    FileImportProblem.BREAKS_RULES -> R.string.files_problem_rules
                },
            ),
        )
    }
}

@Composable
private fun problemText(problem: FileProblem): String = when (problem.kind) {
    FileProblem.Kind.MISSING_COLUMNS -> stringResource(R.string.files_problem_columns)
    FileProblem.Kind.WRONG_FIELD_COUNT -> stringResource(R.string.files_problem_fields)
    FileProblem.Kind.UNCLOSED_QUOTE -> stringResource(R.string.files_problem_quote)
    FileProblem.Kind.EMPTY_DATE -> stringResource(R.string.files_problem_no_date)
    FileProblem.Kind.EMPTY_AMOUNT -> stringResource(R.string.files_problem_no_amount)
    FileProblem.Kind.UNKNOWN_DATE -> stringResource(R.string.files_problem_date, problem.text)
    FileProblem.Kind.UNKNOWN_AMOUNT -> stringResource(R.string.files_problem_amount, problem.text)
    FileProblem.Kind.UNKNOWN_LINE -> stringResource(R.string.files_problem_line, problem.text)
    FileProblem.Kind.INCOMPLETE -> stringResource(R.string.files_problem_incomplete)
}
