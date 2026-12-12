package app.helsing85.finance.core.designsystem

import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.dp

/**
 * A text field keeps room above its outline for its floating label. Taking that room out of its height lets the label
 * hang into the gap above instead, so its outline lines up with a choice field beside it and a line that shows a text field
 * for some choices only stays in the same place for all of them.
 */
fun Modifier.labelInGapAbove(): Modifier = layout { measurable, constraints ->
    val top = 8.dp.roundToPx()
    val placeable = measurable.measure(constraints)
    layout(placeable.width, placeable.height - top) { placeable.placeRelative(0, -top) }
}
