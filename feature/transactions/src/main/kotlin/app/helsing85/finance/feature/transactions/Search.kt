package app.helsing85.finance.feature.transactions

import app.helsing85.finance.core.designsystem.datedAheadIcon
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.material3.Checkbox
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.background
import androidx.activity.compose.BackHandler
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.shareIn
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material.icons.filled.Tune
import app.helsing85.finance.core.designsystem.formatMoney
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.helsing85.finance.core.data.LedgerRepository
import app.helsing85.finance.core.database.SearchRow
import app.helsing85.finance.core.designsystem.AmountWithStatus
import app.helsing85.finance.core.designsystem.DotText
import app.helsing85.finance.core.designsystem.TalarekIcons
import app.helsing85.finance.core.designsystem.LeadingIcon
import app.helsing85.finance.core.designsystem.PayeeLine
import app.helsing85.finance.core.domain.foldForSearch
import app.helsing85.finance.core.model.TransactionStatus
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import app.helsing85.finance.core.designsystem.FastScroller
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.lazy.rememberLazyListState



/**
 * One result: a whole transaction, or one line of a split, as the account searched sees it. [splitLine] marks a line of
 * a split. A result is found by its own [texts], and a line also by its transaction's payee and memo in [context], but
 * only alongside a word of its own. Both hold one folded text per [SearchField], in its order, folded once, so that
 * each keystroke need not do it again.
 */
@Immutable
data class SearchHit(
    val key: String,
    val txnId: Long,
    val ownerAccountId: Long,
    val accountName: String,
    val date: LocalDate,
    val amountMinor: Long,
    val currencyCode: String,
    val exponent: Int,
    val status: TransactionStatus,
    val payee: String?,
    val kind: LineKind,
    val projectName: String?,
    val memo: String?,
    val splitLine: Boolean,
    val texts: List<String>,
    val context: List<String> = NO_TEXTS,
    /** The line's own category. */
    val categoryId: Long? = null,
)

/**
 * Exactly the transactions of one payee, or the lines with one memo and category ([categoryId] null for none), as the
 * payee and memo lists open them; no query.
 */
@kotlinx.serialization.Serializable
@Immutable
data class SearchFilter(val payee: String? = null, val memo: String? = null, val categoryId: Long? = null) {
    val title: String get() = payee ?: memo.orEmpty()
}

/** The hits [filter] picks: a payee's whole transactions, or every line with the memo under the category. */
internal fun filtered(hits: List<SearchHit>, filter: SearchFilter): List<SearchHit> = when {
    filter.payee != null -> hits.filter { !it.splitLine && it.payee == filter.payee }
    filter.memo != null -> hits.filter { it.memo == filter.memo && it.categoryId == filter.categoryId }
    else -> emptyList()
}

/**
 * The results to search through: everything, as the account that holds it sees it, or only what [accountId] lists,
 * which includes transfers arriving from elsewhere, at the amount and status they have there.
 */
internal fun hitsOf(rows: List<SearchRow>, accountId: Long? = null): List<SearchHit> {
    // Payees, memos, categories and projects repeat across tens of thousands of rows, so each is folded once.
    val folded = HashMap<String, String>()
    fun fold(text: String) = folded.getOrPut(text) { foldForSearch(text) }
    return rows.mapNotNull { row -> hitOf(row, accountId, ::fold) }
}

/**
 * What each of [accountIds] lists, as one list in the rows' order: a transfer between two of them shows on both sides,
 * as on their own lists, the arriving side with its own key.
 */
internal fun hitsOfAccounts(rows: List<SearchRow>, accountIds: Set<Long>): List<SearchHit> {
    val folded = HashMap<String, String>()
    fun fold(text: String) = folded.getOrPut(text) { foldForSearch(text) }
    return rows.flatMap { row ->
        listOfNotNull(
            row.accountId.takeIf { it in accountIds }?.let { hitOf(row, it, ::fold) },
            row.targetAccountId?.takeIf { it in accountIds && it != row.accountId }?.let { id -> hitOf(row, id, ::fold)?.let { it.copy(key = it.key + " in") } },
        )
    }
}

internal val NO_TEXTS = List(SearchField.entries.size) { "" }

private fun hitOf(row: SearchRow, accountId: Long?, fold: (String) -> String): SearchHit? = run {
    val arriving = accountId != null && row.targetAccountId == accountId
    if (accountId != null && row.accountId != accountId && !arriving) return@run null
    val target = row.targetAccountName
    val kind = when {
        arriving -> if (row.targetAmountMinor!! >= 0) LineKind.TransferFrom(row.accountName) else LineKind.TransferTo(row.accountName)
        target != null && (row.amountMinor < 0 || (row.amountMinor == 0L && (row.targetAmountMinor ?: 0) >= 0)) -> LineKind.TransferTo(target)
        target != null -> LineKind.TransferFrom(target)
        row.splitCount == 1 && row.oneLineTargetName != null -> transferKindOf(row.oneLineTargetName!!, arriving = row.amountMinor > 0)
        row.splitCount == 1 && row.oneLineCategoryName != null ->
            LineKind.Category(row.oneLineCategoryName!!.replace(":", ": "), row.oneLineCategoryColor)
        row.splitCount == 1 -> LineKind.Uncategorized
        row.splitCount > 0 -> LineKind.Split(row.splitCount)
        row.categoryName != null -> LineKind.Category(row.categoryName!!.replace(":", ": "), row.categoryColor)
        else -> LineKind.Uncategorized
    }
    SearchHit(
        key = "${row.txnId} ${row.splitId}",
        txnId = row.txnId,
        ownerAccountId = row.accountId,
        accountName = if (arriving) target!! else row.accountName,
        date = row.date,
        amountMinor = if (arriving) row.targetAmountMinor!! else row.amountMinor,
        currencyCode = if (arriving) row.targetCurrencyCode!! else row.currencyCode,
        exponent = if (arriving) row.targetExponent!! else row.exponent,
        status = if (arriving) row.targetStatus!! else row.status,
        payee = row.payee?.takeIf { it.isNotBlank() },
        kind = kind,
        projectName = row.projectName?.replace(":", ": "),
        memo = row.memo?.takeIf { it.isNotBlank() },
        splitLine = row.splitId != 0L,
        // A line that arrives in the account searched stands there on its own, under the transaction's payee.
        texts = if (row.splitId == 0L || arriving) {
            listOf(fold(row.payee.orEmpty()), listOfNotNull(row.memo, row.txnMemo).joinToString("\n") { fold(it) }, fold(row.categoryName.orEmpty()), fold(row.projectName.orEmpty()))
        } else {
            listOf("", fold(row.memo.orEmpty()), fold(row.categoryName.orEmpty()), fold(row.projectName.orEmpty()))
        },
        context = if (row.splitId == 0L || arriving) NO_TEXTS else listOf(fold(row.payee.orEmpty()), fold(row.txnMemo.orEmpty()), "", ""),
        categoryId = row.categoryId,
    )
}

/**
 * Every word must appear in one of the chosen [fields] of the result, in any order. A split line needs at least one
 * word of its own: a search for a payee finds the whole transaction, not each of its lines.
 */
internal fun matches(hits: List<SearchHit>, query: String, fields: Set<SearchField> = SearchField.entries.toSet()): List<SearchHit> {
    val words = foldForSearch(query).split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (words.isEmpty() || fields.isEmpty()) return emptyList()
    val chosen = fields.map { it.ordinal }.sorted().toIntArray()
    fun ownHas(hit: SearchHit, word: String) = chosen.any { word in hit.texts[it] }
    fun contextHas(hit: SearchHit, word: String) = chosen.any { word in hit.context[it] }
    return hits.filter { hit -> words.all { ownHas(hit, it) || contextHas(hit, it) } && words.any { ownHas(hit, it) } }
}

/** [accountName] is set when the search covers only that account. */
@Immutable
data class SearchUiState(
    val query: String = "",
    val results: List<SearchHit> = emptyList(),
    val accountName: String? = null,
    /** The rows are still loading, or the shown results are for an earlier query. */
    val searching: Boolean = false,
    /** The chosen rows, by key, while choosing; null otherwise. */
    val selected: Set<String>? = null,
    /** Set when the screen shows one payee's or memo's transactions, with no query field. */
    val filterTitle: String? = null,
    /** Filters on that show results with no words typed. */
    val narrowed: Boolean = false,
    /** The results' sums, one per currency. */
    val totals: List<CurrencyTotal> = emptyList(),
)

/** Choosing results to delete, as the account list does: a long press or Select starts it. */
class SearchSelection(
    val onStart: () -> Unit = {},
    val onToggle: (String) -> Unit = {},
    val onAll: () -> Unit = {},
    val onCancel: () -> Unit = {},
    val onDelete: () -> Unit = {},
)

/**
 * The results of one query and its [options], so that results never pass for those of the query typed since. [asked]
 * is false when there was nothing to search for; [totals] are the results' sums per currency.
 */
data class SearchAnswer(
    val query: String,
    val hits: List<SearchHit>,
    val options: SearchOptions = SearchOptions(),
    val asked: Boolean = true,
    val totals: List<CurrencyTotal> = emptyList(),
)

/**
 * Search's rows, read and prepared once for the whole app rather than each time search opens: reading every
 * transaction and split line (tens of thousands of rows in a large database) takes seconds on a phone. [warm] starts it in the
 * background after Talarek starts. It keeps following changes while search was used in the last 10 minutes, and after
 * that keeps its last rows, which a new search shows at once while fresh ones are read.
 */
@javax.inject.Singleton
class SearchIndex @javax.inject.Inject constructor(repository: LedgerRepository) {
    private val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.Default)

    val rows: kotlinx.coroutines.flow.SharedFlow<List<SearchRow>> = repository.searchRows()
        .shareIn(scope, SharingStarted.WhileSubscribed(stopTimeoutMillis = 10 * 60_000L), replay = 1)

    /** Every account's search, prepared once. */
    val allHits: kotlinx.coroutines.flow.SharedFlow<List<SearchHit>> = rows.map { hitsOf(it, null) }
        .shareIn(scope, SharingStarted.WhileSubscribed(stopTimeoutMillis = 10 * 60_000L), replay = 1)

    /** Starts reading in the background, and logs how long reading and preparing took: times and a count, no data. */
    fun warm() {
        scope.launch {
            val start = System.nanoTime()
            val read = rows.first()
            val readMs = (System.nanoTime() - start) / 1_000_000
            allHits.first()
            val allMs = (System.nanoTime() - start) / 1_000_000
            android.util.Log.i("TalarekSpeed", "search index: ${read.size} rows read in $readMs ms, ready in $allMs ms")
        }
    }
}

@Composable
fun SearchRoute(key: SearchRouteKey, onBack: () -> Unit, onOpen: (accountId: Long, txnId: Long) -> Unit) {
    val viewModel = hiltViewModel<SearchViewModel, SearchViewModel.Factory>(key = key.toString()) { it.create(key.accountId, key.filter) }
    val query by viewModel.query.collectAsStateWithLifecycle()
    val answer by viewModel.answer.collectAsStateWithLifecycle()
    val accountName by viewModel.accountName.collectAsStateWithLifecycle()
    val options by viewModel.options.collectAsStateWithLifecycle()
    val accounts by viewModel.accountPicking.collectAsStateWithLifecycle()
    val narrowed = key.filter == null && options.narrows(viewModel.withAccounts)
    val searching = if (key.filter != null) {
        answer == null
    } else {
        (query.isNotBlank() || narrowed) && (answer?.query != query || answer?.options != options)
    }
    val selected by viewModel.selected.collectAsStateWithLifecycle()
    val deleting by viewModel.deleting.collectAsStateWithLifecycle()
    BackHandler(enabled = selected != null, onBack = viewModel::stopSelecting)
    SearchScreen(
        SearchUiState(query, answer?.hits.orEmpty(), accountName, searching, selected, key.filter?.title, narrowed, answer?.totals.orEmpty()),
        viewModel::changeQuery,
        onBack,
        onOpen,
        SearchSelection(viewModel::startSelecting, viewModel::toggle, viewModel::toggleAll, viewModel::stopSelecting, viewModel::askToDelete),
        filtering = if (key.filter == null) SearchFiltering(options, viewModel.withAccounts, accounts, viewModel::changeOptions, viewModel::clearOptions) else null,
    )
    deleting?.let { ManyDeleteDialog(it, onConfirm = viewModel::confirmDelete, onCancel = viewModel::cancelDelete) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(
    state: SearchUiState,
    onQuery: (String) -> Unit,
    onBack: () -> Unit,
    onOpen: (Long, Long) -> Unit,
    selection: SearchSelection = SearchSelection(),
    filtering: SearchFiltering? = null,
) {
    val selected = state.selected
    var showFilters by rememberSaveable { mutableStateOf(false) }
    val queryFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    // Once, when the screen opens: the field is ready to type in. Saved, so coming back from a transaction or turning
    // the phone does not open the keyboard again.
    var focusedOnOpen by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!focusedOnOpen && state.filterTitle == null) {
            queryFocus.requestFocus()
            keyboard?.show()
        }
        focusedOnOpen = true
    }
    Scaffold(
        topBar = {
            if (selected != null) {
                TopAppBar(
                    title = { Text(pluralStringResource(R.plurals.transactions_selected, selected.size, selected.size)) },
                    navigationIcon = {
                        IconButton(onClick = selection.onCancel) {
                            Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.transactions_select_done))
                        }
                    },
                    actions = {
                        IconButton(onClick = selection.onAll) {
                            Icon(Icons.Filled.SelectAll, contentDescription = stringResource(R.string.transactions_select_all))
                        }
                        IconButton(onClick = selection.onDelete, enabled = selected.isNotEmpty()) {
                            Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.editor_delete))
                        }
                    },
                )
            } else {
                TopAppBar(
                    title = {
                        Text(
                            state.filterTitle ?: state.accountName?.let { stringResource(R.string.search_title_account, it) } ?: stringResource(R.string.search_title),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.transactions_back))
                        }
                    },
                    actions = {
                        if (state.results.isNotEmpty()) {
                            IconButton(onClick = selection.onStart) {
                                Icon(Icons.Filled.Checklist, contentDescription = stringResource(R.string.transactions_select))
                            }
                        }
                    },
                )
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()) {
            if (state.filterTitle == null) OutlinedTextField(
                value = state.query,
                onValueChange = onQuery,
                label = { Text(stringResource(R.string.search_hint)) },
                singleLine = true,
                trailingIcon = {
                    Row {
                        if (state.query.isNotEmpty()) {
                            IconButton(onClick = { onQuery("") }) {
                                Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.search_clear))
                            }
                        }
                        if (filtering != null) {
                            IconButton(onClick = { showFilters = true }) {
                                val count = filtering.options.activeCount(filtering.withAccounts)
                                BadgedBox(badge = { if (count > 0) Badge { Text(count.toString()) } }) {
                                    Icon(Icons.Filled.Tune, contentDescription = stringResource(R.string.search_filters))
                                }
                            }
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).focusRequester(queryFocus),
            )
            if (filtering != null) ActiveFilterChips(filtering) { showFilters = true }
            when {
                state.filterTitle == null && state.query.isBlank() && !state.narrowed -> Hint(stringResource(if (state.accountName != null) R.string.search_start_account else R.string.search_start))
                // Never "nothing" before the search has run: the earlier results stay, under a bar, until the new ones come.
                state.searching && state.results.isEmpty() -> {
                    LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp))
                    Hint(stringResource(R.string.search_searching))
                }
                state.results.isEmpty() -> Hint(stringResource(R.string.search_nothing))
                else -> {
                    if (state.searching) LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp))
                    Text(
                        // The count, then the results' sum in each currency.
                        (listOf(stringResource(R.string.search_count, state.results.size)) +
                            state.totals.map { formatMoney(it.minor, it.currencyCode, it.exponent) }).joinToString(" · "),
                        Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    val list = rememberLazyListState()
                    val bubbleFormat = remember { DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM) }
                    Box(Modifier.fillMaxSize()) {
                        LazyColumn(Modifier.fillMaxSize(), state = list) {
                            items(state.results, key = { it.key }) { hit ->
                                ResultRow(
                                    hit,
                                    showAccount = state.accountName == null,
                                    selected = selected?.let { hit.key in it },
                                    onLongClick = { if (selected == null) selection.onStart(); selection.onToggle(hit.key) },
                                ) { if (selected != null) selection.onToggle(hit.key) else onOpen(hit.ownerAccountId, hit.txnId) }
                                HorizontalDivider()
                            }
                        }
                        FastScroller(list, Modifier.matchParentSize()) { index -> state.results.getOrNull(index)?.date?.format(bubbleFormat) }
                    }
                }
            }
        }
    }
    if (showFilters && filtering != null) {
        SearchFiltersSheet(filtering, count = state.results.size.takeIf { state.narrowed || state.query.isNotBlank() }) { showFilters = false }
    }
}

@Composable
private fun Hint(text: String) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) { Text(text) }
}

/** As in an account's list: date and account, payee, what it was for, and the memo on a line of its own. A split's line says so. */
@Composable
private fun ResultRow(hit: SearchHit, showAccount: Boolean, selected: Boolean? = null, onLongClick: () -> Unit = {}, onClick: () -> Unit) {
    val dateFormat = remember { DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM) }
    val small = MaterialTheme.typography.bodySmall
    val faint = MaterialTheme.colorScheme.onSurfaceVariant
    val kind = kindText(hit.kind)
    // One line of a split: the icon goes before what it was for, wherever that is shown.
    val split = LeadingIcon(TalarekIcons.SplitLine, stringResource(R.string.search_split_line)).takeIf { hit.splitLine }
    Row(
        Modifier.fillMaxWidth()
            .then(if (selected == true) Modifier.background(MaterialTheme.colorScheme.secondaryContainer) else Modifier)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        if (selected != null) {
            Checkbox(checked = selected, onCheckedChange = null, modifier = Modifier.align(Alignment.CenterVertically).padding(end = 16.dp))
        }
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            DotText(listOfNotNull(hit.date.format(dateFormat), hit.accountName.takeIf { showAccount }).joinToString(" · "), null, datedAheadIcon(hit.date))
            PayeeLine(hit.payee, kind, kindColor(hit.kind), insteadIcon = split)
            val shownKind = kind.takeIf { hit.payee != null }
            val dot = kindColor(hit.kind).takeIf { hit.payee != null }
            if (shownKind != null || hit.projectName != null) DotText(shownKind, dot, split.takeIf { hit.payee != null }, project = hit.projectName)
            hit.memo?.let { DotText(it, null) }
        }
        Column(horizontalAlignment = Alignment.End) {
            // The mark goes on the date's line, the amount beside the payee.
            AmountWithStatus(hit.amountMinor, hit.currencyCode, hit.exponent, hit.status)
        }
    }
}

private fun transferKindOf(account: String, arriving: Boolean) =
    if (arriving) LineKind.TransferFrom(account) else LineKind.TransferTo(account)

/** [marked] with all of [keys] added, or, if they are all there already, with them taken away. */
internal fun toggledAllKeys(marked: Set<String>, keys: Collection<String>): Set<String> =
    if (marked.containsAll(keys)) marked - keys.toSet() else marked + keys
