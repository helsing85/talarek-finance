package app.helsing85.finance.core.data

import androidx.room3.Room
import app.helsing85.finance.core.database.CurrencyEntity
import app.helsing85.finance.core.database.ReportEntity
import app.helsing85.finance.core.database.ReportIdElementEntity
import app.helsing85.finance.core.database.TalarekDatabase
import app.helsing85.finance.core.database.talarekDefaults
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
import com.google.common.truth.Truth.assertThat
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SavedReportsTest {
    @get:Rule val folder = TemporaryFolder()

    private val pln = CurrencyCode("PLN")
    private lateinit var holder: DatabaseHolder
    private lateinit var reports: SavedReportRepository

    @Before
    fun setUp(): Unit = runBlocking {
        val file = File(folder.root, "test.db")
        holder = DatabaseHolder(Dispatchers.IO) { Room.databaseBuilder<TalarekDatabase>(file.path).talarekDefaults().build() }
        holder.ensureOpen()
        holder.withDatabase { it.ledgerDao().upsert(CurrencyEntity("PLN", 2)) }
        reports = SavedReportRepository(holder)
    }

    @After
    fun tearDown() {
        holder.database.value?.close()
    }

    private fun definition(filter: ReportFilter = ReportFilter()) =
        ReportDefinition(ReportType.BY_PAYEE, ReportPeriod.Days(-30, 0), filter, pln)

    private val everything = ReportFilter(
        accounts = setOf(AccountId(3), AccountId(1)),
        categories = setOf(Choice(CategoryId(10), withChildren = true), Choice(CategoryId(11))),
        noCategory = true,
        projects = setOf(Choice(ProjectId(5))),
        noProject = true,
        payees = setOf("", "Shop"),
        currencies = setOf(CurrencyCode("EUR")),
        sign = SignFilter.EXPENSES,
    )

    private fun roundTrip(filter: ReportFilter): ReportDefinition {
        val (ids, texts) = encodeReportElements(definition(filter))
        val entity = ReportEntity(1, "R", ReportType.BY_PAYEE.code, "D-30:0", filter.sign.code, "PLN")
        return decodeReport(entity, ids, texts, CurrencyCode("EUR"))
    }

    @Test
    fun `only with other accounts and the parent's inside accounts come back as saved`() {
        val drilled = ReportFilter(accounts = setOf(AccountId(1)), transfers = TransferMode.ONLY_OUTSIDE, insideAccounts = setOf(AccountId(1), AccountId(2)))
        assertThat(roundTrip(drilled)).isEqualTo(definition(drilled))
        val leaveOut = drilled.copy(transfers = TransferMode.EXCLUDE)
        assertThat(roundTrip(leaveOut)).isEqualTo(definition(leaveOut))
    }

    @Test
    fun `every filter comes back as it was saved, in each transfer mode`() {
        (TransferMode.entries - TransferMode.NEVER).forEach { mode ->
            val filter = everything.copy(transfers = mode)
            val expected = if (mode == TransferMode.ONLY || mode == TransferMode.ONLY_OUTSIDE) filter.copy(categories = emptySet(), noCategory = false) else filter
            assertThat(roundTrip(filter)).isEqualTo(definition(expected))
        }
        (TransferMode.entries - TransferMode.NEVER).forEach { mode ->
            assertThat(roundTrip(ReportFilter(transfers = mode))).isEqualTo(definition(ReportFilter(transfers = mode)))
        }
    }

    @Test
    fun `transfers are stored as the old app stores them`() {
        fun codes(filter: ReportFilter) = encodeReportElements(definition(filter)).first.map { it.element + it.elementId }
        assertThat(codes(ReportFilter(transfers = TransferMode.ONLY))).containsExactly("C-1")
        assertThat(codes(ReportFilter(transfers = TransferMode.EXCLUDE))).containsExactly("T1")
        assertThat(codes(ReportFilter(transfers = TransferMode.INCLUDE))).isEmpty()
        assertThat(codes(ReportFilter(categories = setOf(Choice(CategoryId(4)))))).containsExactly("C4", "C-1")
        assertThat(codes(ReportFilter(categories = setOf(Choice(CategoryId(4))), transfers = TransferMode.EXCLUDE))).containsExactly("C4")
    }

    @Test
    fun `a report from an old backup reads its transfers right`() {
        val entity = ReportEntity(1, "Old", "PieByCategories", "M0", "All", null)
        fun element(id: Long, code: String = "C") = ReportIdElementEntity(reportId = 1, elementId = id, element = code)
        fun mode(vararg elements: ReportIdElementEntity) = decodeReport(entity, elements.toList(), emptyList(), pln).filter.transfers
        assertThat(mode(element(-1))).isEqualTo(TransferMode.ONLY)
        assertThat(mode(element(-1), element(7))).isEqualTo(TransferMode.INCLUDE)
        assertThat(mode(element(7))).isEqualTo(TransferMode.EXCLUDE)
        assertThat(mode(element(1, "T"))).isEqualTo(TransferMode.EXCLUDE)
        assertThat(mode()).isEqualTo(TransferMode.INCLUDE)
        assertThat(decodeReport(entity, emptyList(), emptyList(), pln).currency).isEqualTo(pln)
    }

    @Test
    fun `saves, lists, replaces and deletes`() = runBlocking {
        val id = (reports.save(null, "  Food  ", definition(everything)) as CatalogResult.Done).id
        assertThat(reports.savedReports().first()).containsExactly(SavedReport(id, "Food", ReportType.BY_PAYEE))
        assertThat(reports.load(id)).isEqualTo(definition(everything))

        val changed = definition(ReportFilter(sign = SignFilter.INCOMES)).copy(type = ReportType.MONTHLY)
        assertThat(reports.save(id, "Food", changed)).isEqualTo(CatalogResult.Done(id))
        assertThat(reports.load(id)).isEqualTo(changed)

        assertThat(reports.save(null, "food", changed)).isEqualTo(CatalogResult.Refused(CatalogProblem.NAME_TAKEN))
        assertThat(reports.save(null, " ", changed)).isEqualTo(CatalogResult.Refused(CatalogProblem.NAME_BLANK))

        reports.delete(id)
        assertThat(reports.savedReports().first()).isEmpty()
        assertThat(holder.withDatabase { it.reportDao().idElements(id) }).isEmpty()
    }

    @Test
    fun `a name is unique within a report type only`() = runBlocking {
        val cashFlow = definition().copy(type = ReportType.CASH_FLOW)
        val byCategory = definition().copy(type = ReportType.BY_CATEGORY)
        val first = (reports.save(null, "Food", cashFlow) as CatalogResult.Done).id
        val second = (reports.save(null, "food", byCategory) as CatalogResult.Done).id
        assertThat(reports.savedReports().first().map { it.type })
            .containsExactly(ReportType.CASH_FLOW, ReportType.BY_CATEGORY)

        assertThat(reports.save(null, "FOOD", cashFlow)).isEqualTo(CatalogResult.Refused(CatalogProblem.NAME_TAKEN))
        // Saving over a report keeps its own name, and changing its type to one that has the name is refused.
        assertThat(reports.save(first, "Food", cashFlow)).isEqualTo(CatalogResult.Done(first))
        assertThat(reports.save(first, "Food", byCategory)).isEqualTo(CatalogResult.Refused(CatalogProblem.NAME_TAKEN))
        assertThat(reports.load(second)?.type).isEqualTo(ReportType.BY_CATEGORY)
    }
}
