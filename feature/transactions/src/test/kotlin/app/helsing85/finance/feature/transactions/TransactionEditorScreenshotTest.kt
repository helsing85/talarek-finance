package app.helsing85.finance.feature.transactions

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import app.helsing85.finance.core.data.EntryDraft
import app.helsing85.finance.core.data.EntryKind
import app.helsing85.finance.core.designsystem.TalarekTheme
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import app.helsing85.finance.core.data.EndKind
import app.helsing85.finance.core.data.RepeatKind
import app.helsing85.finance.core.data.ScheduleDraft
import app.helsing85.finance.core.data.ScheduleField
import app.helsing85.finance.core.data.ScheduleProblem
import java.time.DayOfWeek
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Every screen with made-up data, never real data. The runner runs each test twice, light and dark, and the file
 * name ends in the theme. A dialog holding a text field cannot be captured here: Robolectric never goes idle on it.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w400dp-h800dp-xhdpi")
class TransactionEditorScreenshotTest(private val dark: Boolean) {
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

    private fun editor(name: String, state: EditorUiState) = shot("editor-$name") { TransactionEditorScreen(state, EditorActions()) }

    @Test
    fun expense() = editor("expense", previewEditorExpense)

    @Test
    fun split() = editor("split", previewEditorSplit)

    /** A category filled in from the payee, marked with a way to take it back, and the status set to cleared. */
    @Test
    fun autoCategory() = editor(
        "auto-category",
        previewEditorExpense.copy(
            draft = previewEditorExpense.draft.copy(status = app.helsing85.finance.core.model.TransactionStatus.CLEARED),
            autoCategories = mapOf(0 to CategorySource.PAYEE),
        ),
    )

    /** A split line whose category came from its memo, closed and open. */
    @Test
    fun splitMemoCategory() = editor(
        "split-memo-category",
        previewEditorSplit.copy(
            mode = EditorMode.NEW,
            draft = previewEditorSplit.draft.copy(
                id = null,
                lines = previewEditorSplit.draft.lines.map { if (it.key == 1) it.copy(memo = "Bread") else it },
            ),
            autoCategories = mapOf(1 to CategorySource.MEMO),
        ),
    )

    @Test
    fun copy() = editor("copy", previewEditorExpense.copy(mode = EditorMode.COPY, hasChanges = true))

    @Test
    fun crossCurrencyTransfer() = editor(
        "transfer",
        previewEditorExpense.copy(
            draft = previewEditorExpense.draft.copy(
                main = EntryDraft(key = 0, kind = EntryKind.TRANSFER_TO, amountText = "40.00", targetAccountId = 3, targetAmountText = "9.00", projectId = 1),
            ),
            // Made up: a rate stored the other way round, two days before, so it is suggested turned around.
            rates = app.helsing85.finance.core.domain.report.RateTable(
                listOf(
                    app.helsing85.finance.core.domain.report.DatedRate(
                        previewEditorExpense.draft.date.minusDays(2),
                        app.helsing85.finance.core.model.CurrencyCode("EUR"),
                        app.helsing85.finance.core.model.CurrencyCode("PLN"),
                        java.math.BigDecimal("4.30"),
                    ),
                ),
            ),
        ),
    )

    @Test
    fun problems() = editor("problems", previewEditorProblems)

    /** Taller, so that the repeat section below the transaction is in the picture. */
    @Test
    @Config(qualifiers = "w400dp-h1100dp-xhdpi")
    fun schedule() = editor(
        "schedule",
        previewEditorExpense.copy(
            mode = EditorMode.EDIT,
            kind = EditorKind.SCHEDULE,
            schedule = ScheduleDraft(
                repeatKind = RepeatKind.WEEKS,
                stepText = "2",
                weekDays = setOf(DayOfWeek.MONDAY, DayOfWeek.THURSDAY),
                endKind = EndKind.AFTER,
                countText = "",
                reminderDays = 2,
                skipped = listOf(3),
            ),
            scheduleProblems = mapOf(ScheduleField.COUNT to ScheduleProblem.REQUIRED),
        ),
    )

    @Test
    fun repetition() = editor(
        "repetition",
        previewEditorExpense.copy(kind = EditorKind.REPETITION),
    )

    @Test
    fun repetitionStale() = editor(
        "repetition-stale",
        previewEditorExpense.copy(kind = EditorKind.REPETITION, stale = true),
    )

    /** A dialog is a window of its own, so the whole screen is captured. */
    @Test
    fun calculator() {
        compose.setContent {
            TalarekTheme(darkTheme = dark, dynamicColor = false) {
                app.helsing85.finance.core.designsystem.CalculatorDialog("12.50×3+4", "PLN", onResult = {}, onDismiss = {})
            }
        }
        com.github.takahirom.roborazzi.captureScreenRoboImage("build/screenshots/calculator-${if (dark) "dark" else "light"}.png")
    }
}
