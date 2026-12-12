package app.helsing85.finance.feature.datatools

import kotlinx.serialization.json.Json
import kotlinx.serialization.Serializable
import app.helsing85.finance.core.platform.DisplaySettings
import app.helsing85.finance.core.data.picking
import app.helsing85.finance.core.model.AccountPicking
import java.time.format.DateTimeFormatter
import java.time.LocalDateTime
import android.net.Uri
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.helsing85.finance.core.data.FileImportOptions
import app.helsing85.finance.core.data.FileImportResult
import app.helsing85.finance.core.data.LedgerRepository
import app.helsing85.finance.core.data.needsAccount
import app.helsing85.finance.core.database.AccountOverviewRow
import app.helsing85.finance.core.domain.defaultCurrency
import app.helsing85.finance.core.domain.interchange.DateStyle
import app.helsing85.finance.core.domain.interchange.FileContents
import app.helsing85.finance.core.domain.interchange.FileProblem
import app.helsing85.finance.core.domain.interchange.QifOptions
import app.helsing85.finance.core.domain.interchange.ReadResult
import app.helsing85.finance.core.domain.report.DateRange
import app.helsing85.finance.core.model.CurrencyCode
import app.helsing85.finance.core.platform.CurrencySettings
import app.helsing85.finance.core.platform.ExportRequest
import app.helsing85.finance.core.platform.ExportResult
import app.helsing85.finance.core.platform.FileEncoding
import app.helsing85.finance.core.platform.FileExchange
import app.helsing85.finance.core.platform.FileFormat
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.LocalDate
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@Immutable
/**
 * Dates to fill in From and To with, worked out on the day: a shortcut only, the dates stay editable and are what is
 * exported. [EVERYTHING] runs from the first transaction's day to the last's.
 */
enum class ExportPeriod {
    TODAY,
    YESTERDAY,
    LAST_7_DAYS,
    LAST_30_DAYS,
    EVERYTHING,
    ;

    /** The dates on [today]; [EVERYTHING] takes [span], or today alone when there are no transactions. */
    fun range(today: LocalDate, span: DateRange?): DateRange = when (this) {
        TODAY -> DateRange(today, today)
        YESTERDAY -> today.minusDays(1).let { DateRange(it, it) }
        LAST_7_DAYS -> DateRange(today.minusDays(6), today)
        LAST_30_DAYS -> DateRange(today.minusDays(29), today)
        EVERYTHING -> span ?: DateRange(today, today)
    }
}

data class ExportForm(
    val format: FileFormat = FileFormat.QIF,
    val from: LocalDate,
    val to: LocalDate,
    /** Empty means all. */
    val accounts: Set<Long> = emptySet(),
    val dateStyle: DateStyle = DateStyle.ISO,
    val decimalComma: Boolean = false,
    val withoutAccounts: Boolean = false,
    val transfersOnce: Boolean = false,
    val encoding: FileEncoding = FileEncoding.UTF8,
    val fileName: String,
    /**
     * The export's dates, then the moment of export, follow the name, as in
     * `Talarek Export 2026-01-01_2026-12-31 2026-11-20_19-30-12.qif`. Both remembered.
     */
    val withRange: Boolean = true,
    val withTime: Boolean = false,
) {
    val rangeValid: Boolean get() = from <= to

    /** From and To filled in with [period]'s dates on [today]. */
    fun withPeriod(period: ExportPeriod, today: LocalDate, span: DateRange?): ExportForm =
        period.range(today, span).let { copy(from = it.start, to = it.end) }

    /** The name the file gets when exported at [now], without its extension. */
    fun nameAt(now: LocalDateTime): String =
        fileName.trim() + (if (withRange) " ${from}_$to" else "") + (if (withTime) " " + now.format(EXPORT_STAMP) else "")

    fun request(now: LocalDateTime = LocalDateTime.now()) = ExportRequest(
        format, DateRange(from, to), accounts, QifOptions(dateStyle, decimalComma, withoutAccounts, transfersOnce), encoding, nameAt(now),
    )

    companion object {
        /** This year, every account, named after today. */
        fun initial(today: LocalDate) = ExportForm(from = today.withDayOfYear(1), to = today.withMonth(12).withDayOfMonth(31), fileName = "Talarek Export")
    }
}

/** A file read and waiting to be imported. */
@Immutable
data class ReadFile(
    val uri: Uri,
    val name: String,
    val format: FileFormat,
    /** How it was read; changing either reads it again. */
    val encoding: FileEncoding,
    val usDates: Boolean,
    val contents: FileContents,
    /** Accounts the file names that do not exist yet. */
    val newAccounts: List<String>,
    val fallbackAccount: Long? = null,
    val newAccountCurrency: CurrencyCode,
) {
    val needsAccount: Boolean get() = contents.needsAccount
    val ready: Boolean get() = !needsAccount || fallbackAccount != null

    /** What the review shows of the file. */
    val overview: ImportOverview get() = importOverview(contents, namedAccounts(contents), newAccounts)
}

sealed interface FilesMessage {
    data class Exported(val result: ExportResult) : FilesMessage
    data class Unreadable(val name: String, val problem: FileProblem?) : FilesMessage
    data class Imported(val result: FileImportResult) : FilesMessage
}

@Immutable
data class FilesUiState(
    val export: ExportForm,
    val read: ReadFile? = null,
    val working: Boolean = false,
    val message: FilesMessage? = null,
    val accounts: List<AccountOverviewRow> = emptyList(),
    val currencies: List<String> = emptyList(),
    /** The accounts as the pickers offer them, under their groups when Settings asks for it. */
    val picking: AccountPicking = AccountPicking(),
)

@HiltViewModel
class FilesViewModel @Inject constructor(
    private val exchange: FileExchange,
    ledger: LedgerRepository,
    private val currencySettings: CurrencySettings,
    private val displaySettings: DisplaySettings,
) : ViewModel() {
    private val form = MutableStateFlow(FilesUiState(ExportForm.initial(LocalDate.now())))

    /** The choices last used, remembered across visits; the export's are in [form] too, once loaded. */
    private var choices = FileChoices()

    init {
        viewModelScope.launch {
            choices = displaySettings.fileChoices.first()?.let(FileChoices::decode) ?: FileChoices()
            form.update { it.copy(export = choices.applyTo(it.export)) }
        }
    }

    private fun remember(update: (FileChoices) -> FileChoices) {
        choices = update(choices)
        val text = choices.encode()
        viewModelScope.launch { displaySettings.setFileChoices(text) }
    }

    fun setExportNaming(withRange: Boolean, withTime: Boolean) = changeExport { it.copy(withRange = withRange, withTime = withTime) }

    val state: StateFlow<FilesUiState> = combine(
        form,
        ledger.editorChoices(LocalDate.now()),
        ledger.overview(LocalDate.now()),
        displaySettings.accountsByGroup,
    ) { state, choices, overview, byGroup ->
        state.copy(
            accounts = choices.accounts,
            // The most used first, as the currency picker offers them before the rest.
            currencies = choices.accounts.groupingBy { it.currencyCode }.eachCount().entries
                .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key }).map { it.key },
            picking = overview.picking(byGroup, choices.accounts),
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), form.value)

    fun changeExport(transform: (ExportForm) -> ExportForm) = form.update { it.copy(export = transform(it.export)) }

    /** Fills in From and To with [period]'s dates; Whole database reads the first and last day first. */
    fun fillExportDates(period: ExportPeriod) {
        viewModelScope.launch {
            val span = if (period == ExportPeriod.EVERYTHING) exchange.transactionSpan() else null
            form.update { it.copy(export = it.export.withPeriod(period, LocalDate.now(), span)) }
        }
    }

    /** Reads the open file again with another encoding. */
    fun setImportEncoding(encoding: FileEncoding) {
        val read = form.value.read ?: return
        readFile(read.uri, read.name, encoding, read.usDates, keep = read)
    }

    /** Reads the open file again with dates taken the other way. */
    fun setUsDates(us: Boolean) {
        val read = form.value.read ?: return
        readFile(read.uri, read.name, read.encoding, us, keep = read)
    }

    fun dismissMessage() = form.update { it.copy(message = null) }

    fun export() {
        val export = form.value.export.takeIf { it.rangeValid } ?: return
        val request = export.request()
        work {
            exchange.export(request).also { if (it is ExportResult.Done) remember { c -> c.withExport(export) } }.let(FilesMessage::Exported)
        }
    }

    /** Reads a picked file with the choices last used for its format. */
    fun onFilePicked(uri: Uri, name: String) {
        val choice = choices.importFor(formatOf(name))
        readFile(uri, name, choice.encoding(), choice.usDates, keep = null)
    }

    private fun readFile(uri: Uri, name: String, encoding: FileEncoding, usDates: Boolean, keep: ReadFile?) {
        work {
            when (val read = exchange.read(uri, name, encoding, usDates, LocalDate.now())) {
                is ReadResult.Refused -> FilesMessage.Unreadable(name, read.problem)
                is ReadResult.Read -> {
                    val accounts = state.value.accounts
                    val currency = defaultCurrency(currencySettings.chosen.first(), accounts.map { CurrencyCode(it.currencyCode) }) ?: CurrencyCode("PLN")
                    val file = ReadFile(uri, name, formatOf(name), encoding, usDates, read.contents, newAccounts(namedAccounts(read.contents), accounts.map { it.name }), newAccountCurrency = currency)
                    // Read again with other choices: what the user picked for the import stays.
                    form.update { it.copy(read = keep?.let { k -> file.copy(fallbackAccount = k.fallbackAccount, newAccountCurrency = k.newAccountCurrency) } ?: file) }
                    null
                }
            }
        }
    }

    fun chooseFallback(id: Long) = form.update { it.copy(read = it.read?.copy(fallbackAccount = id)) }

    fun chooseNewAccountCurrency(code: String) = form.update { it.copy(read = it.read?.copy(newAccountCurrency = CurrencyCode(code))) }

    fun cancelImport() = form.update { it.copy(read = null) }

    fun import() {
        val read = form.value.read?.takeIf { it.ready } ?: return
        form.update { it.copy(read = null) }
        remember { it.withImport(read.format, ImportChoice(read.encoding.name, read.usDates)) }
        work { FilesMessage.Imported(exchange.import(read.contents, FileImportOptions(read.fallbackAccount, read.newAccountCurrency))) }
    }

    private fun work(block: suspend () -> FilesMessage?) {
        if (form.value.working) return
        form.update { it.copy(working = true, message = null) }
        viewModelScope.launch {
            val message = try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                FilesMessage.Unreadable("", null)
            }
            form.update { it.copy(working = false, message = message) }
        }
    }
}

private val EXPORT_STAMP: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss")

private fun formatOf(name: String): FileFormat = if (name.endsWith(FileFormat.QIF.extension, ignoreCase = true)) FileFormat.QIF else FileFormat.CSV

/** How a QIF or a CSV file was last read: as the old app's settings, one pair per format. */
@Serializable
data class ImportChoice(val encoding: String = FileEncoding.UTF8.name, val usDates: Boolean = false) {
    fun encoding(): FileEncoding = FileEncoding.entries.firstOrNull { it.name == encoding } ?: FileEncoding.UTF8
}

/**
 * The Export and import choices last used: the export's, all but its dates, which start at this year each time, and each
 * format's import. Kept as text in the display settings, so they also travel in backups.
 */
@Serializable
data class FileChoices(
    val format: String? = null,
    val accounts: List<Long> = emptyList(),
    val dateStyle: String? = null,
    val decimalComma: Boolean = false,
    val withoutAccounts: Boolean = false,
    val transfersOnce: Boolean = false,
    val encoding: String? = null,
    val fileName: String? = null,
    val withRange: Boolean = true,
    val withTime: Boolean = false,
    val imports: Map<String, ImportChoice> = emptyMap(),
) {
    fun applyTo(form: ExportForm): ExportForm = form.copy(
        format = FileFormat.entries.firstOrNull { it.name == format } ?: form.format,
        accounts = accounts.toSet(),
        dateStyle = DateStyle.entries.firstOrNull { it.name == dateStyle } ?: form.dateStyle,
        decimalComma = decimalComma,
        withoutAccounts = withoutAccounts,
        transfersOnce = transfersOnce,
        encoding = FileEncoding.entries.firstOrNull { it.name == encoding } ?: form.encoding,
        fileName = fileName?.takeIf { it.isNotBlank() } ?: form.fileName,
        withRange = withRange,
        withTime = withTime,
    )

    fun withExport(form: ExportForm): FileChoices = copy(
        format = form.format.name,
        accounts = form.accounts.sorted(),
        dateStyle = form.dateStyle.name,
        decimalComma = form.decimalComma,
        withoutAccounts = form.withoutAccounts,
        transfersOnce = form.transfersOnce,
        encoding = form.encoding.name,
        fileName = form.fileName.trim(),
        withRange = form.withRange,
        withTime = form.withTime,
    )

    fun importFor(format: FileFormat): ImportChoice = imports[format.name] ?: ImportChoice()

    fun withImport(format: FileFormat, choice: ImportChoice): FileChoices = copy(imports = imports + (format.name to choice))

    fun encode(): String = json.encodeToString(serializer(), this)

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun decode(text: String): FileChoices? = runCatching { json.decodeFromString(serializer(), text) }.getOrNull()
    }
}
