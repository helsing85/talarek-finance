package app.helsing85.finance.feature.reports

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.helsing85.finance.core.data.CATEGORY_PALETTE
import app.helsing85.finance.core.data.CatalogProblem
import app.helsing85.finance.core.data.CatalogResult
import app.helsing85.finance.core.data.SavedReportRepository
import app.helsing85.finance.core.data.ReportData
import app.helsing85.finance.core.model.AccountPicking
import app.helsing85.finance.core.data.LedgerRepository
import app.helsing85.finance.core.data.ReportLabels
import app.helsing85.finance.core.data.ReportRepository
import app.helsing85.finance.core.domain.report.DateRange
import app.helsing85.finance.core.domain.report.GroupKey
import app.helsing85.finance.core.domain.report.ReportCatalog
import app.helsing85.finance.core.domain.report.ReportDefinition
import app.helsing85.finance.core.domain.report.ReportResult
import app.helsing85.finance.core.domain.report.ReportType
import app.helsing85.finance.core.model.CurrencyCode
import app.helsing85.finance.core.platform.ExportResult
import app.helsing85.finance.core.platform.ReportExports
import app.helsing85.finance.core.model.TransactionStatus
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.LocalDate
import app.helsing85.finance.core.domain.defaultCurrency
import app.helsing85.finance.core.platform.CurrencySettings
import java.time.YearMonth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** A name that is either data or one of the app's own words, which the screen translates. */
sealed interface Label {
    data class Text(val text: String) : Label
    data object None : Label
    data object Transfers : Label
    data object Expenses : Label
    data object Incomes : Label
}

/** How a group is colored: a stored category color, the transfer color, the color for none, the money colors, or a palette color. */
sealed interface Swatch {
    data class Argb(val argb: Int) : Swatch
    data object Transfer : Swatch
    data object Nothing : Swatch
    data object Income : Swatch
    data object Expense : Swatch
}

@Immutable
data class GroupRow(val target: DrillTarget, val label: Label, val swatch: Swatch, val totalMinor: Long, val share: Double)

@Immutable
data class MonthRow(val month: YearMonth, val totalMinor: Long)

@Immutable
data class LineRow(
    val accountId: Long,
    val transactionId: Long,
    /** The schedule this line is a coming repetition of; such a line is not a stored transaction. */
    val scheduleId: Long? = null,
    val date: LocalDate,
    val title: Label,
    /** The account, and for a transfer the account on the other side, with [incoming] saying which way. */
    val account: String,
    val otherAccount: String?,
    val incoming: Boolean,
    val category: String?,
    val project: String?,
    val memo: String?,
    val status: TransactionStatus,
    val swatch: Swatch,
    val amountMinor: Long,
    val runningMinor: Long,
)

@Immutable
sealed interface ReportBody {
    data class Summary(val rows: List<GroupRow>, val totalMinor: Long) : ReportBody
    data class Monthly(val months: List<MonthRow>, val totalMinor: Long, val averageMinor: Long) : ReportBody
    data class CashFlow(val openingMinor: Long, val points: List<Pair<LocalDate, Long>>, val closingMinor: Long) : ReportBody
    data class Transactions(val lines: List<LineRow>, val totalMinor: Long) : ReportBody
}

@Immutable
data class ReportUiState(
    val spec: ReportSpec,
    val type: ReportType = ReportType.fromCode(spec.type),
    val loading: Boolean = true,
    val range: DateRange? = null,
    val currency: String = "",
    val exponent: Int = 2,
    /** Entries left out for want of an exchange rate. */
    val unconverted: Int = 0,
    val body: ReportBody? = null,
    val today: LocalDate = LocalDate.now(),
    /** What the parameters screen offers. */
    val labels: ReportLabels = ReportLabels(),
    /** The current report as the engine sees it, for drill-down. */
    val definition: ReportDefinition? = null,
    val catalog: ReportCatalog? = null,
) {
    /** The report that [target] opens as [type], or null before the report has loaded. */
    fun drill(target: DrillTarget, type: ReportType): ReportSpec? {
        val definition = definition ?: return null
        val catalog = catalog ?: return null
        return ReportSpec.of(DrillDown.drill(definition, target, type, catalog))
    }
}

/**
 * A report's currency unless one is chosen: the default currency chosen in the app while an account uses it, or else
 * the one most accounts use.
 */
fun mainCurrency(data: ReportData, chosen: CurrencyCode? = null): CurrencyCode =
    defaultCurrency(chosen, data.catalog.accountCurrencies.values.toList()) ?: CurrencyCode("PLN")

/** Works out [spec] on [data] and describes it for the screen. */
fun reportUiState(data: ReportData, spec: ReportSpec, today: LocalDate, chosen: CurrencyCode? = null): ReportUiState {
    val definition = spec.definition(mainCurrency(data, chosen))
    val result = data.run(definition, today)
    val labels = data.labels
    val body = when (result) {
        is ReportResult.Summary -> ReportBody.Summary(
            result.groups.mapIndexed { index, group ->
                GroupRow(DrillTarget.Group(group.key), labelOf(group.key, definition.type, labels), swatchOf(group.key, index, labels), group.totalMinor, result.share(group))
            },
            result.totalMinor,
        )
        is ReportResult.Monthly -> ReportBody.Monthly(result.months.map { MonthRow(it.month, it.totalMinor) }, result.totalMinor, result.averageMinor)
        is ReportResult.CashFlow -> ReportBody.CashFlow(result.openingMinor, result.points.map { it.date to it.balanceMinor }, result.closingMinor)
        is ReportResult.Transactions -> ReportBody.Transactions(
            result.lines.map { line ->
                val entry = line.entry
                val category = entry.categoryId?.let { labels.categoryPath(it.value) }
                LineRow(
                    accountId = entry.accountId.value,
                    transactionId = entry.transactionId.value,
                    scheduleId = entry.scheduleId?.value,
                    date = entry.date,
                    title = entry.payee?.takeIf { it.isNotBlank() }?.let(Label::Text) ?: if (entry.isTransfer) Label.Transfers else Label.None,
                    account = labels.accounts[entry.accountId.value]?.name.orEmpty(),
                    otherAccount = entry.transferAccountId?.let { labels.accounts[it.value]?.name.orEmpty() },
                    incoming = entry.received,
                    category = category,
                    project = entry.projectId?.let { labels.projectPath(it.value) },
                    memo = entry.memo,
                    status = entry.status,
                    swatch = when {
                        entry.isTransfer -> Swatch.Transfer
                        else -> entry.categoryId?.let { labels.categories[it.value]?.color }?.let(Swatch::Argb) ?: Swatch.Nothing
                    },
                    amountMinor = line.amountMinor,
                    runningMinor = line.runningMinor,
                )
            },
            result.totalMinor,
        )
    }
    return ReportUiState(
        spec = spec,
        type = definition.type,
        loading = false,
        range = result.range,
        currency = result.currency.code.value,
        exponent = result.currency.exponent,
        unconverted = result.unconverted.values.sum(),
        body = body,
        today = today,
        labels = labels,
        definition = definition,
        catalog = data.catalog,
    )
}

private fun labelOf(key: GroupKey, type: ReportType, labels: ReportLabels): Label = when (key) {
    is GroupKey.Category -> Label.Text(
        (if (type == ReportType.BY_SUBCATEGORY) labels.categoryPath(key.id.value) else labels.categories[key.id.value]?.name).orEmpty(),
    )
    is GroupKey.Project -> Label.Text(
        (if (type == ReportType.BY_SUBPROJECT) labels.projectPath(key.id.value) else labels.projects[key.id.value]?.name).orEmpty(),
    )
    is GroupKey.Payee -> Label.Text(key.name)
    is GroupKey.Account -> Label.Text(labels.accounts[key.id.value]?.name.orEmpty())
    is GroupKey.Currency -> Label.Text(key.code.value)
    GroupKey.NoCategory, GroupKey.NoProject, GroupKey.NoPayee -> Label.None
    GroupKey.Transfers -> Label.Transfers
    GroupKey.Expenses -> Label.Expenses
    GroupKey.Incomes -> Label.Incomes
}

/** Categories keep their own colors; other groups take palette colors in order of size. */
private fun swatchOf(key: GroupKey, index: Int, labels: ReportLabels): Swatch = when (key) {
    is GroupKey.Category -> labels.categories[key.id.value]?.color?.let(Swatch::Argb) ?: Swatch.Nothing
    GroupKey.NoCategory, GroupKey.NoProject, GroupKey.NoPayee -> Swatch.Nothing
    GroupKey.Transfers -> Swatch.Transfer
    GroupKey.Incomes -> Swatch.Income
    GroupKey.Expenses -> Swatch.Expense
    else -> Swatch.Argb(CATEGORY_PALETTE[index % CATEGORY_PALETTE.size])
}

/**
 * The name being typed to save a report, and why the last try was refused, if it was. [replacing] is the name of the
 * saved report that Save replaces, when one is open; then Save as new is offered too.
 */
@Immutable
data class SaveDraft(val name: String, val problem: CatalogProblem? = null, val failed: Boolean = false, val replacing: String? = null)

@HiltViewModel(assistedFactory = ReportViewModel.Factory::class)
class ReportViewModel @AssistedInject constructor(
    repository: ReportRepository,
    private val savedReports: SavedReportRepository,
    private val exports: ReportExports,
    private val currencySettings: CurrencySettings,
    private val displaySettings: app.helsing85.finance.core.platform.DisplaySettings,
    ledger: LedgerRepository,
    @Assisted initial: ReportSpec,
) : ViewModel() {
    /** What the account filter offers, closed accounts included. */
    val accountPicking: StateFlow<AccountPicking> = accountPickingFlow(displaySettings, ledger)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AccountPicking())

    /** The export name's options, remembered: the report's dates, and the moment of export. */
    val exportNaming: StateFlow<Pair<Boolean, Boolean>> = displaySettings.reportExportNaming
        .stateIn(viewModelScope, SharingStarted.Eagerly, true to false)

    fun setExportNaming(withRange: Boolean, withTime: Boolean) {
        viewModelScope.launch { displaySettings.setReportExportNaming(withRange, withTime) }
    }

    private val spec = MutableStateFlow(initial)

    /** The report being edited on the parameters screen, or null while the report shows. */
    private val _editing = MutableStateFlow<ReportSpec?>(null)
    val editing: StateFlow<ReportSpec?> = _editing.asStateFlow()

    val state: StateFlow<ReportUiState> = combine(repository.data(), spec, currencySettings.chosen) { data, spec, chosen ->
        reportUiState(data, spec, LocalDate.now(), chosen)
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ReportUiState(initial))

    /** How the last export went, until the message is closed. */
    private val _exported = MutableStateFlow<ExportResult?>(null)
    val exported: StateFlow<ExportResult?> = _exported.asStateFlow()

    fun export(fileName: String, text: String) {
        viewModelScope.launch { _exported.value = exports.export(fileName, text) }
    }

    fun dismissExported() {
        _exported.value = null
    }

    private val _saving = MutableStateFlow<SaveDraft?>(null)
    val saving: StateFlow<SaveDraft?> = _saving.asStateFlow()

    fun edit() {
        val current = spec.value
        _editing.value = state.value.definition?.let(ReportSpec::of)?.copy(savedId = current.savedId, savedName = current.savedName) ?: current
    }

    fun startSaving() {
        val current = spec.value
        _saving.value = SaveDraft(current.savedName.orEmpty(), replacing = current.savedName.takeIf { current.savedId != null })
    }

    fun renameSaved(name: String) {
        _saving.update { it?.copy(name = name, problem = null, failed = false) }
    }

    fun dismissSaving() {
        _saving.value = null
    }

    /**
     * Saves under the typed name; a report opened from the saved ones is replaced, keeping its place in the list, unless
     * [asNew] keeps it and saves another. Either way the open report is then the one just saved.
     */
    fun save(asNew: Boolean = false) {
        val draft = _saving.value ?: return
        val definition = state.value.definition ?: return
        val current = spec.value
        viewModelScope.launch {
            val result = try {
                savedReports.save(current.savedId.takeUnless { asNew }, draft.name, definition)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            when (result) {
                is CatalogResult.Done -> {
                    spec.value = current.copy(savedId = result.id, savedName = draft.name.trim())
                    _saving.value = null
                }
                is CatalogResult.Refused -> _saving.update { it?.copy(problem = result.problem) }
                null -> _saving.update { it?.copy(failed = true) }
            }
        }
    }

    fun change(draft: ReportSpec) {
        _editing.value = draft
    }

    /**
     * Shows the edited report. With [save], also replaces the saved report it came from, under its name, as a saved
     * report's Edit settings promises; a failure opens the save dialog, saying so.
     */
    fun apply(save: Boolean = false) {
        val draft = _editing.value ?: return
        spec.value = draft
        _editing.value = null
        val id = draft.savedId
        val name = draft.savedName
        if (!save || id == null || name == null) return
        val definition = draft.definition(state.value.definition?.currency ?: CurrencyCode("PLN"))
        viewModelScope.launch {
            val result = try {
                savedReports.save(id, name, definition)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            when (result) {
                is CatalogResult.Done -> Unit
                is CatalogResult.Refused -> _saving.value = SaveDraft(name, problem = result.problem, replacing = name)
                null -> _saving.value = SaveDraft(name, failed = true, replacing = name)
            }
        }
    }

    fun cancelEditing() {
        _editing.value = null
    }

    @AssistedFactory
    interface Factory {
        fun create(spec: ReportSpec): ReportViewModel
    }
}
