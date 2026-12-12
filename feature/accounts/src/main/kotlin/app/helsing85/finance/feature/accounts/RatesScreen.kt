package app.helsing85.finance.feature.accounts

import app.helsing85.finance.core.designsystem.RoomForAddButton
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.Checkbox
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.background
import androidx.activity.compose.BackHandler
import app.helsing85.finance.core.platform.RatePreferences
import app.helsing85.finance.core.data.RateDownloadResult
import app.helsing85.finance.core.data.RateDownloadMode
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.selectable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.runtime.snapshotFlow
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.material3.Switch
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.RadioButton
import androidx.compose.material.icons.filled.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import app.helsing85.finance.core.designsystem.NumberTextField
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.helsing85.finance.core.data.CatalogProblem
import app.helsing85.finance.core.database.ExchangeRateEntity
import app.helsing85.finance.core.designsystem.TalarekIcons
import app.helsing85.finance.core.designsystem.Choice
import app.helsing85.finance.core.designsystem.ChoiceDialog
import app.helsing85.finance.core.designsystem.DateField
import app.helsing85.finance.core.designsystem.PickerField
import app.helsing85.finance.core.domain.invertRate
import app.helsing85.finance.core.domain.parseRate
import app.helsing85.finance.core.domain.typedDecimal
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.launch
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Update
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import app.helsing85.finance.core.designsystem.BottomSheet
import app.helsing85.finance.core.designsystem.SheetRadio
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.rememberCoroutineScope



/** A direction rates are stored in: one [from] is worth the rate in [to]. */
@Immutable
data class RatePair(val from: String, val to: String)

@Immutable
data class RateRow(val id: Long, val date: LocalDate, val rate: String)

/** The rate open for editing. A null [id] means a new one. */
@Immutable
data class RateDraft(
    val id: Long? = null,
    val date: LocalDate,
    val from: String?,
    val to: String?,
    val rateText: String = "",
    val rateBad: Boolean = false,
    val currencyMissing: Boolean = false,
    val problem: CatalogProblem? = null,
    val saveFailed: Boolean = false,
    /** Waiting for a rate source. */
    val fetching: Boolean = false,
    /** What the last fetch gave, until the person changes something. */
    val fetched: FetchNote? = null,
)

/** The outcome of asking the rate sources, to show under the rate. */
@Immutable
sealed interface FetchNote {
    /** The rate came from [source] as published on [effectiveDate], which is before the chosen day if [earlier]. */
    data class Got(val source: String, val effectiveDate: LocalDate, val earlier: Boolean) : FetchNote

    data object NotPublished : FetchNote

    data object Unavailable : FetchNote

    data object Unsupported : FetchNote
}

@Immutable
data class RatesUiState(
    val loading: Boolean = true,
    val pairs: List<RatePair> = emptyList(),
    /** Each pair's rates, newest first. */
    val rows: Map<RatePair, List<RateRow>> = emptyMap(),
    /** Currencies accounts or rates use come first, then every other one. */
    val currencies: List<String> = emptyList(),
    val draft: RateDraft? = null,
    /** The rate sources' names, such as `NBP`, or empty when there is none to ask. */
    val sourceNames: String = "",
    val download: RateDownloadUi = RateDownloadUi(),
    /** The rates marked for deleting together, or null when not selecting. */
    val marked: Set<Long>? = null,
    /** Waiting for the user to confirm deleting the marked rates. */
    val confirmDelete: Boolean = false,
)

/** What selecting several rates can ask for. */
class RateSelectionActions(
    /** Starts selecting, with [first] marked if given. */
    val onStart: (first: Long?) -> Unit = {},
    val onToggle: (Long) -> Unit = {},
    /** Marks all of [ids], or unmarks them all if every one is already marked. */
    val onToggleAll: (Collection<Long>) -> Unit = {},
    val onCancel: () -> Unit = {},
    val onAskDelete: () -> Unit = {},
    val onConfirmDelete: () -> Unit = {},
    val onDismissDelete: () -> Unit = {},
)

/** [marked] with all of [ids] added, or, if they are all there already, with them taken away. */
internal fun toggleAll(marked: Set<Long>, ids: Collection<Long>): Set<Long> = if (marked.containsAll(ids)) marked - ids.toSet() else marked + ids

/** Downloading the rates of every pair in use. */
@Immutable
data class RateDownloadUi(
    val preferences: RatePreferences = RatePreferences(),
    val running: Boolean = false,
    /** The last download's outcome, until it has been shown. Null with [failed] means it broke off. */
    val result: RateDownloadResult? = null,
    val failed: Boolean = false,
    /** Whether the last download was of month-end history. */
    val history: Boolean = false,
    val settingsOpen: Boolean = false,
)

/** What the download controls can ask for. */
class RateDownloadActions(
    val onDownload: () -> Unit = {},
    val onDownloadHistory: () -> Unit = {},
    val onOpenSettings: () -> Unit = {},
    val onCloseSettings: () -> Unit = {},
    val onMode: (RateDownloadMode) -> Unit = {},
    val onAutomatic: (Boolean) -> Unit = {},
    val onResultShown: () -> Unit = {},
)

/** Pairs in code order, each with its rates newest first. */
internal fun groupRates(rates: List<ExchangeRateEntity>): Map<RatePair, List<RateRow>> =
    rates.groupBy { RatePair(it.fromCode, it.toCode) }
        .toSortedMap(compareBy({ it.from }, { it.to }))
        .mapValues { (_, list) -> list.sortedByDescending { it.date }.map { RateRow(it.id, it.date, typedDecimal(it.rate)) } }

/** [used] first, in the order given, then the rest of [known]. */
internal fun currencyOrder(known: List<String>, used: List<String>): List<String> {
    val first = used.distinct()
    return first + known.filter { it !in first }
}

@Composable
fun RatesRoute(onBack: () -> Unit, viewModel: RatesViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    RatesScreen(
        state, onBack, viewModel::add, viewModel::open, viewModel::change, viewModel::fetch, viewModel::save, viewModel::delete, viewModel::dismiss,
        viewModel.downloadActions, viewModel.selectionActions,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RatesScreen(
    state: RatesUiState,
    onBack: () -> Unit,
    onAdd: (RatePair?) -> Unit,
    onOpen: (RatePair, RateRow) -> Unit,
    onChange: ((RateDraft) -> RateDraft) -> Unit,
    onFetch: () -> Unit,
    onSave: () -> Unit,
    /** One rate, from its row's bin, after asking. */
    onDelete: (RateRow) -> Unit,
    onDismiss: () -> Unit,
    download: RateDownloadActions = RateDownloadActions(),
    selection: RateSelectionActions = RateSelectionActions(),
) {
    val marked = state.marked
    var deleting by remember { mutableStateOf<RateRow?>(null) }
    BackHandler(enabled = marked != null) { selection.onCancel() }
    val snackbar = remember { SnackbarHostState() }
    val message = downloadMessage(state.download, state.sourceNames)
    LaunchedEffect(message) {
        if (message != null) {
            snackbar.showSnackbar(message)
            download.onResultShown()
        }
    }
    var selectedKey by rememberSaveable { mutableStateOf<String?>(null) }
    val selected = state.pairs.firstOrNull { "${it.from}/${it.to}" == selectedKey } ?: state.pairs.firstOrNull()
    val format = remember { DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM) }
    Scaffold(
        topBar = {
            if (marked != null) {
                val inTab = selected?.let { state.rows[it] }.orEmpty().map { it.id }
                TopAppBar(
                    title = { Text(pluralStringResource(R.plurals.rates_selected, marked.size, marked.size)) },
                    navigationIcon = {
                        IconButton(onClick = selection.onCancel) {
                            Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.rates_select_done))
                        }
                    },
                    actions = {
                        IconButton(onClick = { selection.onToggleAll(inTab) }, enabled = inTab.isNotEmpty()) {
                            Icon(Icons.Filled.SelectAll, contentDescription = stringResource(R.string.rates_select_all))
                        }
                        IconButton(onClick = selection.onAskDelete, enabled = marked.isNotEmpty()) {
                            Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.rates_delete_selected))
                        }
                    },
                )
                return@Scaffold
            }
            TopAppBar(
                title = { Text(stringResource(R.string.rates_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.catalog_back))
                    }
                },
                actions = {
                    if (state.pairs.isNotEmpty()) {
                        IconButton(onClick = { selection.onStart(null) }) {
                            Icon(Icons.Filled.Checklist, contentDescription = stringResource(R.string.rates_select))
                        }
                    }
                    if (state.sourceNames.isNotEmpty()) {
                        if (state.download.running) {
                            CircularProgressIndicator(Modifier.padding(12.dp).size(24.dp), strokeWidth = 2.dp)
                        } else {
                            IconButton(onClick = download.onDownload) {
                                Icon(TalarekIcons.DownloadRates, contentDescription = stringResource(R.string.rates_download))
                            }
                        }
                        IconButton(onClick = download.onOpenSettings) {
                            Icon(Icons.Filled.Settings, contentDescription = stringResource(R.string.rates_download_settings))
                        }
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            if (marked == null) {
                FloatingActionButton(onClick = { onAdd(selected) }) {
                    Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.catalog_add))
                }
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (selected == null) {
                if (!state.loading) {
                    Column(
                        Modifier.fillMaxSize().padding(32.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) { Text(stringResource(R.string.rates_empty)) }
                }
                return@Column
            }
            // Pages that can be swiped, as on the accounts list's tabs; the pair shown is kept by its name, so a pair
            // added or removed before it does not change which one is shown.
            val selectedIndex = state.pairs.indexOf(selected)
            val pager = rememberPagerState(initialPage = selectedIndex) { state.pairs.size }
            val scope = rememberCoroutineScope()
            // Only a page the user settles on chooses the pair; a change in the pairs alone does not.
            val pairs by rememberUpdatedState(state.pairs)
            LaunchedEffect(pager) {
                snapshotFlow { pager.settledPage }.collect { page ->
                    pairs.getOrNull(page)?.let { selectedKey = "${it.from}/${it.to}" }
                }
            }
            LaunchedEffect(selectedIndex) { if (pager.settledPage != selectedIndex) pager.scrollToPage(selectedIndex) }
            PrimaryScrollableTabRow(selectedTabIndex = pager.currentPage.coerceIn(0, state.pairs.size - 1), edgePadding = 16.dp) {
                state.pairs.forEachIndexed { index, pair ->
                    Tab(
                        selected = pager.currentPage == index,
                        onClick = { scope.launch { pager.animateScrollToPage(index) } },
                        unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        text = { Text(stringResource(R.string.rates_pair, pair.from, pair.to)) },
                    )
                }
            }
            // Selecting works on the pair shown, so swiping waits until it ends; the tabs still switch.
            HorizontalPager(pager, Modifier.weight(1f), userScrollEnabled = marked == null) { page ->
                val pair = state.pairs[page]
                RatePage(pair, state.rows[pair].orEmpty(), marked, format, selection, onOpen) { deleting = it }
            }
        }
    }
    if (state.confirmDelete && marked != null) {
        AlertDialog(
            onDismissRequest = selection.onDismissDelete,
            title = { Text(pluralStringResource(R.plurals.rates_delete_question, marked.size, marked.size)) },
            text = { Text(stringResource(R.string.rates_delete_hint)) },
            confirmButton = { TextButton(onClick = selection.onConfirmDelete) { Text(stringResource(R.string.catalog_delete)) } },
            dismissButton = { TextButton(onClick = selection.onDismissDelete) { Text(stringResource(R.string.catalog_cancel)) } },
        )
    }
    deleting?.let { row ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(pluralStringResource(R.plurals.rates_delete_question, 1, 1)) },
            text = { Text(stringResource(R.string.rates_delete_hint)) },
            confirmButton = {
                TextButton({ onDelete(row); deleting = null }) {
                    Text(stringResource(R.string.catalog_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton({ deleting = null }) { Text(stringResource(R.string.catalog_cancel)) } },
        )
    }
    if (state.download.settingsOpen) DownloadSettingsSheet(state.download.preferences, state.sourceNames, state.download.running, download)
    state.draft?.let { RateDialog(state.currencies, state.sourceNames, it, onChange, onFetch, onSave, onDismiss) }
}

/** One pair's page: what its rates mean, then its rates by date, newest first. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RatePage(
    pair: RatePair,
    rows: List<RateRow>,
    marked: Set<Long>?,
    format: DateTimeFormatter,
    selection: RateSelectionActions,
    onOpen: (RatePair, RateRow) -> Unit,
    onDelete: (RateRow) -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        // Over the column of rates, ending where they end: before the bins, or at the edge while selecting.
        Text(
            stringResource(R.string.rates_meaning, pair.to, pair.from),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.End,
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = if (marked == null) 52.dp else 16.dp, top = 8.dp, bottom = 8.dp),
        )
        // Room below the last row, so that the add button never covers it.
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = RoomForAddButton)) {
            items(rows, key = { it.id }) { row ->
                val isMarked = marked != null && row.id in marked
                Row(
                    Modifier.fillMaxWidth()
                        .background(if (isMarked) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
                        .combinedClickable(
                            onClick = { if (marked != null) selection.onToggle(row.id) else onOpen(pair, row) },
                            onLongClick = { if (marked == null) selection.onStart(row.id) else selection.onToggle(row.id) },
                            onLongClickLabel = stringResource(R.string.rates_select),
                        )
                        .padding(start = 16.dp, end = if (marked == null) 4.dp else 16.dp)
                        .heightIn(min = 52.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (marked != null) Checkbox(checked = isMarked, onCheckedChange = null, modifier = Modifier.padding(end = 16.dp))
                    Text(row.date.format(format), Modifier.weight(1f))
                    Text(row.rate, style = MaterialTheme.typography.bodyLarge)
                    // A bin to delete just this rate, as on the groups and accounts screens; selecting deletes several.
                    if (marked == null) {
                        IconButton(onClick = { onDelete(row) }) {
                            Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.catalog_delete), tint = MaterialTheme.colorScheme.error)
                        }
                    }
                }
                HorizontalDivider()
            }
        }
    }
}

@Composable
private fun RateDialog(
    currencies: List<String>,
    sourceNames: String,
    draft: RateDraft,
    onChange: ((RateDraft) -> RateDraft) -> Unit,
    onFetch: () -> Unit,
    onSave: () -> Unit,
    onDismiss: () -> Unit,
) {
    var picking by rememberSaveable { mutableStateOf<String?>(null) }
    val none = stringResource(R.string.rates_choose)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (draft.id == null) R.string.rates_new else R.string.rates_edit)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                DateField(stringResource(R.string.rates_date), draft.date, { date -> onChange { it.copy(date = date) } }, Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val missing = stringResource(R.string.rates_required)
                    PickerField(
                        stringResource(R.string.rates_from),
                        draft.from ?: none,
                        Modifier.weight(1f),
                        error = missing.takeIf { draft.currencyMissing && draft.from == null },
                    ) { picking = FROM }
                    PickerField(
                        stringResource(R.string.rates_to),
                        draft.to ?: none,
                        Modifier.weight(1f),
                        error = missing.takeIf { draft.currencyMissing && draft.to == null },
                    ) { picking = TO }
                }
                NumberTextField(
                    value = draft.rateText,
                    onValueChange = { text -> onChange { it.copy(rateText = text) } },
                    label = { Text(stringResource(R.string.rates_rate)) },
                    supportingText = {
                        Text(
                            if (draft.rateBad) {
                                stringResource(R.string.rates_rate_bad)
                            } else {
                                stringResource(R.string.rates_meaning, draft.to ?: "…", draft.from ?: "…")
                            },
                        )
                    },
                    isError = draft.rateBad,
                    modifier = Modifier.fillMaxWidth(),
                )
                val inverse = parseRate(draft.rateText)?.let(::invertRate)
                if (inverse != null && draft.from != null && draft.to != null) {
                    Text(
                        stringResource(R.string.rates_inverse, draft.to, typedDecimal(inverse), draft.from),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                if (sourceNames.isNotEmpty()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton(onClick = onFetch, enabled = !draft.fetching) {
                            Text(stringResource(R.string.rates_fetch, sourceNames))
                        }
                        if (draft.fetching) CircularProgressIndicator(Modifier.padding(start = 12.dp).size(24.dp), strokeWidth = 2.dp)
                    }
                }
                draft.fetched?.let { FetchNoteText(it, sourceNames) }
                if (draft.problem != null) Text(problemText(draft.problem), color = MaterialTheme.colorScheme.error)
                if (draft.saveFailed) Text(stringResource(R.string.catalog_save_failed), color = MaterialTheme.colorScheme.error)
            }
        },
        // A rate is deleted with its row's bin, so the dialog only saves or cancels.
        confirmButton = { TextButton(onClick = onSave) { Text(stringResource(R.string.catalog_save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.catalog_cancel)) } },
    )
    picking?.let { side ->
        ChoiceDialog(
            title = stringResource(if (side == FROM) R.string.rates_from else R.string.rates_to),
            options = currencies.mapIndexed { index, code -> Choice(index.toLong(), code) },
            noneLabel = null,
            selected = currencies.indexOf(if (side == FROM) draft.from else draft.to).toLong().takeIf { it >= 0 },
            onPick = { picked ->
                picking = null
                val code = picked?.let { currencies[it.toInt()] }
                if (code != null) onChange { if (side == FROM) it.copy(from = code) else it.copy(to = code) }
            },
            onDismiss = { picking = null },
        )
    }
}

/** What the last download did, in a sentence, or null when there is nothing to say. */
@Composable
private fun downloadMessage(download: RateDownloadUi, sourceNames: String): String? {
    if (download.failed) return stringResource(R.string.catalog_save_failed)
    val result = download.result ?: return null
    if (result.pairs == 0) return stringResource(if (download.history) R.string.rates_history_nothing else R.string.rates_download_nothing)
    val parts = buildList {
        // "0 rates added" says nothing when another part explains why.
        if (result.added > 0 || result.pairs == result.added) {
            add(pluralStringResource(R.plurals.rates_download_added, result.added, result.added))
        }
        if (result.alreadyThere > 0) add(pluralStringResource(R.plurals.rates_download_there, result.alreadyThere, result.alreadyThere))
        if (result.notPublished > 0) add(pluralStringResource(R.plurals.rates_download_none, result.notPublished, result.notPublished))
        if (result.unavailable > 0) add(pluralStringResource(R.plurals.rates_download_unavailable, result.unavailable, result.unavailable, sourceNames))
    }
    return parts.joinToString(" ")
}

/** How rates download, as a sheet from the rates screen's gear: the one place for these options. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DownloadSettingsSheet(preferences: RatePreferences, sourceNames: String, running: Boolean, actions: RateDownloadActions) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    BottomSheet(onDismissRequest = actions.onCloseSettings, sheetState = sheet) {
        DownloadSettingsContent(preferences, sourceNames, running, actions, onAction = { action ->
            scope.launch { sheet.hide() }.invokeOnCompletion {
                actions.onCloseSettings()
                action()
            }
        })
    }
}

/**
 * The sheet's content: which rate to download and whether every day, applied as they are tapped, then the two
 * downloads, each closing the sheet so that its progress and result show on the screen.
 */
@Composable
internal fun DownloadSettingsContent(
    preferences: RatePreferences,
    sourceNames: String,
    running: Boolean,
    actions: RateDownloadActions,
    onAction: (() -> Unit) -> Unit = { it() },
) {
    val faint = MaterialTheme.colorScheme.onSurfaceVariant
    // The sheet scrolls it.
    Column(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 8.dp), verticalAlignment = Alignment.Bottom) {
            Text(stringResource(R.string.rates_download_settings), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.rates_sheet_source, sourceNames), style = MaterialTheme.typography.bodyMedium, color = faint)
        }
        Text(
            stringResource(R.string.rates_sheet_mode),
            Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
        )
        Column(Modifier.selectableGroup()) {
            listOf(
                Triple(RateDownloadMode.LATEST, R.string.rates_sheet_latest, R.string.rates_sheet_latest_hint),
                Triple(RateDownloadMode.MONTH_END, R.string.rates_sheet_month_end, R.string.rates_sheet_month_end_hint),
            ).forEach { (mode, label, hint) ->
                SheetRadio(stringResource(label), preferences.mode == mode, { actions.onMode(mode) }, stringResource(hint))
            }
        }
        ListItem(
            headlineContent = { Text(stringResource(R.string.rates_sheet_automatic)) },
            supportingContent = { Text(stringResource(R.string.rates_sheet_automatic_hint)) },
            leadingContent = { Icon(Icons.Filled.Update, contentDescription = null, tint = faint) },
            trailingContent = { Switch(checked = preferences.automatic, onCheckedChange = null) },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            modifier = Modifier.toggleable(value = preferences.automatic, role = Role.Switch) { actions.onAutomatic(it) }.padding(horizontal = 8.dp),
        )
        HorizontalDivider(Modifier.padding(vertical = 4.dp))
        ListItem(
            headlineContent = { Text(stringResource(R.string.rates_download)) },
            supportingContent = { Text(stringResource(R.string.rates_sheet_download_hint)) },
            leadingContent = { Icon(TalarekIcons.DownloadRates, contentDescription = null, tint = faint) },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            modifier = Modifier.clickable(enabled = !running) { onAction(actions.onDownload) }.padding(horizontal = 8.dp),
        )
        ListItem(
            headlineContent = { Text(stringResource(R.string.rates_history)) },
            supportingContent = { Text(stringResource(R.string.rates_sheet_history_hint)) },
            leadingContent = { Icon(Icons.Filled.History, contentDescription = null, tint = faint) },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            modifier = Modifier.clickable(enabled = !running) { onAction(actions.onDownloadHistory) }.padding(horizontal = 8.dp),
        )
    }
}

@Composable
private fun FetchNoteText(note: FetchNote, sourceNames: String) {
    val format = remember { DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM) }
    val text = when (note) {
        is FetchNote.Got -> stringResource(
            if (note.earlier) R.string.rates_fetched_earlier else R.string.rates_fetched,
            note.source,
            note.effectiveDate.format(format),
        )
        FetchNote.NotPublished -> stringResource(R.string.rates_fetch_none, sourceNames)
        FetchNote.Unavailable -> stringResource(R.string.rates_fetch_unavailable, sourceNames)
        FetchNote.Unsupported -> stringResource(R.string.rates_fetch_unsupported, sourceNames)
    }
    val color = if (note is FetchNote.Got) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error
    Text(text, style = MaterialTheme.typography.bodySmall, color = color)
}

private const val FROM = "from"
private const val TO = "to"
