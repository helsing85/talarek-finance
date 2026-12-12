package app.helsing85.finance.feature.reports

import androidx.navigation3.runtime.NavKey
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
import kotlinx.serialization.Serializable

/** The list of report types. */
@Serializable
data object ReportsRouteKey : NavKey

/** One report, as [ReportSpec] describes it; [editFirst] opens its settings first, as a saved report's sheet asks. */
@Serializable
data class ReportRouteKey(val spec: ReportSpec, val editFirst: Boolean = false) : NavKey

@Serializable
data class ChoiceSpec(val id: Long, val withChildren: Boolean = false)

/**
 * A [ReportDefinition] in a form that a back stack can save. Type, period and sign use their stored codes. A null
 * [currency] means the main currency, the one most accounts use, decided when the report opens.
 */
@Serializable
data class ReportSpec(
    val type: String,
    val period: String,
    val currency: String? = null,
    val sign: String = SignFilter.ALL.code,
    val transfers: TransferMode = TransferMode.INCLUDE,
    val accounts: List<Long> = emptyList(),
    val categories: List<ChoiceSpec> = emptyList(),
    val noCategory: Boolean = false,
    val projects: List<ChoiceSpec> = emptyList(),
    val noProject: Boolean = false,
    val payees: List<String> = emptyList(),
    val currencies: List<String> = emptyList(),
    /** [ReportFilter.insideAccounts]: null unless a tap on an account or currency row kept the parent report's. */
    val insideAccounts: List<Long>? = null,
    /** The saved report this shows, which saving replaces. A drilled report is a new one and has none. */
    val savedId: Long? = null,
    val savedName: String? = null,
) {
    fun definition(mainCurrency: CurrencyCode): ReportDefinition = ReportDefinition(
        type = ReportType.fromCode(type),
        period = ReportPeriod.fromCode(period),
        currency = currency?.let(::CurrencyCode) ?: mainCurrency,
        filter = ReportFilter(
            accounts = accounts.map(::AccountId).toSet(),
            categories = categories.map { Choice(CategoryId(it.id), it.withChildren) }.toSet(),
            noCategory = noCategory,
            projects = projects.map { Choice(ProjectId(it.id), it.withChildren) }.toSet(),
            noProject = noProject,
            payees = payees.toSet(),
            currencies = currencies.map(::CurrencyCode).toSet(),
            transfers = transfers,
            sign = SignFilter.fromCode(sign),
            insideAccounts = insideAccounts?.map(::AccountId)?.toSet(),
        ),
    )

    companion object {
        fun of(type: ReportType) = ReportSpec(type.code, type.defaultPeriod.code)

        fun of(definition: ReportDefinition): ReportSpec {
            val filter = definition.filter
            return ReportSpec(
                type = definition.type.code,
                period = definition.period.code,
                currency = definition.currency.value,
                sign = filter.sign.code,
                transfers = filter.transfers,
                accounts = filter.accounts.map { it.value }.sorted(),
                categories = filter.categories.map { ChoiceSpec(it.id.value, it.withChildren) }.sortedBy { it.id },
                noCategory = filter.noCategory,
                projects = filter.projects.map { ChoiceSpec(it.id.value, it.withChildren) }.sortedBy { it.id },
                noProject = filter.noProject,
                payees = filter.payees.sorted(),
                currencies = filter.currencies.map { it.value }.sorted(),
                insideAccounts = filter.insideAccounts?.map { it.value }?.sorted(),
            )
        }
    }
}
