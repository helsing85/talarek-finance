package app.helsing85.finance.feature.transactions

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.helsing85.finance.core.designsystem.statusIcon
import app.helsing85.finance.core.designsystem.statusName
import app.helsing85.finance.core.model.TransactionStatus

// The editor's two switches: the kind beside the amount, and the status beside the account.

internal enum class KindTab { EXPENSE, INCOME, TRANSFER, SPLIT }

internal val LINE_TABS = listOf(KindTab.EXPENSE, KindTab.INCOME, KindTab.TRANSFER)

/**
 * One tap to change the kind, beside the amount, as wide as the status and project fields below it, its symbols sharing
 * the width. The symbols are not words, so each has a name for screen readers.
 */
@Composable
internal fun KindSwitch(
    selected: Set<KindTab>,
    tabs: List<KindTab>,
    modifier: Modifier = Modifier,
    disabled: Set<KindTab> = emptySet(),
    onSelect: (KindTab) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.extraSmall
    Row(
        modifier.padding(top = 8.dp).height(56.dp).clip(shape).border(1.dp, colors.outline, shape).selectableGroup(),
    ) {
        tabs.forEach { tab ->
            val name = stringResource(
                when (tab) {
                    KindTab.EXPENSE -> R.string.editor_expense
                    KindTab.INCOME -> R.string.editor_income
                    KindTab.TRANSFER -> R.string.editor_transfer
                    KindTab.SPLIT -> R.string.editor_split
                },
            )
            val isSelected = tab in selected
            Box(
                Modifier.weight(1f).fillMaxHeight()
                    .selectable(selected = isSelected, enabled = tab !in disabled, role = if (tab == KindTab.SPLIT) Role.Switch else Role.RadioButton, onClick = { onSelect(tab) })
                    .semantics { contentDescription = name }
                    // Tinted as the status switch is, inset from the border.
                    .padding(horizontal = 4.dp, vertical = 9.dp)
                    .clip(MaterialTheme.shapes.small)
                    .background(if (isSelected) colors.secondaryContainer else Color.Transparent),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    when (tab) {
                        KindTab.EXPENSE -> "\u2212"
                        KindTab.INCOME -> "+"
                        KindTab.TRANSFER -> "\u21C4"
                        KindTab.SPLIT -> "\u00F7"
                    },
                    Modifier.clearAndSetSemantics {},
                    style = MaterialTheme.typography.titleLarge,
                    color = when {
                        isSelected -> colors.onSecondaryContainer
                        tab in disabled -> colors.onSurfaceVariant.copy(alpha = 0.38f)
                        else -> colors.onSurfaceVariant
                    },
                )
            }
        }
    }
}

/**
 * The four statuses side by side, each with the mark the lists use, so one tap sets it and the current one is always in
 * view. The chosen one's name sits in a gap in the top border, as a text field's label does, since the marks are not
 * words; so the switch is no taller than the fields beside it.
 */
@Composable
internal fun StatusField(
    label: String,
    status: TransactionStatus,
    onChange: (TransactionStatus) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.extraSmall
    var nameWidth by remember { mutableIntStateOf(0) }
    Box(modifier) {
        Row(
            Modifier.fillMaxWidth().height(56.dp)
                .drawWithContent {
                    drawContent()
                    val stroke = 1.dp.toPx()
                    val gapStart = STATUS_NAME_START.toPx()
                    // The border, open where the name crosses it.
                    clipRect(gapStart, -stroke, gapStart + nameWidth, stroke * 2, ClipOp.Difference) {
                        inset(stroke / 2) {
                            drawOutline(shape.createOutline(size, layoutDirection, this), colors.outline, style = Stroke(stroke))
                        }
                    }
                }
                .clip(shape)
                .selectableGroup().semantics { contentDescription = label },
        ) {
            TransactionStatus.entries.forEach { option ->
                val isSelected = option == status
                val name = statusName(option)
                Box(
                    Modifier.weight(1f).fillMaxHeight()
                        .selectable(selected = isSelected, role = Role.RadioButton, onClick = { onChange(option) })
                        .semantics { contentDescription = name }
                        // The chosen one's tint keeps clear of the border, where the name sits.
                        .padding(horizontal = 4.dp, vertical = 9.dp)
                        .clip(MaterialTheme.shapes.small)
                        .background(if (isSelected) colors.secondaryContainer else Color.Transparent),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        statusIcon(option),
                        contentDescription = null,
                        tint = when {
                            isSelected && option == TransactionStatus.RECONCILED -> colors.primary
                            isSelected -> colors.onSecondaryContainer
                            else -> colors.onSurfaceVariant
                        },
                    )
                }
            }
        }
        Text(
            statusName(status),
            Modifier
                // Centered on the top border, without taking room from what lies above.
                .layout { measurable, constraints ->
                    val placeable = measurable.measure(constraints)
                    layout(placeable.width, placeable.height) { placeable.place(STATUS_NAME_START.roundToPx(), -placeable.height / 2) }
                }
                .onSizeChanged { nameWidth = it.width }
                .padding(horizontal = 4.dp)
                .clearAndSetSemantics {},
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Where the gap for the status's name starts in the top border; the name itself starts 4 dp later, as a field's label. */
private val STATUS_NAME_START = 8.dp
