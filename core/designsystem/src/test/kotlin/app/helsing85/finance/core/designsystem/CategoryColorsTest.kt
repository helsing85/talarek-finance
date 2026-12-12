package app.helsing85.finance.core.designsystem

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class CategoryColorsTest {
    private val navy = 0xFF1A237E.toInt()
    private val yellow = 0xFFF9A825.toInt()

    @Test
    fun `the light theme draws stored colors as they are, without transparency`() {
        assertThat(categoryColor(navy, dark = false).toArgb()).isEqualTo(navy)
        assertThat(categoryColor(0x801A237E.toInt(), dark = false).toArgb()).isEqualTo(navy)
    }

    @Test
    fun `the dark theme lightens only colors too dark to see`() {
        assertThat(categoryColor(yellow, dark = true).toArgb()).isEqualTo(yellow)
        val lifted = categoryColor(navy, dark = true)
        assertThat(lifted.luminance()).isAtLeast(0.18f)
        assertThat(lifted.luminance()).isLessThan(0.3f)
        assertThat(categoryColor(Color.Black.toArgb(), dark = true).luminance()).isAtLeast(0.18f)
    }
}
