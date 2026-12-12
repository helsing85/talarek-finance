package app.helsing85.finance.feature.accounts

import app.helsing85.finance.core.designsystem.Choice
import app.helsing85.finance.core.database.MemoRow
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
import app.helsing85.finance.core.database.PayeeRow
import app.helsing85.finance.core.platform.RatePreferences
import java.time.LocalDate

/**
 * Every screen with made-up data, never real data. The runner runs each test twice, light and dark, and the file
 * name ends in the theme. A dialog holding a text field cannot be captured here: Robolectric never goes idle on it.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w400dp-h800dp-xhdpi")
class AccountsScreenshotTest(private val dark: Boolean) {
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

    private val eurPln = RatePair("EUR", "PLN")

    private val rates = RatesUiState(
        loading = false,
        pairs = listOf(eurPln, RatePair("USD", "PLN")),
        rows = mapOf(
            eurPln to listOf(
                RateRow(3, LocalDate.of(2026, 3, 31), "4.2861"),
                RateRow(2, LocalDate.of(2026, 2, 27), "4.3105"),
                RateRow(1, LocalDate.of(2026, 1, 30), "4.2779"),
            ),
        ),
        sourceNames = "NBP",
    )

    @Test
    fun accounts() = shot("accounts") { AccountsScreen(previewState, {}, {}, {}, {}) }

    @Test
    fun accountsWithoutRate() = shot("accounts-without-rate") {
        val missing = previewState.copy(total = previewState.total.copy(missing = listOf("USD")))
        AccountsScreen(missing.copy(sections = missing.sections.mapIndexed { i, it -> if (i == 1) it.copy(total = it.total.copy(missing = listOf("USD"))) else it }), {}, {}, {}, {})
    }

    @Test
    fun accountsEmpty() = shot("accounts-empty") { AccountsScreen(AccountsUiState.Empty, {}, {}, {}, {}) }

    @Test
    fun accountsEmptyWithBackups() = shot("accounts-empty-backups") { AccountsScreen(AccountsUiState.Empty, {}, {}, {}, {}, backupCount = 2) }

    @Test
    fun accountEditor() = shot("account-editor") { AccountEditorScreen(previewAccountEditor, {}, {}, {}, {}) }

    @Test
    fun manageAccounts() = shot("manage-accounts") {
        ManageAccountsScreen(
            ManageAccountsUiState(
                accounts = listOf(
                    ManagedAccount(1, "Checking", "Bank", "City Bank, main account"),
                    ManagedAccount(2, "Wallet", "Cash"),
                    ManagedAccount(6, "Old savings", "Bank", "City Bank", closed = true),
                    ManagedAccount(3, "Holiday money", "Cash", otherCurrency = "EUR"),
                    ManagedAccount(4, "Visa", "CCard", otherCurrency = "USD"),
                    ManagedAccount(5, "Pension", "Retir"),
                ),
            ),
            {}, {},
        )
    }

    @Test
    fun groups() = shot("groups") {
        CatalogScreen(
            CatalogUiState(
                CatalogKind.GROUPS,
                rows = listOf(
                    CatalogRow(1, "Everyday", position = 0, accountIds = setOf(1, 2)),
                    CatalogRow(2, "Savings", position = 1, accountIds = setOf(3, 4, 5)),
                    CatalogRow(3, "Loans", position = 2),
                ),
                accounts = listOf(
                    Choice(1, "Checking"), Choice(2, "Wallet"), Choice(3, "Holiday money"), Choice(4, "Index fund"), Choice(5, "Pension"),
                ),
            ),
            {}, {}, {}, {}, {}, {}, {},
        )
    }

    @Test
    fun categories() = shot("categories") {
        CatalogScreen(
            CatalogUiState(
                CatalogKind.CATEGORIES,
                rows = listOf(
                    CatalogRow(1, "Car", color = 0xFF1A237E.toInt()),
                    CatalogRow(2, "Food", color = 0xFF2E7D32.toInt()),
                    CatalogRow(3, "Groceries", parentId = 2, color = 0xFF558B2F.toInt()),
                    CatalogRow(4, "Home", color = 0xFFEF6C00.toInt()),
                    CatalogRow(5, "Salary", color = 0xFF000000.toInt()),
                    CatalogRow(6, "Travel", color = 0xFF00838F.toInt()),
                ),
            ),
            {}, {}, {}, {}, {}, {}, {},
        )
    }

    @Test
    fun projects() = shot("projects") {
        CatalogScreen(
            CatalogUiState(CatalogKind.PROJECTS, rows = listOf(CatalogRow(1, "Garden"), CatalogRow(2, "Holiday 2026"), CatalogRow(3, "Kitchen"))),
            {}, {}, {}, {}, {}, {}, {},
        )
    }

    @Test
    fun payees() = shot("payees") {
        PayeesScreen(
            PayeesUiState(
                EntryListState(
                    loading = false,
                    rows = listOf(PayeeRow("Bakery on Main", 12), PayeeRow("City Water", 4), PayeeRow("Corner Shop", 31), PayeeRow("Landlord", 1)),
                ),
            ),
        )
    }

    private val payeeRows = listOf(PayeeRow("Bakery on Main", 12), PayeeRow("Corner Shop", 31), PayeeRow("Corner shop ltd", 2), PayeeRow("Landlord", 1))

    @Test
    fun payeesMerge() = shot("payees-merge") {
        PayeesScreen(
            PayeesUiState(
                EntryListState(loading = false, rows = payeeRows, selected = setOf("Corner Shop", "Corner shop ltd"), merging = listOf(payeeRows[1], payeeRows[2])),
            ),
        )
    }

    private val memoRows = listOf(
        MemoRow("Bread and milk", 1, "Food: Groceries", 0xFF2E7D32.toInt(), 24),
        MemoRow("Bread and milk", null, null, null, 2),
        MemoRow("Monthly rent", 2, "Home", 0xFF1565C0.toInt(), 12),
        MemoRow("Weekend trip", null, null, null, 1),
    )

    @Test
    fun memos() = shot("memos") { MemosScreen(MemosUiState(EntryListState(loading = false, rows = memoRows))) }

    /** Choosing memos: the chosen rows tinted, with the count and Merge in the top bar. */
    @Test
    fun memosSelecting() = shot("memos-selecting") {
        MemosScreen(MemosUiState(EntryListState(loading = false, rows = memoRows, selected = setOf(memoRows[0].key, memoRows[3].key))))
    }

    /** Merging memos: the question which text to keep, over the chosen rows. */
    @Test
    fun memosMerge() = shot("memos-merge") {
        MemosScreen(
            MemosUiState(EntryListState(loading = false, rows = memoRows, selected = setOf(memoRows[0].key, memoRows[3].key), merging = listOf(memoRows[0], memoRows[3]))),
        )
    }

    @Test
    fun rates() = shot("rates") { RatesScreen(rates, {}, {}, { _, _ -> }, {}, {}, {}, { _ -> }, {}) }

    @Test
    fun ratesEmpty() = shot("rates-empty") { RatesScreen(RatesUiState(loading = false, sourceNames = "NBP"), {}, {}, { _, _ -> }, {}, {}, {}, { _ -> }, {}) }

    @Test
    fun ratesSelecting() = shot("rates-selecting") { RatesScreen(rates.copy(marked = setOf(2L, 3L)), {}, {}, { _, _ -> }, {}, {}, {}, { _ -> }, {}) }

    @Test
    fun ratesDeleteQuestion() = shot("rates-delete") {
        RatesScreen(rates.copy(marked = setOf(2L, 3L), confirmDelete = true), {}, {}, { _, _ -> }, {}, {}, {}, { _ -> }, {})
    }

    @Test
    /** The rate downloads sheet, its content alone: a bottom sheet opens in a window of its own. */
    fun rateDownloads() = shot("rate-downloads") {
        androidx.compose.material3.Surface(color = androidx.compose.material3.MaterialTheme.colorScheme.surfaceContainerLow) {
            DownloadSettingsContent(RatePreferences(automatic = true), "NBP", running = false, actions = RateDownloadActions())
        }
    }

    @Test
    fun tabs() = shot("accounts-tabs") {
        val everyday = previewState.sections.first()
        AccountsScreen(
            previewState.copy(
                screens = listOf(
                    AccountScreen("Daily", listOf(everyday), everyday.total),
                    AccountScreen("Savings", previewState.sections.drop(1), Total("PLN", 2, 2816950)),
                ),
            ),
            {}, {}, {}, {},
        )
    }
}
