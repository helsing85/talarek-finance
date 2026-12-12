package app.helsing85.finance.feature.schedules

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import app.helsing85.finance.core.designsystem.TalarekTheme
import com.github.takahirom.roborazzi.captureRoboImage
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The schedules list with made-up data, never real data, in light and dark. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w400dp-h800dp-xhdpi")
class SchedulesScreenshotTest(private val dark: Boolean) {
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
    fun schedules() = shot("schedules") { SchedulesScreen(SampleSchedules.state, ScheduleActions()) }

    @Test
    fun empty() = shot("schedules-empty") {
        SchedulesScreen(SchedulesUiState.Ready(emptyList(), SampleSchedules.today, firstAccountId = 1), ScheduleActions())
    }

    /** The sheet's content alone: a bottom sheet opens in a window of its own, which a screenshot of the screen leaves out. */
    @Test
    fun actions() = shot("schedules-actions") {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
            // The one whose rule has days and an ending, so the whole rule shows below the next date.
            val row = SampleSchedules.state.groups.flatMap { it.rows }.first { it.id == 5L }
            ScheduleActionsSheet(row, onEnter = {}, onSkip = {}, onEdit = {}, onCopy = {}, onDelete = {})
        }
    }

    /** A schedule with a payee, a category and a project. */
    @Test
    fun actionsWithPayee() = shot("schedules-actions-payee") {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
            val row = SampleSchedules.state.groups.flatMap { it.rows }.first { it.id == 3L }
            ScheduleActionsSheet(row, onEnter = {}, onSkip = {}, onEdit = {}, onCopy = {}, onDelete = {})
        }
    }
}
