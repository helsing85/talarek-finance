package app.helsing85.finance.feature.about

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import app.helsing85.finance.core.designsystem.TalarekTheme
import com.github.takahirom.roborazzi.captureRoboImage
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The about screen and the licence, in light and dark. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w400dp-h800dp-xhdpi")
class AboutScreenshotTest(private val dark: Boolean) {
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

    private val license: String
        get() = RuntimeEnvironment.getApplication().resources
            .openRawResource(R.raw.apache_2_0).bufferedReader().use { it.readText() }

    @Test
    fun about() = shot("about") { AboutScreen("0.0.1-debug", {}, {}, {}) }

    @Test
    fun license() = shot("license") { LicenseScreen(license, "Apache License 2.0", {}) }

    @Test
    fun `the licence is the full Apache 2_0 text`() {
        assertThat(license).contains("Apache License")
        assertThat(license).contains("END OF TERMS AND CONDITIONS")
        val words = { text: String -> text.split(Regex("""\s+""")).filter { it.isNotEmpty() } }
        assertThat(words(reflow(license).joinToString(" "))).isEqualTo(words(license))
    }
}
