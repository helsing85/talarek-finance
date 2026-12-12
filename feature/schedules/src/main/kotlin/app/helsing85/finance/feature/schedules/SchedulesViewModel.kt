package app.helsing85.finance.feature.schedules

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.helsing85.finance.core.data.EditorChoices
import app.helsing85.finance.core.data.LedgerRepository
import app.helsing85.finance.core.data.ScheduleRepository
import app.helsing85.finance.core.platform.ScheduleSettings
import app.helsing85.finance.core.data.ScheduleStepResult
import app.helsing85.finance.core.domain.schedule.Occurrence
import app.helsing85.finance.core.domain.schedule.Schedule
import app.helsing85.finance.core.model.ScheduleId
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class SchedulesViewModel @Inject constructor(
    private val schedules: ScheduleRepository,
    ledger: LedgerRepository,
    private val scheduleSettings: ScheduleSettings,
) : ViewModel() {
    /**
     * Whether to ask Android, once, for leave to notify: reminders are on, some schedule has one, and the question has
     * not been asked before. The screen also checks that the leave is still missing.
     */
    val askForNotifications: StateFlow<Boolean> = combine(
        scheduleSettings.reminders,
        scheduleSettings.askedForNotifications,
        schedules.schedules(),
    ) { reminders, asked, list -> reminders.on && !asked && list.any { it.reminderDays != null } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    fun markAskedForNotifications() {
        viewModelScope.launch { scheduleSettings.markAskedForNotifications() }
    }

    private val _skipFailed = MutableStateFlow(false)

    /** The last skip found its repetition already gone, entered or skipped elsewhere. */
    val skipFailed: StateFlow<Boolean> = _skipFailed.asStateFlow()

    val state: StateFlow<SchedulesUiState> = combine(schedules.schedules(), ledger.editorChoices(LocalDate.now())) { list, choices ->
        val today = LocalDate.now()
        SchedulesUiState.Ready(scheduleGroups(list, choices, today, schedules.weekStart), today, choices.accounts.firstOrNull { !it.closed }?.id)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SchedulesUiState.Loading)

    fun skip(id: Long, occurrence: Occurrence) {
        viewModelScope.launch {
            val result = schedules.skip(ScheduleId(id), occurrence)
            _skipFailed.value = result !is ScheduleStepResult.Done
        }
    }

    fun dismissSkipFailed() {
        _skipFailed.value = false
    }

    fun delete(id: Long) {
        viewModelScope.launch { schedules.delete(ScheduleId(id)) }
    }
}

/** Groups [schedules] by when each is next due, soonest first. */
internal fun scheduleGroups(schedules: List<Schedule>, choices: EditorChoices, today: LocalDate, weekStart: DayOfWeek): List<ScheduleGroup> {
    val accounts = choices.accounts.associateBy { it.id }
    val categories = choices.categories.associateBy { it.id }
    val projects = choices.projects.associateBy { it.id }
    val rows = schedules.map { schedule ->
        val t = schedule.template
        val account = accounts[t.accountId.value]
        val next = schedule.next(weekStart)
        // A split of one line shows as that line.
        val oneLine = t.splits.singleOrNull()
        val transfer = oneLine?.transfer ?: t.transfer
        val category = (oneLine?.categoryId ?: t.categoryId)?.let { categories[it.value] }
        ScheduleRow(
            id = schedule.id.value,
            accountId = t.accountId.value,
            next = next,
            payee = t.payee?.takeIf { it.isNotBlank() },
            kind = when {
                transfer != null -> RowKind.TransferTo(accounts[transfer.targetAccountId.value]?.name.orEmpty())
                t.splits.size > 1 -> RowKind.Split(t.splits.size)
                category != null -> RowKind.Category(listOfNotNull(category.parentName, category.name).joinToString(": "))
                else -> RowKind.Uncategorized
            },
            project = (oneLine?.projectId ?: t.projectId)?.let { projects[it.value] }?.let { listOfNotNull(it.parentName, it.name).joinToString(": ") },
            memo = (t.memo?.takeIf { it.isNotBlank() } ?: oneLine?.memo)?.takeIf { it.isNotBlank() },
            account = account?.name.orEmpty(),
            swatch = when {
                transfer != null -> RowSwatch.Transfer
                else -> category?.color?.let(RowSwatch::Argb) ?: RowSwatch.Nothing
            },
            amountMinor = t.amountMinor,
            currencyCode = account?.currencyCode.orEmpty(),
            exponent = account?.exponent ?: 2,
            repeat = schedule.recurrence.repeat,
            ending = schedule.recurrence.ending,
            reminderDue = next != null && schedule.reminderStart(next)?.let { it <= today } == true,
        )
    }
    return rows.sortedWith(compareBy(nullsLast()) { it.next?.date })
        .groupBy { dueGroup(it.next?.date, today) }
        .map { (due, rows) -> ScheduleGroup(due, rows) }
}

internal fun dueGroup(date: LocalDate?, today: LocalDate): DueGroup {
    if (date == null) return DueGroup.NothingLeft
    if (date < today) return DueGroup.Overdue
    if (date == today) return DueGroup.Today
    val months = ChronoUnit.MONTHS.between(today.withDayOfMonth(1), date.withDayOfMonth(1)).toInt()
    val years = date.year - today.year
    return when {
        months == 0 -> DueGroup.ThisMonth
        months == 1 -> DueGroup.NextMonth
        years == 0 -> DueGroup.InMonths(months)
        years == 1 -> DueGroup.NextYear
        else -> DueGroup.InYears(years)
    }
}
