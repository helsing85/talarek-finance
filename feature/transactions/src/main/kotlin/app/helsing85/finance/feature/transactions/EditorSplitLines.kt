package app.helsing85.finance.feature.transactions

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.helsing85.finance.core.data.EntryDraft
import app.helsing85.finance.core.data.EntryKind
import app.helsing85.finance.core.data.currency
import app.helsing85.finance.core.data.remainingToShow
import app.helsing85.finance.core.data.signedLine
import app.helsing85.finance.core.designsystem.Dot
import app.helsing85.finance.core.designsystem.MoneyText
import app.helsing85.finance.core.designsystem.rowAmountStyle
import app.helsing85.finance.core.designsystem.RowWords
import app.helsing85.finance.core.designsystem.WithProject
import app.helsing85.finance.core.designsystem.categoryColor
import app.helsing85.finance.core.designsystem.formatMoney
import app.helsing85.finance.core.designsystem.isDarkTheme
import app.helsing85.finance.core.designsystem.transferDotColor

// A split transaction's lines in the editor: the one open for editing, and the others at rest.

/** The split line being edited, at full size. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun OpenLine(
    line: EntryDraft,
    state: EditorUiState.Ready,
    actions: EditorActions,
    focusAmount: Boolean,
    onDone: () -> Unit,
) {
    // The lines above may have just closed, which moves this one, so it could end up out of sight.
    val inView = remember { BringIntoViewRequester() }
    LaunchedEffect(Unit) {
        withFrameNanos {}
        inView.bringIntoView()
    }
    Card(Modifier.fillMaxWidth().bringIntoViewRequester(inView)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            EntryFields(line, state, actions, focusAmount = focusAmount) { switchModifier ->
                KindSwitch(
                    modifier = switchModifier,
                    selected = setOf(
                        when {
                            line.kind == EntryKind.EXPENSE -> KindTab.EXPENSE
                            line.kind == EntryKind.INCOME -> KindTab.INCOME
                            else -> KindTab.TRANSFER
                        },
                    ),
                    tabs = LINE_TABS,
                    onSelect = { tab ->
                        when (tab) {
                            KindTab.INCOME -> actions.onChangeKind(line.key, EntryKind.INCOME)
                            KindTab.TRANSFER -> if (!line.kind.isTransfer) actions.onChangeKind(line.key, EntryKind.TRANSFER_TO)
                            else -> actions.onChangeKind(line.key, EntryKind.EXPENSE)
                        }
                    },
                )
            }
            MemoField(line.memo, state.memos) { memo -> actions.onChangeEntry(line.key) { it.copy(memo = memo) } }
            Row(Modifier.fillMaxWidth()) {
                // Removing the last line ends the split, and the amount at the top stays.
                // It sits apart from the other two, so that it is not pressed by accident.
                TextButton(onClick = { actions.onRemoveLine(line.key) }) { Text(stringResource(R.string.editor_remove_line)) }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { actions.onCopyLine(line.key) }) { Text(stringResource(R.string.editor_copy_line)) }
                TextButton(onClick = onDone) { Text(stringResource(R.string.editor_line_done)) }
            }
        }
    }
}

/**
 * A split line at rest: its memo and amount, with its category and project on lines of their own, smaller, below. With
 * no memo, the category moves up, so the main row is never blank. Tapping it opens it for editing.
 */
@Composable
internal fun ClosedLine(line: EntryDraft, state: EditorUiState.Ready, onOpen: () -> Unit) {
    val account = state.accounts.firstOrNull { it.id == state.draft.accountId }
    val colors = MaterialTheme.colorScheme
    val problem = state.problems.fields.entries.firstOrNull { it.key.first == line.key }?.value
    val target = state.accounts.firstOrNull { it.id == line.targetAccountId }?.name
    val where = when {
        line.kind == EntryKind.TRANSFER_TO && target != null -> RowWords.transferTo(target)
        line.kind == EntryKind.TRANSFER_FROM && target != null -> RowWords.transferFrom(target)
        line.kind.isTransfer -> stringResource(R.string.editor_choose_account)
        else -> state.categories.firstOrNull { it.id == line.categoryId }?.label ?: RowWords.noCategory()
    }
    // Each line's own color here, where a split's lines are shown one by one.
    val dot = when {
        line.kind.isTransfer -> transferDotColor()
        else -> line.categoryId?.let { state.categoryColors[it] }?.let { categoryColor(it, isDarkTheme()) }
    }
    val memo = line.memo.trim().takeIf { it.isNotEmpty() }
    val project = state.projects.firstOrNull { it.id == line.projectId }?.label
    val signed = account?.let { signedLine(line, it.currency()) }
    val shape = MaterialTheme.shapes.medium
    val small = @Composable { text: String ->
        Text(text, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    Card(
        Modifier.fillMaxWidth()
            .then(if (problem != null) Modifier.border(1.dp, colors.error, shape) else Modifier)
            .clip(shape)
            .clickable(onClick = onOpen),
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (memo == null && dot != null) Dot(dot, Modifier.padding(end = 8.dp), size = 10.dp)
                // A category here shares its row with the amount, so a long one may take a second line.
                Text(memo ?: where, Modifier.weight(1f).padding(end = 12.dp), maxLines = if (memo == null) 2 else 1, overflow = TextOverflow.Ellipsis)
                if (signed != null) {
                    MoneyText(signed, account.currencyCode, account.exponent, style = rowAmountStyle())
                } else {
                    Text(remainingLabel(line, state) ?: line.amountText, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
            }
            // Below the amount they have the whole width, as they can be long.
            if (memo != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (dot != null) Dot(dot, Modifier.padding(end = 6.dp), size = 8.dp)
                    small(where)
                }
            }
            if (project != null) WithProject(null, project, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            if (problem != null) {
                Text(problemText(problem), style = MaterialTheme.typography.bodySmall, color = colors.error)
            }
        }
    }
}

/** What an empty split line would take, in its label, because a label stays in view while the field is empty. */
@Composable
internal fun remainingLabel(entry: EntryDraft, state: EditorUiState.Ready): String? {
    if (entry.key == state.draft.main.key || entry.amountText.isNotBlank()) return null
    val account = state.accounts.firstOrNull { it.id == state.draft.accountId } ?: return null
    val remaining = remainingToShow(state.draft, account.currency())?.takeIf { it != 0L } ?: return null
    return stringResource(R.string.editor_remaining, formatMoney(remaining, account.currencyCode, account.exponent))
}
