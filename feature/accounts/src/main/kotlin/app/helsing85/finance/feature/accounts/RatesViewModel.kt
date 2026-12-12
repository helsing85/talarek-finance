package app.helsing85.finance.feature.accounts

import app.helsing85.finance.core.platform.RateSettings
import app.helsing85.finance.core.data.RateDownloader
import app.helsing85.finance.core.data.RateDownloadResult
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.helsing85.finance.core.data.CatalogProblem
import app.helsing85.finance.core.data.CatalogRepository
import app.helsing85.finance.core.data.CatalogResult
import app.helsing85.finance.core.data.LedgerRepository
import app.helsing85.finance.core.data.knownCurrencies
import app.helsing85.finance.core.domain.parseRate
import app.helsing85.finance.core.domain.typedDecimal
import app.helsing85.finance.core.model.CurrencyCode
import app.helsing85.finance.core.rates.RateLookup
import app.helsing85.finance.core.rates.RateSources
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.LocalDate
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@HiltViewModel
class RatesViewModel @Inject constructor(
    private val catalog: CatalogRepository,
    ledger: LedgerRepository,
    private val sources: RateSources,
    private val downloader: RateDownloader,
    private val rateSettings: RateSettings,
) : ViewModel() {
    private var fetchJob: Job? = null
    private val download = MutableStateFlow(RateDownloadUi())
    private val marked = MutableStateFlow<Set<Long>?>(null)
    private val confirmDelete = MutableStateFlow(false)
    private val known = knownCurrencies()
    private val draft = MutableStateFlow<RateDraft?>(null)
    private var usualCurrency: String? = null

    private val content = combine(
        catalog.rates(),
        ledger.overview(LocalDate.now()),
        draft,
        rateSettings.preferences,
        download,
    ) { rates, overview, draft, preferences, download ->
        val byAccounts = overview.accounts.groupingBy { it.currencyCode }.eachCount().entries.sortedByDescending { it.value }.map { it.key }
        usualCurrency = byAccounts.firstOrNull()
        val rows = groupRates(rates)
        RatesUiState(
            loading = false,
            pairs = rows.keys.toList(),
            rows = rows,
            currencies = currencyOrder(known.map { it.code.value }, byAccounts + rows.keys.flatMap { listOf(it.from, it.to) }),
            draft = draft,
            sourceNames = sources.sources.joinToString(", ") { it.name },
            download = download.copy(preferences = preferences),
        )
    }

    val state: StateFlow<RatesUiState> = combine(content, marked, confirmDelete) { content, marked, confirm ->
        // A rate deleted or replaced meanwhile cannot stay marked.
        val ids = content.rows.values.flatten().map { it.id }.toSet()
        content.copy(marked = marked?.intersect(ids), confirmDelete = confirm && !marked.isNullOrEmpty())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), RatesUiState())

    val selectionActions = RateSelectionActions(
        onStart = { first -> marked.value = setOfNotNull(first) },
        onToggle = { id -> marked.update { set -> set?.let { if (id in it) it - id else it + id } } },
        onToggleAll = { ids -> marked.update { set -> set?.let { toggleAll(it, ids) } } },
        onCancel = {
            marked.value = null
            confirmDelete.value = false
        },
        onAskDelete = { if (!state.value.marked.isNullOrEmpty()) confirmDelete.value = true },
        onConfirmDelete = ::deleteMarked,
        onDismissDelete = { confirmDelete.value = false },
    )

    private fun deleteMarked() {
        val ids = state.value.marked.orEmpty()
        confirmDelete.value = false
        if (ids.isEmpty()) return
        viewModelScope.launch {
            val done = try {
                catalog.deleteRates(ids) is CatalogResult.Done
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            }
            // On failure the rates stay marked, so trying again is one tap.
            if (done) marked.value = null
        }
    }

    /** A new rate for [pair], today; without one, into the currency most accounts use. */
    fun add(pair: RatePair?) {
        draft.value = RateDraft(date = LocalDate.now(), from = pair?.from, to = pair?.to ?: usualCurrency)
    }

    fun open(pair: RatePair, row: RateRow) {
        draft.value = RateDraft(row.id, row.date, pair.from, pair.to, row.rate)
    }

    fun change(transform: (RateDraft) -> RateDraft) {
        fetchJob?.cancel()
        draft.update {
            it?.let(transform)?.copy(rateBad = false, currencyMissing = false, problem = null, saveFailed = false, fetching = false, fetched = null)
        }
    }

    val downloadActions = RateDownloadActions(
        onDownload = { run(history = false) { downloader.download(state.value.download.preferences.mode, LocalDate.now()) } },
        onDownloadHistory = { run(history = true) { downloader.downloadHistory(LocalDate.now()) } },
        onOpenSettings = { download.update { it.copy(settingsOpen = true) } },
        onCloseSettings = { download.update { it.copy(settingsOpen = false) } },
        onMode = { mode -> viewModelScope.launch { rateSettings.setMode(mode) } },
        onAutomatic = { on -> viewModelScope.launch { rateSettings.setAutomatic(on) } },
        onResultShown = { download.update { it.copy(result = null, failed = false) } },
    )

    private fun run(history: Boolean, work: suspend () -> RateDownloadResult) {
        if (download.value.running) return
        download.update { it.copy(running = true, result = null, failed = false, history = history, settingsOpen = false) }
        viewModelScope.launch {
            val result = try {
                work()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            download.update { it.copy(running = false, result = result, failed = result == null) }
        }
    }

    /** Fills in the rate in force on the chosen day, from the first source that has it. */
    fun fetch() {
        val current = draft.value ?: return
        val from = current.from
        val to = current.to
        if (from == null || to == null) {
            draft.update { it?.copy(currencyMissing = true) }
            return
        }
        if (from == to) {
            draft.update { it?.copy(problem = CatalogProblem.SAME_CURRENCY) }
            return
        }
        fetchJob?.cancel()
        draft.update { it?.copy(fetching = true, fetched = null, rateBad = false, problem = null) }
        fetchJob = viewModelScope.launch {
            val result = sources.rateOn(current.date, CurrencyCode(from), CurrencyCode(to))
            draft.update { latest ->
                when (result) {
                    is RateLookup.Found -> latest?.copy(
                        rateText = typedDecimal(result.rate),
                        fetching = false,
                        fetched = FetchNote.Got(result.source, result.effectiveDate, result.effectiveDate.isBefore(current.date)),
                    )
                    RateLookup.NotPublished -> latest?.copy(fetching = false, fetched = FetchNote.NotPublished)
                    RateLookup.Unavailable -> latest?.copy(fetching = false, fetched = FetchNote.Unavailable)
                    RateLookup.Unsupported -> latest?.copy(fetching = false, fetched = FetchNote.Unsupported)
                }
            }
        }
    }

    fun dismiss() {
        fetchJob?.cancel()
        draft.value = null
    }

    fun save() {
        val current = draft.value ?: return
        val rate = parseRate(current.rateText)
        val from = known.firstOrNull { it.code.value == current.from }
        val to = known.firstOrNull { it.code.value == current.to }
        if (rate == null || from == null || to == null) {
            draft.update { it?.copy(rateBad = rate == null, currencyMissing = from == null || to == null) }
            return
        }
        report { catalog.saveRate(current.id, current.date, from, to, rate) }
    }

    /** One rate, from its row's bin. */
    fun delete(row: RateRow) = report { catalog.deleteRates(listOf(row.id)) }

    private fun report(action: suspend () -> CatalogResult) {
        viewModelScope.launch {
            val result = try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            when (result) {
                is CatalogResult.Done -> draft.value = null
                is CatalogResult.Refused -> draft.update { it?.copy(problem = result.problem) }
                null -> draft.update { it?.copy(saveFailed = true) }
            }
        }
    }
}
