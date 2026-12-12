package app.helsing85.finance.feature.widgets

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import app.helsing85.finance.core.designsystem.TalarekTheme
import com.github.takahirom.roborazzi.captureRoboImage
import app.helsing85.finance.core.model.AccountPickGroup
import app.helsing85.finance.core.model.AccountPicking
import app.helsing85.finance.core.model.PickAccount
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The widgets' setup screens with made-up data, never real data, in light and dark. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w400dp-h800dp-xhdpi")
class WidgetsScreenshotTest(private val dark: Boolean) {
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

    private val accounts = listOf(
        PickAccount(1, "Checking", "PLN"),
        PickAccount(2, "Savings", "PLN"),
        PickAccount(3, "Travel", "EUR"),
        PickAccount(4, "Old card", "PLN", closed = true),
    )

    @Test
    fun balanceSetup() = shot("widget-balance-setup") {
        BalanceSetupScreen(BalanceSetupState(AccountPicking(accounts), setOf(1, 3, 4), isNew = true), {}, {}, {})
    }

    @Test
    fun quickAddSetup() = shot("widget-quick-add-setup") {
        QuickAddSetupScreen(QuickAddSetupState(AccountPicking(accounts.take(3), listOf(AccountPickGroup("Everyday", listOf(1, 3)), AccountPickGroup(null, listOf(2)))), 3, WIDGET_PALETTE[2], showName = true, isNew = false), {}, {}, {}, {}, {})
    }
}
