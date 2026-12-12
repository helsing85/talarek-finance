package app.helsing85.finance.feature.transactions

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Switch
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.helsing85.finance.core.data.EndKind
import app.helsing85.finance.core.data.MAX_REMINDER_DAYS
import app.helsing85.finance.core.data.RepeatKind
import app.helsing85.finance.core.data.ScheduleDraft
import app.helsing85.finance.core.data.ScheduleField
import app.helsing85.finance.core.data.ScheduleProblem
import app.helsing85.finance.core.data.localeWeekStart
import app.helsing85.finance.core.designsystem.ChoiceSheet
import app.helsing85.finance.core.designsystem.DateField
import app.helsing85.finance.core.designsystem.labelInGapAbove
import app.helsing85.finance.core.designsystem.NumberStepper
import app.helsing85.finance.core.designsystem.PickerField
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

/** How often a schedule repeats, when it ends and when to remind, below the transaction it repeats. */
@Composable
internal fun ScheduleSection(
    draft: ScheduleDraft,
    problems: Map<ScheduleField, ScheduleProblem>,
    date: LocalDate,
    onChange: ((ScheduleDraft) -> ScheduleDraft) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        HorizontalDivider(Modifier.padding(top = 4.dp))
        Text(stringResource(R.string.schedule_repeat), style = MaterialTheme.typography.titleSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (draft.repeatKind != RepeatKind.ONCE) {
                NumberField(
                    label = stringResource(R.string.schedule_every),
                    text = draft.stepText,
                    problem = problems[ScheduleField.STEP],
                    onChange = { text -> onChange { it.copy(stepText = text) } },
                    modifier = Modifier.weight(1f),
                )
            }
            OptionField(
                label = stringResource(if (draft.repeatKind == RepeatKind.ONCE) R.string.schedule_repeat else R.string.schedule_unit),
                selected = draft.repeatKind,
                options = RepeatKind.entries,
                name = { repeatName(it) },
                onPick = { kind -> onChange { it.copy(repeatKind = kind) } },
                modifier = Modifier.weight(1f),
            )
        }
        if (draft.repeatKind == RepeatKind.WEEKS) {
            Text(stringResource(R.string.schedule_on_days), style = MaterialTheme.typography.bodySmall)
            val locale = Locale.getDefault()
            val days = remember(locale) { DayOfWeek.entries.let { all -> all.drop(localeWeekStart().ordinal) + all.take(localeWeekStart().ordinal) } }
            // All seven on one line, equal in width, by their two-letter names; a screen reader says the full name.
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                days.forEach { day ->
                    val full = day.getDisplayName(TextStyle.FULL_STANDALONE, locale)
                    DayButton(stringResource(dayShort(day)), full, day in draft.weekDays, Modifier.weight(1f)) {
                        onChange { it.copy(weekDays = if (day in it.weekDays) it.weekDays - day else it.weekDays + day) }
                    }
                }
            }
            if (draft.weekDays.isEmpty()) {
                Text(
                    stringResource(R.string.schedule_same_day, date.dayOfWeek.getDisplayName(TextStyle.FULL, locale)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (draft.repeatKind != RepeatKind.ONCE) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OptionField(
                    label = stringResource(R.string.schedule_ends),
                    selected = draft.endKind,
                    options = EndKind.entries,
                    name = { endName(it) },
                    onPick = { kind -> onChange { it.copy(endKind = kind, endDate = it.endDate ?: date.plusYears(1)) } },
                    modifier = Modifier.weight(1f),
                )
                when (draft.endKind) {
                    EndKind.NEVER -> Unit
                    EndKind.AFTER -> NumberField(
                        label = stringResource(R.string.schedule_times_left),
                        text = draft.countText,
                        problem = problems[ScheduleField.COUNT],
                        onChange = { text -> onChange { it.copy(countText = text) } },
                        modifier = Modifier.weight(1f),
                    )
                    EndKind.ON -> Column(Modifier.weight(1f)) {
                        DateField(stringResource(R.string.schedule_last_date), draft.endDate ?: date, { end -> onChange { it.copy(endDate = end) } })
                        problems[ScheduleField.END_DATE]?.let {
                            Text(problemText(it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
        ReminderField(draft.reminderDays) { days -> onChange { it.copy(reminderDays = days) } }
        if (draft.skipped.isNotEmpty()) {
            Text(
                pluralStringResource(R.plurals.schedule_skipped, draft.skipped.size, draft.skipped.size),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * Whether to remind, as a switch, and how many days before, with − and + or typed; 0 is on the day. Switched off and
 * on again, it comes back with the days it had.
 */
@Composable
private fun ReminderField(days: Int?, onChange: (Int?) -> Unit) {
    var last by rememberSaveable { mutableIntStateOf(days ?: 0) }
    Column {
        Row(
            Modifier.fillMaxWidth()
                .toggleable(value = days != null, role = Role.Switch) { on -> onChange(if (on) last else null) }
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.schedule_reminder), style = MaterialTheme.typography.bodyLarge)
                Text(reminderName(days), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(checked = days != null, onCheckedChange = null)
        }
        if (days != null) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.schedule_days_before_label), Modifier.weight(1f))
                NumberStepper(days, { last = it; onChange(it) }, 0..MAX_REMINDER_DAYS)
            }
        }
    }
}

@Composable
private fun NumberField(label: String, text: String, problem: ScheduleProblem?, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    OutlinedTextField(
        value = text,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        isError = problem != null,
        supportingText = problem?.let { { Text(problemText(it)) } },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = modifier.labelInGapAbove(),
    )
}

/**
 * A field that opens a short list to choose from, as a sheet with radio buttons like Settings' choices.
 */
@Composable
private fun <T> OptionField(
    label: String,
    selected: T,
    options: List<T>,
    name: @Composable (T) -> String,
    onPick: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    PickerField(label, name(selected), modifier) { open = true }
    if (open) {
        ChoiceSheet(label, options, selected, name, onPick, onDismiss = { open = false })
    }
}

@Composable
private fun repeatName(kind: RepeatKind): String = stringResource(
    when (kind) {
        RepeatKind.ONCE -> R.string.schedule_once
        RepeatKind.DAYS -> R.string.schedule_days
        RepeatKind.WEEKS -> R.string.schedule_weeks
        RepeatKind.MONTHS -> R.string.schedule_months
    },
)

@Composable
private fun endName(kind: EndKind): String = stringResource(
    when (kind) {
        EndKind.NEVER -> R.string.schedule_never
        EndKind.AFTER -> R.string.schedule_after
        EndKind.ON -> R.string.schedule_on_date
    },
)

@Composable
internal fun reminderName(days: Int?): String = when (days) {
    null -> stringResource(R.string.schedule_no_reminder)
    0 -> stringResource(R.string.schedule_on_the_day)
    else -> pluralStringResource(R.plurals.schedule_days_before, days, days)
}

@Composable
private fun problemText(problem: ScheduleProblem): String = stringResource(
    when (problem) {
        ScheduleProblem.REQUIRED -> R.string.editor_required
        ScheduleProblem.NOT_A_NUMBER -> R.string.schedule_whole_number
        ScheduleProblem.TOO_SMALL -> R.string.schedule_at_least_one
        ScheduleProblem.TOO_LARGE -> R.string.editor_too_large
        ScheduleProblem.BEFORE_START -> R.string.schedule_end_before_start
    },
)

/**
 * A day to tick, drawn like a filter chip but with its name centered and no inner padding, so two letters fit even when
 * seven share a narrow line.
 */
@Composable
private fun DayButton(short: String, full: String, selected: Boolean, modifier: Modifier, onToggle: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier.height(40.dp)
            .clip(shape)
            .then(if (selected) Modifier.background(colors.secondaryContainer) else Modifier.border(1.dp, colors.outlineVariant, shape))
            .toggleable(value = selected, role = Role.Checkbox, onValueChange = { onToggle() })
            .semantics { contentDescription = full },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            short,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) colors.onSecondaryContainer else colors.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
        )
    }
}

/** A day's two-letter name, as calendars write it. */
private fun dayShort(day: DayOfWeek): Int = when (day) {
    DayOfWeek.MONDAY -> R.string.schedule_day_monday
    DayOfWeek.TUESDAY -> R.string.schedule_day_tuesday
    DayOfWeek.WEDNESDAY -> R.string.schedule_day_wednesday
    DayOfWeek.THURSDAY -> R.string.schedule_day_thursday
    DayOfWeek.FRIDAY -> R.string.schedule_day_friday
    DayOfWeek.SATURDAY -> R.string.schedule_day_saturday
    DayOfWeek.SUNDAY -> R.string.schedule_day_sunday
}
