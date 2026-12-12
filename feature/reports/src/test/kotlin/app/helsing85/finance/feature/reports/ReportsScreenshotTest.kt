package app.helsing85.finance.feature.reports

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import app.helsing85.finance.core.model.AccountPickGroup
import app.helsing85.finance.core.model.AccountPicking
import app.helsing85.finance.core.model.PickAccount
import app.helsing85.finance.core.designsystem.MultiChoiceDialog
import app.helsing85.finance.core.designsystem.accountOptions
import app.helsing85.finance.core.data.SavedReport
import app.helsing85.finance.core.designsystem.ChoiceSheetContent
import app.helsing85.finance.core.designsystem.TalarekTheme
import app.helsing85.finance.core.domain.report.ReportType
import app.helsing85.finance.core.domain.report.TransferMode
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Every report screen with made-up data, never real data, in light and dark. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w400dp-h800dp-xhdpi")
class ReportsScreenshotTest(private val dark: Boolean) {
    @get:Rule val compose = createComposeRule()

    private fun shot(name: String, content: @Composable () -> Unit) {
        compose.setContent { TalarekTheme(darkTheme = dark, dynamicColor = false, content = content) }
        compose.onRoot().captureRoboImage("build/screenshots/$name-${if (dark) "dark" else "light"}.png")
    }

    private fun report(name: String, spec: ReportSpec) = shot(name) { ReportScreen(SampleReports.state(spec), {}, {}, { _, _ -> }, { _, _ -> }) }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "dark={0}")
        fun themes(): List<Array<Any>> = listOf(arrayOf(false), arrayOf(true))
    }

    @Test
    fun reports() = shot("reports") {
        ReportsScreen({}, {}, listOf(SavedReport(1, "Food this year", ReportType.BY_SUBCATEGORY), SavedReport(2, "Last 90 days", ReportType.CASH_FLOW), SavedReport(3, "Savings", ReportType.CASH_FLOW)))
    }

    /** Cash flow's saved reports folded away: its number and arrow stay, By subcategory's report still shows. */
    @Test
    fun reportsCollapsed() = shot("reports-collapsed") {
        ReportsScreen(
            {}, {}, listOf(SavedReport(1, "Food this year", ReportType.BY_SUBCATEGORY), SavedReport(2, "Last 90 days", ReportType.CASH_FLOW), SavedReport(3, "Savings", ReportType.CASH_FLOW)),
            collapsed = setOf(ReportType.CASH_FLOW.code),
        )
    }

    @Test
    fun saved() = report("report-saved", ReportSpec.of(ReportType.EXPENSE_INCOME).copy(savedId = 1, savedName = "Household"))

    @Test
    fun byCategory() = report("report-by-category", ReportSpec.of(ReportType.BY_CATEGORY).copy(transfers = TransferMode.EXCLUDE))

    @Test
    fun byPayee() = report("report-by-payee", ReportSpec.of(ReportType.BY_PAYEE).copy(period = "Y0", sign = "Expenses"))

    @Test
    fun withoutRate() = report("report-without-rate", ReportSpec.of(ReportType.BY_ACCOUNT).copy(currency = "EUR"))

    @Test
    fun monthly() = report("report-monthly", ReportSpec.of(ReportType.MONTHLY).copy(period = "C2026-01-01:2026-06-30"))

    @Test
    fun cashFlow() = report("report-cash-flow", ReportSpec.of(ReportType.CASH_FLOW).copy(accounts = listOf(SampleReports.CHECKING)))

    @Test
    fun transactions() = report("report-transactions", ReportSpec.of(ReportType.TRANSACTIONS))

    /** Turned sideways, the chart stands at the left of its list. */
    @Test
    @Config(qualifiers = "w800dp-h400dp-xhdpi")
    fun byCategoryLandscape() = report("report-by-category-landscape", ReportSpec.of(ReportType.BY_CATEGORY).copy(transfers = TransferMode.EXCLUDE))

    @Test
    @Config(qualifiers = "w800dp-h400dp-xhdpi")
    fun monthlyLandscape() = report("report-monthly-landscape", ReportSpec.of(ReportType.MONTHLY).copy(period = "C2026-01-01:2026-06-30"))

    /** A summary row's long press: the reports to look into it with, as a sheet. Its content alone; a sheet has its own window. */
    /** A saved report's long press: open, edit its settings, delete. Its content alone. */
    @Test
    fun savedReportSheet() = shot("reports-saved-sheet") {
        androidx.compose.material3.Surface(color = androidx.compose.material3.MaterialTheme.colorScheme.surfaceContainerLow) {
            SavedReportSheet(app.helsing85.finance.core.data.SavedReport(1, "Household", ReportType.EXPENSE_INCOME), {}, {}, {})
        }
    }

    @Test
    fun drillSheet() = shot("report-drill-sheet") {
        androidx.compose.material3.Surface(color = androidx.compose.material3.MaterialTheme.colorScheme.surfaceContainerLow) {
            val choices = listOf(ReportType.BY_SUBCATEGORY, ReportType.BY_PAYEE, ReportType.BY_PROJECT, ReportType.MONTHLY, ReportType.TRANSACTIONS)
            DrillSheetContent("Food", -1_436_300, "PLN", 2, choices) {}
        }
    }

    @Test
    fun transactionsComing() = shot("report-transactions-coming") {
        ReportScreen(SampleReports.stateWithComing(ReportSpec.of(ReportType.TRANSACTIONS)), {}, {}, { _, _ -> }, { _, _ -> })
    }

    @Test
    fun empty() = report("report-empty", ReportSpec.of(ReportType.BY_PROJECT).copy(period = "Y-1"))

    @Test
    fun parametersPreset() = shot("report-parameters-preset") {
        ReportParametersScreen(ReportSpec.of(ReportType.BY_CATEGORY).copy(currency = "PLN", period = "Y-1"), SampleReports.data.labels, {}, {}, {}, today = SampleReports.today)
    }

    @Test
    fun parameters() = shot("report-parameters") {
        ReportParametersScreen(
            ReportSpec.of(ReportType.BY_CATEGORY).copy(currency = "PLN", period = "C2026-01-01:2026-03-31", accounts = listOf(1, 2)),
            SampleReports.data.labels,
            {}, {}, {},
            today = SampleReports.today,
        )
    }

    /** A dialog is a window of its own, so the whole screen is captured. */
    @Test
    fun accountsByGroup() {
        compose.setContent {
            TalarekTheme(darkTheme = dark, dynamicColor = false) {
                MultiChoiceDialog(
                    "Accounts",
                    accountOptions(
                        AccountPicking(
                            listOf(PickAccount(1, "Checking", "PLN"), PickAccount(2, "Savings", "PLN"), PickAccount(3, "Travel", "EUR"), PickAccount(4, "Old card", "PLN", closed = true)),
                            listOf(AccountPickGroup("Everyday", listOf(1, 3)), AccountPickGroup(null, listOf(2, 4))),
                        ),
                    ),
                    setOf("1"),
                    clearLabel = "All",
                    onDismiss = {},
                    onDone = {},
                )
            }
        }
        com.github.takahirom.roborazzi.captureScreenRoboImage("build/screenshots/report-accounts-by-group-${if (dark) "dark" else "light"}.png")
    }

    @Test
    fun typeSheet() = shot("report-type-sheet") {
        androidx.compose.material3.Surface {
            ChoiceSheetContent("Report", ReportType.entries, ReportType.BY_CATEGORY, { androidx.compose.ui.res.stringResource(it.titleRes()) }, icon = { it.icon() }) {}
        }
    }

    @Test
    fun transfersSheet() = shot("report-transfers-sheet") {
        androidx.compose.material3.Surface {
            ChoiceSheetContent(
                "Transfers", listOf(TransferMode.INCLUDE, TransferMode.EXCLUDE, TransferMode.ONLY, TransferMode.ONLY_OUTSIDE), TransferMode.INCLUDE,
                { androidx.compose.ui.res.stringResource(transferText(it)) },
                { androidx.compose.ui.res.stringResource(transferHint(it)) },
            ) {}
        }
    }
}
