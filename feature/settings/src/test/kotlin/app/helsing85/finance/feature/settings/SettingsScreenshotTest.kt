package app.helsing85.finance.feature.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import app.helsing85.finance.core.designsystem.currencyName
import app.helsing85.finance.core.designsystem.ChoiceSheetContent
import app.helsing85.finance.core.designsystem.NumberSheetContent
import app.helsing85.finance.core.designsystem.TalarekTheme
import androidx.compose.material3.Surface
import com.github.takahirom.roborazzi.captureRoboImage
import app.helsing85.finance.core.data.RateDownloadMode
import app.helsing85.finance.core.platform.RatePreferences
import app.helsing85.finance.core.platform.ThemeChoice
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The settings screen with made-up data, never real data, in light and dark. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w400dp-h800dp-xhdpi")
class SettingsScreenshotTest(private val dark: Boolean) {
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

    /** Tall enough to reach the Schedules section and its days-ahead stepper. */
    @Test
    @Config(qualifiers = "w400dp-h1800dp-xhdpi")
    fun settings() = shot("settings") {
        SettingsScreen(
            SettingsUiState(
                theme = ThemeChoice.DARK,
                currency = "PLN",
                currencies = listOf("EUR", "PLN"),
                rates = RatePreferences(RateDownloadMode.MONTH_END, automatic = true),
                rateSources = "NBP",
            ),
            SettingsActions(),
        )
    }

    @Test
    fun currencySheet() = shot("currency-sheet") {
        Surface { ChoiceSheetContent("Default currency", listOf("EUR", "PLN", "USD"), "PLN", { it }, { currencyName(it) }) {} }
    }

    @Test
    fun themeSheet() = shot("theme-sheet") {
        Surface { ChoiceSheetContent("Theme", ThemeChoice.entries, ThemeChoice.SYSTEM, { themeName(it) }) {} }
    }

    @Test
    fun daysAheadSheet() = shot("days-ahead-sheet") {
        Surface {
            NumberSheetContent(
                "Days ahead on account lists", 14, 0..365, "days", {},
                "How far ahead scheduled transactions, and overdue ones, show at the top of an account's list.",
            )
        }
    }
}
