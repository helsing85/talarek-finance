package app.helsing85.finance.feature.reports.budgets

import app.helsing85.finance.feature.reports.SampleReports
import app.helsing85.finance.core.model.CategoryId
import app.helsing85.finance.core.domain.report.Choice
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import app.helsing85.finance.core.designsystem.TalarekTheme
import app.helsing85.finance.core.domain.budget.BudgetView
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Budget screens with made-up data, never real data, in light and dark. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w400dp-h800dp-xhdpi")
class BudgetsScreenshotTest(private val dark: Boolean) {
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

    @Test
    fun current() = shot("budgets") { BudgetsScreen(SampleBudgets.state(BudgetView.CURRENT), BudgetActions()) }

    /** Little room: a narrow screen, a large font and long amounts must not overlap. */
    @Test
    @Config(qualifiers = "w320dp-h800dp-xhdpi")
    fun narrow() = shot("budgets-narrow") {
        val state = SampleBudgets.state(BudgetView.CURRENT)
        val long = state.copy(
            cards = state.cards.map { card ->
                card.copy(budget = card.budget.copy(plannedMinor = card.budget.plannedMinor * 100), periods = card.periods.map { it.copy(actualMinor = it.actualMinor * 100) })
            },
        )
        val density = LocalDensity.current
        CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 1.5f)) { BudgetsScreen(long, BudgetActions()) }
    }

    /** The last chip is chosen: the row must show it whole. */
    @Test
    fun allPeriods() = shot("budgets-all") { BudgetsScreen(SampleBudgets.state(BudgetView.ALL), BudgetActions()) }

    @Test
    fun thisYear() = shot("budgets-this-year") { BudgetsScreen(SampleBudgets.state(BudgetView.THIS_YEAR), BudgetActions()) }

    @Test
    fun empty() = shot("budgets-empty") { BudgetsScreen(BudgetsUiState.Ready(BudgetView.CURRENT, emptyList(), 0), BudgetActions()) }

    @Test
    fun editor() = shot("budget-editor") { BudgetEditorScreen(SampleBudgets.editor(), BudgetEditorActions()) }

    /** An end on the line with Ends, and two categories shown as a count. */
    @Test
    fun editorEnding() = shot("budget-editor-ending") {
        val state = SampleBudgets.editor()
        val draft = state.draft!!
        val more = draft.categories + Choice(CategoryId(SampleReports.RESTAURANTS), false)
        BudgetEditorScreen(state.copy(draft = draft.copy(endKind = EndKind.ON, endDate = java.time.LocalDate.of(2026, 12, 1), categories = more)), BudgetEditorActions())
    }

    @Test
    fun newBudget() = shot("budget-new") { BudgetEditorScreen(SampleBudgets.editor(null).copy(showProblems = true), BudgetEditorActions()) }
}
