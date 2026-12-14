package app.helsing85.finance.feature.transactions

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import app.helsing85.finance.core.designsystem.TalarekTheme
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import app.helsing85.finance.core.database.SearchRow
import app.helsing85.finance.core.model.TransactionStatus
import java.time.LocalDate

/**
 * Every screen with made-up data, never real data. The runner runs each test twice, light and dark, and the file
 * name ends in the theme. A dialog holding a text field cannot be captured here: Robolectric never goes idle on it.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w400dp-h800dp-xhdpi")
class TransactionsScreenshotTest(private val dark: Boolean) {
    @get:Rule val compose = createComposeRule()

    private fun shot(name: String, content: @Composable () -> Unit) {
        compose.setContent { TalarekTheme(darkTheme = dark, dynamicColor = false, content = content) }
        compose.onRoot().captureRoboImage("build/screenshots/$name-${if (dark) "dark" else "light"}.png")
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "dark={0}")
        fun themes(): List<Array<Any>> = listOf(arrayOf(false), arrayOf(true))
    }

    /** Amounts of different widths in every status: the marks stand in one column at the right of the date's line. */
    @Test
    fun statuses() = shot("transactions-statuses") {
        val d = LocalDate.of(2026, 3, 20)
        fun line(n: Int, payee: String, kind: LineKind, status: TransactionStatus, amount: Long, balance: Long) =
            TransactionLine("m$n", n.toLong(), d.minusDays(n.toLong()), payee, null, kind, status, amount, balance)
        val food = LineKind.Category("Food", 0xFF4CAF50.toInt())
        TransactionsScreen(
            previewTransactions.copy(
                lines = listOf(
                    line(1, "Bakery", food, TransactionStatus.CLEARED, -850, 1074410),
                    line(2, "Employer", LineKind.Category("Salary", 0xFF2196F3.toInt()), TransactionStatus.RECONCILED, 820000, 1075260),
                    line(3, "Landlord", LineKind.Category("Home", 0xFF3F51B5.toInt()), TransactionStatus.CLEARED, -125000, 255260),
                    line(4, "Corner shop", food, TransactionStatus.UNRECONCILED, -3011, 380260),
                    line(5, "Pharmacy", LineKind.Category("Health", 0xFFE91E63.toInt()), TransactionStatus.RECONCILED, -12540, 383271),
                    line(6, "Cinema", LineKind.Category("Fun", 0xFFFF9800.toInt()), TransactionStatus.VOID, -500, 395811),
                    line(7, "Garage", LineKind.Category("Car", 0xFF795548.toInt()), TransactionStatus.RECONCILED, -111111, 395811),
                ),
            ),
            {}, {}, {}, {},
        )
    }

    @Test
    fun transactions() = shot("transactions") { TransactionsScreen(previewTransactions, {}, {}, {}, {}) }

    @Test
    fun scheduled() = shot("transactions-scheduled") {
        val today = java.time.LocalDate.now()
        TransactionsScreen(
            previewTransactions.copy(
                scheduled = listOf(
                    // Newest first, as the view model hands them over.
                    ScheduledLine("c", 3, app.helsing85.finance.core.domain.schedule.Occurrence(today.plusDays(9), 1), "Employer", null, LineKind.Category("Salary", 0xFF4CAF50.toInt()), 820000, balanceMinor = 1741050),
                    ScheduledLine("b", 2, app.helsing85.finance.core.domain.schedule.Occurrence(today.plusDays(5), 1), null, "Monthly", LineKind.TransferTo("Savings"), -50000, status = app.helsing85.finance.core.model.TransactionStatus.CLEARED, reminderDue = true, balanceMinor = 921050),
                    ScheduledLine("a", 1, app.helsing85.finance.core.domain.schedule.Occurrence(today.minusDays(2), 1), "Electricity", null, LineKind.Category("Home", 0xFF3F51B5.toInt()), -18250, reminderDue = true, balanceMinor = 971050),
                ),
            ),
            {}, {}, {}, {},
        )
    }

    /** A coming line's sheet, overdue, with a payee, category and project; its content alone, as a sheet has its own window. */
    @Test
    fun scheduledSheet() = shot("transactions-scheduled-sheet") {
        androidx.compose.material3.Surface(color = androidx.compose.material3.MaterialTheme.colorScheme.surfaceContainerLow) {
            val today = LocalDate.of(2026, 3, 20)
            val line = ScheduledLine(
                "a", 1, app.helsing85.finance.core.domain.schedule.Occurrence(today.minusDays(2), 1), "Electricity", null,
                LineKind.Category("Home", 0xFF3F51B5.toInt()), -18250, project = "Flat",
            )
            ScheduledSheet(line, "PLN", 2, {}, {}, {}, today = today)
        }
    }

    /** A coming transfer with no payee: what it is for takes the payee's place, with its dot. */
    @Test
    fun scheduledSheetTransfer() = shot("transactions-scheduled-sheet-transfer") {
        androidx.compose.material3.Surface(color = androidx.compose.material3.MaterialTheme.colorScheme.surfaceContainerLow) {
            val today = LocalDate.of(2026, 3, 20)
            val line = ScheduledLine(
                "b", 2, app.helsing85.finance.core.domain.schedule.Occurrence(today.plusDays(5), 1), null, "Monthly",
                LineKind.TransferTo("Savings"), -50000,
            )
            ScheduledSheet(line, "PLN", 2, {}, {}, {}, today = today)
        }
    }

    /** A transfer entered ahead of its date: the hourglass by its date, and the Today line below it. */
    @Test
    fun datedAhead() = shot("transactions-dated-ahead") {
        val ahead = TransactionLine(
            "4", 4, java.time.LocalDate.now().plusDays(10), "Rent", null, LineKind.TransferTo("Savings"),
            app.helsing85.finance.core.model.TransactionStatus.UNRECONCILED, -150000, 839300,
        )
        TransactionsScreen(previewTransactions.copy(lines = listOf(ahead) + previewTransactions.lines), {}, {}, {}, {})
    }

    @Test
    fun transactionsEmpty() = shot("transactions-empty") {
        TransactionsScreen(previewTransactions.copy(lines = emptyList()), {}, {}, {}, {})
    }

    @Test
    fun selecting() = shot("transactions-selecting") { TransactionsScreen(previewTransactions, {}, {}, {}, {}, marked = setOf(3L)) }

    @Test
    fun deleteQuestion() = shot("transactions-delete") {
        DeleteDialog(DeleteQuestion(previewTransactions.lines[1], isTransfer = true, splitAccount = "Savings", splitLines = 3), previewTransactions, {}, {})
    }

    @Test
    fun deleteMany() = shot("transactions-delete-many") { ManyDeleteDialog(ManyDeleteQuestion(setOf(1L, 2L, 3L), transfers = 1), {}, {}) }

    @Test
    fun search() {
        val rows = listOf(
            SearchRow(5, 0, 1, "Checking", "PLN", 2, LocalDate.of(2026, 3, 15), -5000, TransactionStatus.CLEARED, "Corner shop", "Weekly", null, null, null, 2),
            SearchRow(5, 1, 1, "Checking", "PLN", 2, LocalDate.of(2026, 3, 15), -3000, TransactionStatus.CLEARED, "Corner shop", "Fruit weekly", "Weekly", "Food:Fruit", "Holiday",
                categoryColor = 0xFFEF6C00.toInt()),
            SearchRow(5, 2, 1, "Checking", "PLN", 2, LocalDate.of(2026, 3, 15), -2000, TransactionStatus.CLEARED, "Corner shop", null, "Weekly", null, null,
                targetAccountId = 2, targetAccountName = "Savings", targetCurrencyCode = "PLN", targetExponent = 2, targetAmountMinor = 2000,
                targetStatus = TransactionStatus.CLEARED),
            SearchRow(4, 0, 1, "Checking", "PLN", 2, LocalDate.of(2026, 3, 14), -500, TransactionStatus.UNRECONCILED, "Corner shop", null, null, "Food:Snacks", null,
                categoryColor = 0xFF2E7D32.toInt()),
        )
        shot("search") { SearchScreen(SearchUiState("weekly", matches(hitsOf(rows), "weekly")), {}, {}, { _, _ -> }) }
    }

    @Test
    fun searchSelecting() {
        val rows = listOf(
            SearchRow(5, 0, 1, "Checking", "PLN", 2, LocalDate.of(2026, 3, 15), -5000, TransactionStatus.CLEARED, "Corner shop", "Weekly", null, null, null, 2),
            SearchRow(5, 1, 1, "Checking", "PLN", 2, LocalDate.of(2026, 3, 15), -3000, TransactionStatus.CLEARED, "Corner shop", "Fruit weekly", "Weekly", "Food:Fruit", "Holiday",
                categoryColor = 0xFFEF6C00.toInt()),
            SearchRow(4, 0, 1, "Checking", "PLN", 2, LocalDate.of(2026, 3, 14), -500, TransactionStatus.UNRECONCILED, "Corner shop weekly", null, null, "Food:Snacks", null,
                categoryColor = 0xFF2E7D32.toInt()),
        )
        val hits = matches(hitsOf(rows), "weekly")
        shot("search-selecting") { SearchScreen(SearchUiState("weekly", hits, selected = setOf(hits.first().key)), {}, {}, { _, _ -> }) }
    }

    /** Search with filters on: their chips under the field, and the count with the results' total. */
    @Test
    fun searchFiltered() {
        val rows = listOf(
            SearchRow(5, 0, 1, "Checking", "PLN", 2, LocalDate.of(2026, 3, 15), -15000, TransactionStatus.CLEARED, "Corner shop", "Weekly", null, "Food", null),
            SearchRow(4, 0, 1, "Checking", "PLN", 2, LocalDate.of(2026, 3, 14), -12050, TransactionStatus.UNRECONCILED, "Market", null, null, "Food:Fruit", null,
                categoryColor = 0xFFEF6C00.toInt()),
            SearchRow(3, 0, 2, "Travel", "EUR", 2, LocalDate.of(2026, 3, 2), -10000, TransactionStatus.RECONCILED, "Hotel", null, null, "Holiday", null),
        )
        val options = SearchOptions(fields = setOf(SearchField.PAYEE, SearchField.MEMO), amountFrom = "100", amountTo = "200", kinds = setOf(SearchKind.EXPENSE))
        val hits = searchResults(hitsOf(rows), "", options, LocalDate.of(2026, 3, 20), withAccounts = true)!!
        shot("search-filtered") {
            SearchScreen(
                SearchUiState("", hits, narrowed = true, totals = totalsOf(hits)), {}, {}, { _, _ -> },
                filtering = SearchFiltering(options, withAccounts = true),
            )
        }
    }

    /** The filters' sheet, its content and buttons alone, as a sheet has its own window. */
    @Test
    fun searchFiltersSheet() = shot("search-filters-sheet") {
        androidx.compose.material3.Surface(color = androidx.compose.material3.MaterialTheme.colorScheme.surfaceContainerLow) {
            val options = SearchOptions(
                fields = setOf(SearchField.PAYEE, SearchField.MEMO), amountFrom = "100", amountTo = "200", kinds = setOf(SearchKind.EXPENSE),
                period = app.helsing85.finance.core.domain.report.ReportPeriod.Custom(
                    app.helsing85.finance.core.domain.report.DateRange(LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 20)),
                ),
                accounts = setOf(1, 2), statuses = setOf(TransactionStatus.CLEARED),
            )
            val accounts = app.helsing85.finance.core.model.AccountPicking(
                listOf(app.helsing85.finance.core.model.PickAccount(1, "Checking", "PLN"), app.helsing85.finance.core.model.PickAccount(2, "Travel", "EUR")),
            )
            val filtering = SearchFiltering(options, withAccounts = true, accounts = accounts)
            androidx.compose.foundation.layout.Column {
                SearchFiltersContent(filtering) {}
                SearchFiltersButtons(filtering, count = 12, onShow = {})
            }
        }
    }

    @Test
    fun deleteSearchResults() = shot("search-delete") { ManyDeleteDialog(ManyDeleteQuestion(setOf(4L, 5L), transfers = 0, splitLines = true), {}, {}) }

    @Test
    fun reconcile() = shot("reconcile") {
        val day = java.time.LocalDate.of(2026, 3, 31)
        fun row(id: Long, title: String, amount: Long, ticked: Boolean, status: app.helsing85.finance.core.model.TransactionStatus) =
            ReconcileRow(app.helsing85.finance.core.data.LedgerKey(id, false, 0), day.minusDays(id * 3), title, amount, status, ticked)
        ReconcileScreen(
            ReconcileUiState(
                "Checking", "PLN", 2, day,
                listOf(
                    row(1, "Corner shop", -3_000, true, app.helsing85.finance.core.model.TransactionStatus.CLEARED),
                    row(2, "Employer", 845_000, true, app.helsing85.finance.core.model.TransactionStatus.UNRECONCILED),
                    row(3, "Landlord", -250_000, false, app.helsing85.finance.core.model.TransactionStatus.UNRECONCILED),
                ),
                tickedMinor = 842_000,
            ),
            ReconcileActions(),
        )
    }
}
