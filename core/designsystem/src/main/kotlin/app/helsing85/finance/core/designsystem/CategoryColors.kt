package app.helsing85.finance.core.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Text
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Below this, a color is too dark to see on the dark theme's background. */
private const val DARK_THEME_MIN_LUMINANCE = 0.18f

/**
 * A stored category color as drawn. Stored colors are chosen for a light background, so on a dark one a dark color is
 * mixed with white until it stands out. The stored value never changes. Transparency is ignored.
 */
fun categoryColor(argb: Int, dark: Boolean): Color {
    val color = Color(argb).copy(alpha = 1f)
    if (!dark || color.luminance() >= DARK_THEME_MIN_LUMINANCE) return color
    var mixed = color
    var share = 0f
    while (mixed.luminance() < DARK_THEME_MIN_LUMINANCE && share < 1f) {
        share += 0.05f
        mixed = lerp(color, Color.White, share)
    }
    return mixed
}

/** Whether the current theme is dark, judged by its background, so it also holds for dynamic colors. */
@Composable
fun isDarkTheme(): Boolean = MaterialTheme.colorScheme.background.luminance() < 0.5f

/** A category's color as a small circle. */
@Composable
fun ColorDot(argb: Int, modifier: Modifier = Modifier, size: Dp = 16.dp) {
    Dot(categoryColor(argb, isDarkTheme()), modifier, size)
}

/** A small circle of [color], drawn as given. */
@Composable
fun Dot(color: Color, modifier: Modifier = Modifier, size: Dp = 16.dp) {
    Box(modifier.size(size).background(color, CircleShape))
}

/**
 * The dot of a transfer, which has no category: black, and in the dark theme a light neutral gray, since black would
 * vanish there. Neither is in the category palette, so a transfer never looks like a category.
 */
@Composable
fun transferDotColor(): Color = if (isDarkTheme()) Color(0xFFBDBDBD) else Color.Black

/**
 * Swatches to choose from, with [selected] ticked. A color not in [colors], such as an imported one, gets a line of its
 * own above them, named as imported, since only an import brings one, so the swatches keep their full rows; that line stays while this is shown,
 * so the color can be chosen again after trying another.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ColorChoice(colors: List<Int>, selected: Int?, onPick: (Int) -> Unit, modifier: Modifier = Modifier) {
    val own = remember { selected?.takeIf { it !in colors } }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (own != null) {
            val description = stringResource(R.string.color_own)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Swatch(own, own == selected, description, onPick)
                Text(description, style = MaterialTheme.typography.bodyMedium)
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            colors.forEachIndexed { index, argb ->
                Swatch(argb, argb == selected, stringResource(R.string.color_number, index + 1), onPick)
            }
        }
    }
}

@Composable
private fun Swatch(argb: Int, isSelected: Boolean, description: String, onPick: (Int) -> Unit) {
    val dark = isDarkTheme()
    Box(
        Modifier.size(36.dp)
            .clip(CircleShape)
            .background(categoryColor(argb, dark))
            .then(if (isSelected) Modifier.border(2.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier)
            .selectable(selected = isSelected, role = Role.RadioButton) { onPick(argb) }
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        if (isSelected) {
            val tint = if (categoryColor(argb, dark).luminance() > 0.5f) Color.Black else Color.White
            Icon(Icons.Filled.Check, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
        }
    }
}
