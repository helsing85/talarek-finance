package app.helsing85.finance.feature.reports

import app.helsing85.finance.core.domain.report.Choice
import app.helsing85.finance.core.domain.report.GroupKey
import app.helsing85.finance.core.domain.report.ReportDefinition
import app.helsing85.finance.core.domain.report.ReportFilter
import app.helsing85.finance.core.domain.report.ReportPeriod
import app.helsing85.finance.core.domain.report.ReportType
import app.helsing85.finance.core.domain.report.SignFilter
import app.helsing85.finance.core.domain.report.TransferMode
import app.helsing85.finance.core.model.AccountId
import app.helsing85.finance.core.model.CategoryId
import app.helsing85.finance.core.model.CurrencyCode
import com.google.common.truth.Truth.assertThat
import java.time.YearMonth
import kotlinx.serialization.json.Json
import org.junit.Test

class ReportLogicTest {
    private val pln = CurrencyCode("PLN")
    private val catalog = SampleReports.data.catalog
    private val byCategory = ReportDefinition(ReportType.BY_CATEGORY, ReportPeriod.ThisMonth, ReportFilter(), pln)
    private val food = DrillTarget.Group(GroupKey.Category(CategoryId(SampleReports.FOOD)))

    @Test
    fun `a spec survives the back stack and gives back its definition`() {
        val definition = byCategory.copy(
            period = ReportPeriod.Days(-10, 5),
            filter = ReportFilter(
                accounts = setOf(AccountId(1)),
                categories = setOf(Choice(CategoryId(10), withChildren = true)),
                noProject = true,
                payees = setOf("", "Shop"),
                transfers = TransferMode.EXCLUDE,
                sign = SignFilter.INCOMES,
                insideAccounts = setOf(AccountId(1), AccountId(2)),
            ),
        )
        val spec = ReportSpec.of(definition)
        val restored = Json.decodeFromString<ReportSpec>(Json.encodeToString(spec))
        assertThat(restored.definition(CurrencyCode("EUR"))).isEqualTo(definition)
    }

    @Test
    fun `a new spec takes the main currency`() {
        assertThat(ReportSpec.of(ReportType.MONTHLY).definition(pln).currency).isEqualTo(pln)
        assertThat(ReportSpec.of(ReportType.MONTHLY).definition(pln).period).isEqualTo(ReportPeriod.ThisYear)
        assertThat(mainCurrency(SampleReports.data)).isEqualTo(pln)
        assertThat(mainCurrency(SampleReports.data, chosen = app.helsing85.finance.core.model.CurrencyCode("EUR"))).isEqualTo(app.helsing85.finance.core.model.CurrencyCode("EUR"))
        assertThat(mainCurrency(SampleReports.data, chosen = app.helsing85.finance.core.model.CurrencyCode("CHF"))).isEqualTo(pln)
    }

    @Test
    fun `a tap opens subcategories of a category, otherwise the transactions`() {
        assertThat(DrillDown.tapType(byCategory, food)).isEqualTo(ReportType.BY_SUBCATEGORY)
        assertThat(DrillDown.tapType(byCategory.copy(type = ReportType.BY_SUBCATEGORY), food)).isEqualTo(ReportType.TRANSACTIONS)
        assertThat(DrillDown.tapType(byCategory, DrillTarget.Group(GroupKey.Transfers))).isEqualTo(ReportType.TRANSACTIONS)
    }

    @Test
    fun `drilling into a category keeps it with its children and leaves transfers out`() {
        val drilled = DrillDown.drill(byCategory, food, ReportType.BY_SUBCATEGORY, catalog)
        assertThat(drilled.filter.categories).containsExactly(Choice(CategoryId(SampleReports.FOOD), withChildren = true))
        assertThat(drilled.filter.transfers).isEqualTo(TransferMode.EXCLUDE)
        assertThat(drilled.period).isEqualTo(ReportPeriod.ThisMonth)
    }

    @Test
    fun `children chosen before stay chosen when their parent is drilled`() {
        val groceries = Choice(CategoryId(SampleReports.GROCERIES))
        val definition = byCategory.copy(filter = ReportFilter(categories = setOf(groceries, Choice(CategoryId(SampleReports.HOME)))))
        assertThat(DrillDown.drill(definition, food, ReportType.TRANSACTIONS, catalog).filter.categories).containsExactly(groceries)
    }

    @Test
    fun `the special groups narrow as the old app did`() {
        fun drill(key: GroupKey) = DrillDown.drill(byCategory, DrillTarget.Group(key), ReportType.TRANSACTIONS, catalog).filter
        assertThat(drill(GroupKey.Transfers).transfers).isEqualTo(TransferMode.ONLY)
        assertThat(drill(GroupKey.NoCategory).noCategory).isTrue()
        assertThat(drill(GroupKey.NoPayee).payees).containsExactly("")
        assertThat(drill(GroupKey.Expenses).sign).isEqualTo(SignFilter.EXPENSES)
        assertThat(drill(GroupKey.Account(AccountId(2))).accounts).containsExactly(AccountId(2))
    }

    @Test
    fun `under Leave out the Transfers row opens only transfers with other accounts`() {
        val leaveOut = byCategory.copy(filter = ReportFilter(accounts = setOf(AccountId(1)), transfers = TransferMode.EXCLUDE))
        val transfers = DrillDown.drill(leaveOut, DrillTarget.Group(GroupKey.Transfers), ReportType.TRANSACTIONS, catalog).filter
        assertThat(transfers.transfers).isEqualTo(TransferMode.ONLY_OUTSIDE)
        assertThat(transfers.accounts).containsExactly(AccountId(1))
    }

    @Test
    fun `an account row keeps the parent report's accounts as inside`() {
        val leaveOut = byCategory.copy(type = ReportType.BY_ACCOUNT, filter = ReportFilter(accounts = setOf(AccountId(1), AccountId(2)), transfers = TransferMode.EXCLUDE))
        val one = DrillDown.drill(leaveOut, DrillTarget.Group(GroupKey.Account(AccountId(1))), ReportType.TRANSACTIONS, catalog).filter
        assertThat(one.accounts).containsExactly(AccountId(1))
        assertThat(one.insideAccounts).containsExactly(AccountId(1), AccountId(2))
        val included = leaveOut.copy(filter = leaveOut.filter.copy(transfers = TransferMode.INCLUDE))
        assertThat(DrillDown.drill(included, DrillTarget.Group(GroupKey.Account(AccountId(1))), ReportType.TRANSACTIONS, catalog).filter.insideAccounts).isNull()
    }

    @Test
    fun `a month opens on its own dates, and a monthly analysis on its own period`() {
        val monthly = byCategory.copy(type = ReportType.MONTHLY, period = ReportPeriod.ThisYear)
        val march = DrillDown.drill(monthly, DrillTarget.Month(YearMonth.of(2026, 3)), ReportType.BY_CATEGORY, catalog)
        assertThat(march.period.code).isEqualTo("C2026-03-01:2026-03-31")
        assertThat(DrillDown.drill(byCategory, food, ReportType.MONTHLY, catalog).period).isEqualTo(ReportPeriod.ThisYear)
    }

    @Test
    fun `a long press offers only reports that divide something`() {
        val choices = DrillDown.drillChoices(byCategory, food)
        assertThat(choices).contains(ReportType.BY_SUBCATEGORY)
        assertThat(choices).doesNotContain(ReportType.BY_CATEGORY)
        assertThat(choices.last()).isEqualTo(ReportType.TRANSACTIONS)
        val oneAccount = byCategory.copy(type = ReportType.BY_PAYEE, filter = ReportFilter(accounts = setOf(AccountId(1)), sign = SignFilter.EXPENSES))
        val narrowed = DrillDown.drillChoices(oneAccount, DrillTarget.Group(GroupKey.Payee("Shop")))
        assertThat(narrowed).containsNoneOf(ReportType.BY_ACCOUNT, ReportType.BY_PAYEE, ReportType.EXPENSE_INCOME)
        // Subcategories and subprojects, as on a budget's period, from any report.
        assertThat(narrowed).containsAtLeast(ReportType.BY_SUBCATEGORY, ReportType.BY_SUBPROJECT)
        assertThat(DrillDown.drillChoices(byCategory, food)).contains(ReportType.BY_SUBPROJECT)
        // Not where there is nothing to divide.
        assertThat(DrillDown.drillChoices(byCategory, DrillTarget.Group(GroupKey.NoCategory))).doesNotContain(ReportType.BY_SUBCATEGORY)
        assertThat(DrillDown.drillChoices(byCategory, DrillTarget.Group(GroupKey.Transfers))).doesNotContain(ReportType.BY_SUBCATEGORY)
        val byProject = byCategory.copy(type = ReportType.BY_PROJECT)
        assertThat(DrillDown.drillChoices(byProject, DrillTarget.Group(GroupKey.NoProject))).doesNotContain(ReportType.BY_SUBPROJECT)
        val bySubcategory = byCategory.copy(type = ReportType.BY_SUBCATEGORY)
        assertThat(DrillDown.drillChoices(bySubcategory, food)).doesNotContain(ReportType.BY_SUBCATEGORY)
    }

    @Test
    fun `the screen state names groups and keeps category colors`() {
        val state = SampleReports.state(ReportSpec.of(ReportType.BY_CATEGORY))
        val body = state.body as ReportBody.Summary
        assertThat(body.rows.first().label).isEqualTo(Label.Text("Salary"))
        assertThat(body.rows.map { it.label }).contains(Label.Transfers)
        assertThat(body.rows.first { it.label == Label.Text("Food") }.swatch).isEqualTo(Swatch.Argb(0xFF2E7D32.toInt()))
        assertThat(state.drill(food, ReportType.BY_SUBCATEGORY)!!.type).isEqualTo(ReportType.BY_SUBCATEGORY.code)
    }

    @Test
    fun `parents in a filter take their children, children stand alone`() {
        val labels = SampleReports.data.labels.categories
        val options = treeOptions(labels, "None")
        assertThat(options.first().key).isEqualTo(NONE_KEY)
        assertThat(options.map { it.label }).containsAtLeast("Food", "Groceries", "Restaurants").inOrder()
        assertThat(treeChoices(setOf(NONE_KEY, "10", "11"), labels)).containsExactly(ChoiceSpec(10, true), ChoiceSpec(11, false)).inOrder()
    }
}
