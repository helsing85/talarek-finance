package app.helsing85.finance.core.designsystem

import java.time.LocalDate
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.layout.fillMaxSize

// The parts every list of transactions builds its rows from, so that all of them look alike: the date (with the account
// where a list spans accounts), the payee, what it was for, and the memo.

/**
 * The payee's line, always the height of a payee. With no payee, [instead] takes its place at the small size it has
 * elsewhere, with [insteadIcon] before it when given.
 */
@Composable
fun PayeeLine(payee: String?, instead: String?, insteadColor: Color? = null, insteadIcon: LeadingIcon? = null) {
    if (payee != null) {
        Text(payee, maxLines = 1, overflow = TextOverflow.Ellipsis)
    } else {
        Box(contentAlignment = Alignment.CenterStart) {
            Text("")
            DotText(instead.orEmpty(), insteadColor, insteadIcon)
        }
    }
}

/**
 * The words every list of transactions uses for what a line was for, kept here so that all of them read alike: "No
 * category", "Transfer to …", "Transfer from …", "Split into 2".
 */
object RowWords {
    @Composable
    fun noCategory(): String = stringResource(R.string.row_no_category)

    @Composable
    fun transferTo(account: String): String = stringResource(R.string.row_transfer_to, account)

    @Composable
    fun transferFrom(account: String): String = stringResource(R.string.row_transfer_from, account)

    @Composable
    fun splitInto(parts: Int): String = stringResource(R.string.row_split_into, parts)
}

/** A small icon that leads a line, before its dot; [description] is what a screen reader says for it. */
class LeadingIcon(val image: ImageVector, val description: String)

/**
 * The hourglass before the date of a transaction dated after [today]: it is entered, but its money has not moved yet,
 * so balances up to today leave it out. Null for any other date.
 */
@Composable
fun datedAheadIcon(date: LocalDate, today: LocalDate = LocalDate.now()): LeadingIcon? =
    if (date > today) LeadingIcon(TalarekIcons.DatedAhead, stringResource(R.string.row_dated_ahead)) else null

/**
 * A small, faint line of text, led by a dot of [dotColor] when given, and before the dot by [icon] when given. A
 * [project] follows the text after a small briefcase (see [WithProject]).
 */
@Composable
fun DotText(text: String?, dotColor: Color?, icon: LeadingIcon? = null, project: String? = null) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) {
            Icon(
                icon.image,
                contentDescription = icon.description,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(end = 4.dp).size(14.dp),
            )
        }
        if (dotColor != null) Dot(dotColor, Modifier.padding(end = 6.dp), size = 8.dp)
        WithProject(text, project, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * What a line was for, then its project after a small briefcase, [TalarekIcons.Project], in place of a dot between
 * them. The briefcase is part of the text, at its size, so the whole line still ends in "…" when it is too long, and a
 * screen reader says "Project" there.
 */
@Composable
fun WithProject(text: String?, project: String?, style: TextStyle, color: Color, modifier: Modifier = Modifier) {
    val projectWord = stringResource(R.string.row_project)
    val line = buildAnnotatedString {
        if (text != null) append(text)
        if (project != null) {
            if (text != null) append("  ")
            appendInlineContent(PROJECT_ICON, projectWord)
            append("\u00A0")
            append(project)
        }
    }
    Text(
        line,
        modifier,
        style = style,
        color = color,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        inlineContent = if (project == null) emptyMap() else mapOf(
            PROJECT_ICON to InlineTextContent(Placeholder(1.em, 1.em, PlaceholderVerticalAlign.TextCenter)) {
                Icon(TalarekIcons.Project, contentDescription = null, tint = color, modifier = Modifier.fillMaxSize())
            },
        ),
    )
}

private const val PROJECT_ICON = "project"

/** A coming repetition's first line: the schedule icon, then [text], red when [overdue]. */
@Composable
fun ScheduledDateLine(text: String, overdue: Boolean, iconDescription: String, bell: Boolean = false) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            TalarekIcons.Schedules,
            contentDescription = iconDescription,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(end = 4.dp).size(14.dp),
        )
        Text(
            text,
            style = MaterialTheme.typography.bodySmall,
            color = if (overdue) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        // A reminder that has started, just after the date it is about.
        if (bell) {
            Icon(
                Icons.Filled.NotificationsActive,
                contentDescription = stringResource(R.string.reminder_due),
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 6.dp).size(16.dp),
            )
        }
    }
}

/** The tint across a coming repetition's row, so it is told apart anywhere in a long list. */
@Composable
fun scheduledRowColor(): Color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)
