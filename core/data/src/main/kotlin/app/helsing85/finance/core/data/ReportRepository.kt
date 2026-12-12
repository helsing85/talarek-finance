package app.helsing85.finance.core.data

import app.helsing85.finance.core.database.LabelRow
import app.helsing85.finance.core.database.TalarekDatabase
import app.helsing85.finance.core.domain.report.DatedRate
import app.helsing85.finance.core.domain.report.RateTable
import app.helsing85.finance.core.domain.report.ReportCatalog
import app.helsing85.finance.core.domain.report.ReportDefinition
import app.helsing85.finance.core.domain.report.ReportEngine
import app.helsing85.finance.core.domain.report.ReportEntry
import app.helsing85.finance.core.domain.report.ReportResult
import app.helsing85.finance.core.model.AccountId
import app.helsing85.finance.core.model.CategoryId
import app.helsing85.finance.core.model.Currency
import app.helsing85.finance.core.model.CurrencyCode
import app.helsing85.finance.core.model.ProjectId
import app.helsing85.finance.core.model.SplitId
import app.helsing85.finance.core.model.TransactionId
import app.helsing85.finance.core.domain.schedule.Schedule
import app.helsing85.finance.core.domain.schedule.reportEntries
import java.time.DayOfWeek
import java.time.LocalDate
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.mapLatest

/** A name to show, with its parent's id and, for a category, its color as ARGB. */
data class ReportLabel(val id: Long, val parentId: Long?, val name: String, val color: Int?)

/** Names for showing reports and choosing their filters. */
class ReportLabels(
    val accounts: Map<Long, ReportLabel> = emptyMap(),
    val categories: Map<Long, ReportLabel> = emptyMap(),
    val projects: Map<Long, ReportLabel> = emptyMap(),
    val payees: List<String> = emptyList(),
    val currencies: List<String> = emptyList(),
) {
    /** `Parent: Child` for a child, as the rest of the app writes it. */
    fun categoryPath(id: Long): String? = path(categories, id)

    fun projectPath(id: Long): String? = path(projects, id)

    private fun path(labels: Map<Long, ReportLabel>, id: Long): String? {
        val label = labels[id] ?: return null
        val parent = label.parentId?.let(labels::get) ?: return label.name
        return "${parent.name}: ${label.name}"
    }
}

/**
 * Everything reports are worked out from, read at one moment. [entries] are the stored transactions; each report adds
 * the repetitions of [schedules] up to the end of its range.
 */
class ReportData(
    val entries: List<ReportEntry>,
    val catalog: ReportCatalog,
    val labels: ReportLabels = ReportLabels(),
    val schedules: List<Schedule> = emptyList(),
    val firstDayOfWeek: DayOfWeek = DayOfWeek.MONDAY,
) {
    fun run(definition: ReportDefinition, today: LocalDate): ReportResult =
        ReportEngine.run(definition, entriesThrough(definition.period.range(today).end), catalog, today)

    /** [entries] with the scheduled repetitions up to [last]. */
    fun entriesThrough(last: LocalDate): List<ReportEntry> {
        val scheduled = schedules.flatMap { it.reportEntries(last, firstDayOfWeek) }
        return if (scheduled.isEmpty()) entries else entries + scheduled
    }
}

class ReportRepository(
    private val holder: DatabaseHolder,
    private val shared: SharedFlows = SharedFlows(null),
    private val firstDayOfWeek: () -> DayOfWeek = ::localeWeekStart,
) {
    /**
     * Reads every entry with what is needed to count it. The whole history is read because a cash flow starts from
     * everything before its range; about 40,000 entries take a fraction of a second.
     */
    suspend fun load(): ReportData = holder.withDatabase { readReportData(it, firstDayOfWeek()) }

    /** [load] again after every change to what reports read, and after an import or restore. */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun data(): Flow<ReportData> = shared.share("report data") {
        // Shared app-wide and read soon after the start, so budgets and reports open with it in hand.
        holder.database.filterNotNull()
            .flatMapLatest { it.reportDao().changes() }
            .mapLatest { load() }
    }
}

suspend fun readReportData(database: TalarekDatabase, firstDayOfWeek: DayOfWeek = localeWeekStart()): ReportData {
    val dao = database.reportDao()
    val entries = dao.entries().map { row ->
        ReportEntry(
            transactionId = TransactionId(row.txnId),
            splitId = row.splitId?.let(::SplitId),
            date = row.date,
            accountId = AccountId(row.accountId),
            amountMinor = row.amountMinor,
            categoryId = row.categoryId?.let(::CategoryId),
            projectId = row.projectId?.let(::ProjectId),
            payee = row.payee,
            memo = row.memo,
            status = row.status,
            transferAccountId = row.transferAccountId?.let(::AccountId),
            received = row.received,
        )
    }
    val catalog = ReportCatalog(
        accountCurrencies = dao.accountCurrencies().associate { AccountId(it.id) to CurrencyCode(it.currencyCode) },
        currencies = dao.currencies().associate { CurrencyCode(it.code) to Currency(CurrencyCode(it.code), it.exponent) },
        categoryParents = dao.categoryParents().associate { CategoryId(it.id) to it.parentId?.let(::CategoryId) },
        projectParents = dao.projectParents().associate { ProjectId(it.id) to it.parentId?.let(::ProjectId) },
        rates = RateTable(dao.rates().map { DatedRate(it.date, CurrencyCode(it.fromCode), CurrencyCode(it.toCode), it.rate) }),
    )
    fun labels(rows: List<LabelRow>) = rows.associate { it.id to ReportLabel(it.id, it.parentId, it.name, it.color) }
    val labels = ReportLabels(
        accounts = labels(dao.accountLabels()),
        categories = labels(dao.categoryLabels()),
        projects = labels(dao.projectLabels()),
        payees = dao.payees(),
        currencies = catalog.accountCurrencies.values.map { it.value }.distinct().sorted(),
    )
    return ReportData(entries, catalog, labels, database.allSchedules(), firstDayOfWeek)
}
