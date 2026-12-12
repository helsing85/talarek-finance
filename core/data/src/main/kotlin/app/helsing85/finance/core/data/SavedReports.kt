package app.helsing85.finance.core.data

import androidx.room3.withWriteTransaction
import app.helsing85.finance.core.database.ReportEntity
import app.helsing85.finance.core.database.ReportIdElementEntity
import app.helsing85.finance.core.database.ReportTextElementEntity
import app.helsing85.finance.core.domain.report.Choice
import app.helsing85.finance.core.domain.report.ReportDefinition
import app.helsing85.finance.core.domain.report.ReportFilter
import app.helsing85.finance.core.domain.report.ReportPeriod
import app.helsing85.finance.core.domain.report.ReportType
import app.helsing85.finance.core.domain.report.SignFilter
import app.helsing85.finance.core.domain.report.TransferMode
import app.helsing85.finance.core.model.AccountId
import app.helsing85.finance.core.model.CategoryId
import app.helsing85.finance.core.model.CurrencyCode
import app.helsing85.finance.core.model.ProjectId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map

/** A saved report as the list shows it. */
data class SavedReport(val id: Long, val name: String, val type: ReportType)

/*
 * Saved reports keep the old app's encoding, so that they pass through its backups both ways:
 * element A is an account, C a category and P a project, each by id; category 0 and project 0 mean none, and category
 * -1 means transfers. Text element E is a payee, empty for none, and R a currency code. Transfers have no field of
 * their own: Only is the category list holding just -1; Include is -1 added to a non-empty list, or an empty list;
 * Exclude is a non-empty list without -1, or an empty list with element T.
 */
private const val ACCOUNT = "A"
private const val CATEGORY = "C"
private const val PROJECT = "P"
private const val EXCLUDE_TRANSFERS = "T"

// Talarek's own codes, which the old app never wrote: its files are only read, never written for it.
private const val ONLY_OUTSIDE = "O"
private const val INSIDE_ACCOUNT = "I"
private const val PAYEE = "E"
private const val CURRENCY = "R"
private const val NONE = 0L
private const val TRANSFERS = -1L

/** The element rows of [definition], before they get their report's id. */
fun encodeReportElements(definition: ReportDefinition): Pair<List<ReportIdElementEntity>, List<ReportTextElementEntity>> {
    val filter = definition.filter
    val ids = mutableListOf<ReportIdElementEntity>()
    fun id(element: String, id: Long, withChildren: Boolean = false) {
        ids += ReportIdElementEntity(reportId = 0, elementId = id, element = element, includeSubElements = withChildren && id > 0)
    }
    filter.accounts.sortedBy { it.value }.forEach { id(ACCOUNT, it.value) }
    val categoriesChosen = filter.choosesCategories
    when (filter.transfers) {
        TransferMode.ONLY -> id(CATEGORY, TRANSFERS)
        TransferMode.ONLY_OUTSIDE -> {
            id(CATEGORY, TRANSFERS)
            id(ONLY_OUTSIDE, 1)
        }
        TransferMode.INCLUDE, TransferMode.EXCLUDE, TransferMode.NEVER -> {
            if (filter.noCategory) id(CATEGORY, NONE)
            filter.categories.sortedBy { it.id.value }.forEach { id(CATEGORY, it.id.value, it.withChildren) }
            if (filter.transfers == TransferMode.INCLUDE && categoriesChosen) id(CATEGORY, TRANSFERS)
            if (filter.transfers != TransferMode.INCLUDE && !categoriesChosen) id(EXCLUDE_TRANSFERS, 1)
        }
    }
    filter.insideAccounts?.sortedBy { it.value }?.forEach { id(INSIDE_ACCOUNT, it.value) }
    if (filter.noProject) id(PROJECT, NONE)
    filter.projects.sortedBy { it.id.value }.forEach { id(PROJECT, it.id.value, it.withChildren) }
    val texts = filter.payees.sorted().map { ReportTextElementEntity(reportId = 0, text = it, element = PAYEE) } +
        filter.currencies.map { it.value }.sorted().map { ReportTextElementEntity(reportId = 0, text = it, element = CURRENCY) }
    return ids to texts
}

/** A stored report as a definition. [mainCurrency] stands in when none was stored. */
fun decodeReport(
    report: ReportEntity,
    ids: List<ReportIdElementEntity>,
    texts: List<ReportTextElementEntity>,
    mainCurrency: CurrencyCode,
): ReportDefinition {
    fun elements(code: String) = ids.filter { it.element.equals(code, ignoreCase = true) }
    val categories = elements(CATEGORY)
    val transfersChosen = categories.any { it.elementId < 0 }
    val others = categories.filter { it.elementId >= 0 }
    val transfers = when {
        transfersChosen && others.isEmpty() && elements(ONLY_OUTSIDE).isNotEmpty() -> TransferMode.ONLY_OUTSIDE
        transfersChosen -> if (others.isEmpty()) TransferMode.ONLY else TransferMode.INCLUDE
        others.isEmpty() -> if (elements(EXCLUDE_TRANSFERS).isNotEmpty()) TransferMode.EXCLUDE else TransferMode.INCLUDE
        else -> TransferMode.EXCLUDE
    }
    val projects = elements(PROJECT)
    fun textOf(code: String) = texts.filter { it.element.equals(code, ignoreCase = true) }.map { it.text }
    return ReportDefinition(
        type = ReportType.fromCode(report.type),
        period = ReportPeriod.fromCode(report.period),
        currency = report.currencyCode?.let { runCatching { CurrencyCode(it) }.getOrNull() } ?: mainCurrency,
        filter = ReportFilter(
            accounts = elements(ACCOUNT).map { AccountId(it.elementId) }.toSet(),
            categories = others.filter { it.elementId > 0 }.map { Choice(CategoryId(it.elementId), it.includeSubElements) }.toSet(),
            noCategory = others.any { it.elementId == NONE },
            projects = projects.filter { it.elementId > 0 }.map { Choice(ProjectId(it.elementId), it.includeSubElements) }.toSet(),
            noProject = projects.any { it.elementId == NONE },
            payees = textOf(PAYEE).toSet(),
            currencies = textOf(CURRENCY).mapNotNull { runCatching { CurrencyCode(it.uppercase()) }.getOrNull() }.toSet(),
            transfers = transfers,
            sign = SignFilter.fromCode(report.sign),
            insideAccounts = elements(INSIDE_ACCOUNT).takeIf { it.isNotEmpty() }?.map { AccountId(it.elementId) }?.toSet(),
        ),
    )
}

class SavedReportRepository(private val holder: DatabaseHolder) {
    @OptIn(ExperimentalCoroutinesApi::class)
    fun savedReports(): Flow<List<SavedReport>> = holder.database.filterNotNull()
        .flatMapLatest { it.reportDao().savedReports() }
        .map { rows -> rows.map { SavedReport(it.id, it.name, ReportType.fromCode(it.type)) } }

    /** The saved report [id], in the main currency if it has none of its own. */
    suspend fun load(id: Long): ReportDefinition? = holder.withDatabase { db ->
        val dao = db.reportDao()
        val mainCurrency = dao.mainCurrency()?.let(::CurrencyCode) ?: CurrencyCode("PLN")
        val report = dao.savedReport(id) ?: return@withDatabase null
        decodeReport(report, dao.idElements(id), dao.textElements(id), mainCurrency)
    }

    /**
     * Saves [definition] as [name], over the report [id] if given. A name another saved report of the same type has,
     * ignoring case, is refused, so that saving never replaces a report by surprise; reports of different types may
     * share a name, since the type always shows beside it.
     */
    suspend fun save(id: Long?, name: String, definition: ReportDefinition): CatalogResult = holder.withDatabase { db ->
        db.withWriteTransaction {
            val dao = db.reportDao()
            val trimmed = name.trim()
            when {
                trimmed.isEmpty() -> return@withWriteTransaction CatalogResult.Refused(CatalogProblem.NAME_BLANK)
                dao.allSavedReports().any { it.id != id && it.type == definition.type.code && it.name.equals(trimmed, ignoreCase = true) } ->
                    return@withWriteTransaction CatalogResult.Refused(CatalogProblem.NAME_TAKEN)
            }
            val entity = ReportEntity(
                id = id ?: 0,
                name = trimmed,
                type = definition.type.code,
                period = definition.period.code,
                sign = definition.filter.sign.code,
                currencyCode = definition.currency.value,
            )
            val reportId = if (id != null && dao.savedReport(id) != null) {
                dao.update(entity)
                dao.deleteIdElements(id)
                dao.deleteTextElements(id)
                id
            } else {
                dao.insert(entity.copy(id = 0))
            }
            val (ids, texts) = encodeReportElements(definition)
            dao.insertIdElements(ids.map { it.copy(reportId = reportId) })
            dao.insertTextElements(texts.map { it.copy(reportId = reportId) })
            CatalogResult.Done(reportId)
        }
    }

    suspend fun delete(id: Long) {
        holder.withDatabase { db -> db.withWriteTransaction { db.reportDao().deleteReport(id) } }
    }
}
