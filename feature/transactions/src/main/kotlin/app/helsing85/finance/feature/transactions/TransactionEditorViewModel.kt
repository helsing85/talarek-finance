package app.helsing85.finance.feature.transactions

import app.helsing85.finance.core.model.AccountPickGroup
import app.helsing85.finance.core.data.accountPickGroups
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.helsing85.finance.core.data.DraftCheck
import app.helsing85.finance.core.data.DraftField
import app.helsing85.finance.core.data.DraftProblems
import app.helsing85.finance.core.data.EntryDraft
import app.helsing85.finance.core.data.EntryKind
import app.helsing85.finance.core.data.FieldProblem
import app.helsing85.finance.core.data.TransactionDraft
import app.helsing85.finance.core.data.addLine
import app.helsing85.finance.core.data.checkDraft
import app.helsing85.finance.core.data.copyLine
import app.helsing85.finance.core.data.copyOf
import app.helsing85.finance.core.data.currency
import app.helsing85.finance.core.data.fillRemaining
import app.helsing85.finance.core.data.draftOf
import app.helsing85.finance.core.data.linesTotal
import app.helsing85.finance.core.data.removeLine
import app.helsing85.finance.core.data.toSplit
import app.helsing85.finance.core.data.updateEntry
import app.helsing85.finance.core.data.withKind
import app.helsing85.finance.core.data.withStatus
import app.helsing85.finance.core.data.CatalogRepository
import app.helsing85.finance.core.data.CatalogResult
import app.helsing85.finance.core.data.EditorChoices
import app.helsing85.finance.core.data.HierarchyKind
import app.helsing85.finance.core.data.LedgerRepository
import app.helsing85.finance.core.platform.DisplaySettings
import app.helsing85.finance.core.data.SaveResult
import app.helsing85.finance.core.data.ScheduleDraft
import app.helsing85.finance.core.data.ScheduleDraftCheck
import app.helsing85.finance.core.data.ScheduleField
import app.helsing85.finance.core.data.ScheduleProblem
import app.helsing85.finance.core.data.ScheduleRepository
import app.helsing85.finance.core.data.ScheduleSaveResult
import app.helsing85.finance.core.data.ScheduleStepResult
import app.helsing85.finance.core.data.checkScheduleDraft
import app.helsing85.finance.core.data.scheduleDraftOf
import app.helsing85.finance.core.domain.schedule.Occurrence
import app.helsing85.finance.core.domain.schedule.Schedule
import app.helsing85.finance.core.model.ScheduleId
import androidx.navigation3.runtime.NavKey
import app.helsing85.finance.core.database.AccountOverviewRow
import app.helsing85.finance.core.database.NamedChoiceRow
import app.helsing85.finance.core.designsystem.Choice
import app.helsing85.finance.core.model.TransactionId
import app.helsing85.finance.core.model.TransactionStatus
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class EditorMode { NEW, EDIT, COPY }

/** What the editor writes: a transaction, a schedule, or a transaction entered from a schedule's repetition. */
enum class EditorKind { TRANSACTION, SCHEDULE, REPETITION }

private fun NamedChoiceRow.toChoice() = Choice(id, listOfNotNull(parentName, name).joinToString(": "), parentId, name)

/** Where a category filled in by the editor came from. */
enum class CategorySource { PAYEE, MEMO }

/** A category the editor filled in, which stays marked while the entry still has it. */
private data class AutoCategory(val source: CategorySource, val categoryId: Long)

sealed interface EditorUiState {
    data object Loading : EditorUiState

    @Immutable
    data class Ready(
        val mode: EditorMode,
        val draft: TransactionDraft,
        val accounts: List<AccountOverviewRow>,
        /** The account picker's headings; empty for a plain list. */
        val accountGroups: List<AccountPickGroup> = emptyList(),
        /** The stored exchange rates, to suggest one in a transfer between currencies. */
        val rates: app.helsing85.finance.core.domain.report.RateTable? = null,
        val categories: List<Choice>,
        val projects: List<Choice>,
        /** Each category's color, as ARGB, by id. */
        val categoryColors: Map<Long, Int> = emptyMap(),
        val payees: List<String>,
        val memos: List<String> = emptyList(),
        /** The entries, by key, whose category the editor filled in, and from what. */
        val autoCategories: Map<Int, CategorySource> = emptyMap(),
        val problems: DraftProblems = DraftProblems(),
        val hasChanges: Boolean = false,
        val saveFailed: Boolean = false,
        /** The last press of Save was refused, and nothing has been changed since. */
        val saveRefused: Boolean = false,
        val justSaved: Boolean = false,
        /** Rises with each new row started in this editor, so that each one puts the cursor on its amount. */
        val newRowNumber: Int = 0,
        val kind: EditorKind = EditorKind.TRANSACTION,
        /** The repeat, ending and reminder, when [kind] is [EditorKind.SCHEDULE]. */
        val schedule: ScheduleDraft? = null,
        val scheduleProblems: Map<ScheduleField, ScheduleProblem> = emptyMap(),
        /** The repetition was entered or skipped elsewhere, or its schedule changed, so it cannot be saved. */
        val stale: Boolean = false,
    ) : EditorUiState
}

private data class Editing(
    val mode: EditorMode,
    val draft: TransactionDraft,
    /** What leaving without saving would lose nothing against. */
    val baseline: TransactionDraft,
    val kind: EditorKind = EditorKind.TRANSACTION,
    val scheduleId: Long? = null,
    val schedule: ScheduleDraft? = null,
    val scheduleBaseline: ScheduleDraft? = null,
    val occurrence: Occurrence? = null,
    val stale: Boolean = false,
    val checkOnEveryChange: Boolean = false,
    val saveFailed: Boolean = false,
    val saveRefused: Boolean = false,
    val justSaved: Boolean = false,
    /**
     * The entries, by key, whose category a person chose, even if they chose none, or that were loaded with the row, so
     * nothing may fill it in for them.
     */
    val chosenCategories: Set<Int> = emptySet(),
    val autoCategories: Map<Int, AutoCategory> = emptyMap(),
    val newRowNumber: Int = 0,
)

@OptIn(FlowPreview::class)
@HiltViewModel(assistedFactory = TransactionEditorViewModel.Factory::class)
class TransactionEditorViewModel @AssistedInject constructor(
    private val repository: LedgerRepository,
    private val catalog: CatalogRepository,
    private val schedules: ScheduleRepository,
    displaySettings: DisplaySettings,
    @Assisted private val key: NavKey,
) : ViewModel() {
    private val editing = MutableStateFlow<Editing?>(null)
    private val choices = repository.editorChoices(LocalDate.now())
    private val _finished = MutableStateFlow(false)

    /** True once the editor has nothing left to do and should close. */
    val finished: StateFlow<Boolean> = _finished.asStateFlow()

    /** The picker's headings (empty while it lists accounts plainly), and the stored rates, for suggesting one. */
    private val extras = combine(displaySettings.accountsByGroup, repository.overview(LocalDate.now())) { byGroup, overview ->
        (if (byGroup) accountPickGroups(overview.accounts, overview.groups, overview.members) else emptyList()) to overview.rates
    }

    val state: StateFlow<EditorUiState> = combine(choices, editing, extras) { choices, editing, (groups, rates) ->
        if (editing == null) EditorUiState.Loading else toState(choices, editing).copy(accountGroups = groups, rates = rates)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), EditorUiState.Loading)

    init {
        viewModelScope.launch { load() }
        viewModelScope.launch { fillInFromPayee() }
        viewModelScope.launch { fillInFromMemos() }
    }

    private suspend fun load() {
        when (val key = key) {
            is TransactionEditorRouteKey -> loadTransaction(key)
            is ScheduleEditorRouteKey -> loadSchedule(key)
            is EnterRepetitionRouteKey -> loadRepetition(key)
            else -> _finished.value = true
        }
    }

    private suspend fun loadSchedule(key: ScheduleEditorRouteKey) {
        val today = LocalDate.now()
        val id = key.scheduleId
        val from = key.fromTransactionId?.let { repository.transaction(TransactionId(it)) }
        if (id == null && from != null) {
            // As in the old app: the transaction's fields, repeating monthly from a month after it.
            val accounts = choices.first().accounts.associateBy { it.id }
            val made = draftOf(from, accounts)
            val draft = copyOf(made, made.date.plusMonths(1))
            val schedule = ScheduleDraft()
            editing.value = Editing(EditorMode.NEW, draft, draft, EditorKind.SCHEDULE, schedule = schedule, scheduleBaseline = schedule, chosenCategories = keysOf(draft))
            return
        }
        if (id == null) {
            val draft = TransactionDraft(date = today, accountId = key.accountId)
            val schedule = ScheduleDraft()
            editing.value = Editing(EditorMode.NEW, draft, draft, EditorKind.SCHEDULE, schedule = schedule, scheduleBaseline = schedule)
            return
        }
        val accounts = choices.first().accounts.associateBy { it.id }
        val stored = schedules.schedule(ScheduleId(id))
        if (stored == null) {
            _finished.value = true
            return
        }
        val draft = draftOf(stored.template, accounts).copy(id = null)
        val schedule = scheduleDraftOf(stored.recurrence, stored.reminderDays, stored.template.date)
        val editing = Editing(EditorMode.EDIT, draft, draft, EditorKind.SCHEDULE, id, schedule, schedule, chosenCategories = keysOf(draft))
        this.editing.value = if (key.copy) copyEditing(editing) else editing
    }

    private suspend fun loadRepetition(key: EnterRepetitionRouteKey) {
        val accounts = choices.first().accounts.associateBy { it.id }
        val stored = schedules.schedule(ScheduleId(key.scheduleId))
        if (stored == null) {
            _finished.value = true
            return
        }
        val occurrence = Occurrence(LocalDate.parse(key.date), key.repetition)
        // Dated today, as it is entered now; the occurrence keeps the due date for the stale check.
        val draft = draftOf(stored.template, accounts).copy(id = null, date = LocalDate.now())
        editing.value = Editing(
            EditorMode.NEW, draft, draft, EditorKind.REPETITION, key.scheduleId, occurrence = occurrence, chosenCategories = keysOf(draft),
        )
    }

    private suspend fun loadTransaction(key: TransactionEditorRouteKey) {
        val id = key.transactionId
        if (id == null) {
            val draft = TransactionDraft(date = LocalDate.now(), accountId = key.accountId)
            editing.value = Editing(EditorMode.NEW, draft, draft)
            return
        }
        val accounts = choices.first().accounts.associateBy { it.id }
        val transaction = repository.transaction(TransactionId(id))
        if (transaction == null) {
            _finished.value = true
            return
        }
        val draft = draftOf(transaction, accounts)
        val editing = Editing(EditorMode.EDIT, draft, draft, chosenCategories = keysOf(draft))
        this.editing.value = if (key.copy) copyEditing(editing) else editing
    }

    /** A copy of what [from] last saved. A schedule's copy keeps its date and rule, but not its skipped repetitions. */
    private fun copyEditing(from: Editing): Editing {
        val baseline = from.baseline
        return if (from.kind == EditorKind.SCHEDULE) {
            val copied = copyOf(baseline, baseline.date)
            val schedule = from.scheduleBaseline?.copy(skipped = emptyList(), skippedFor = null)
            Editing(EditorMode.COPY, copied, copied, EditorKind.SCHEDULE, schedule = schedule, scheduleBaseline = schedule, chosenCategories = keysOf(copied))
        } else {
            val copied = copyOf(baseline, LocalDate.now())
            Editing(EditorMode.COPY, copied, copied, chosenCategories = keysOf(copied))
        }
    }

    /** A whole transaction, not a split or a transfer, takes the category its payee usually has. */
    private suspend fun fillInFromPayee() {
        editing.map { it?.draft?.payee?.trim().orEmpty() }
            .distinctUntilChanged()
            .debounce(PAYEE_PAUSE_MILLIS)
            .collectLatest { payee ->
                val usual = if (payee.isEmpty()) null else repository.usualCategory(payee)?.value
                editing.update { current ->
                    if (current == null || current.draft.isSplit || current.draft.payee.trim() != payee) return@update current
                    current.fill(current.draft.main.key, CategorySource.PAYEE, usual)
                }
            }
    }

    /** Each split line takes the category its memo usually has. */
    private suspend fun fillInFromMemos() {
        editing.map { current -> current?.draft?.lines.orEmpty().associate { it.key to it.memo.trim() } }
            .distinctUntilChanged()
            .debounce(PAYEE_PAUSE_MILLIS)
            .collectLatest { memos ->
                memos.forEach { (key, memo) ->
                    val usual = if (memo.isEmpty()) null else repository.usualCategoryForMemo(memo)?.value
                    editing.update { current ->
                        val line = current?.draft?.lines?.firstOrNull { it.key == key }
                        if (line == null || line.memo.trim() != memo) current else current.fill(key, CategorySource.MEMO, usual)
                    }
                }
            }
    }

    private fun toState(choices: EditorChoices, editing: Editing): EditorUiState.Ready {
        val accounts = choices.accounts.associateBy { it.id }
        val problems = if (editing.checkOnEveryChange) {
            (checkDraft(editing.draft, accounts) as? DraftCheck.Problems)?.problems ?: DraftProblems()
        } else {
            DraftProblems()
        }
        val scheduleProblems = editing.schedule?.takeIf { editing.checkOnEveryChange }
            ?.let { (checkScheduleDraft(it, editing.draft.date) as? ScheduleDraftCheck.Problems)?.fields }
            .orEmpty()
        return EditorUiState.Ready(
            mode = editing.mode,
            draft = editing.draft,
            accounts = choices.accounts,
            categories = choices.categories.map { it.toChoice() },
            categoryColors = choices.categories.mapNotNull { row -> row.color?.let { row.id to it } }.toMap(),
            projects = choices.projects.map { it.toChoice() },
            payees = choices.payees,
            memos = choices.memos,
            autoCategories = editing.autoCategories.mapNotNull { (key, auto) -> (key to auto.source).takeIf { stillAuto(editing, key, auto) } }.toMap(),
            problems = problems,
            // A copy exists only in this form, so leaving it always loses something.
            hasChanges = editing.mode == EditorMode.COPY || editing.draft != editing.baseline || editing.schedule != editing.scheduleBaseline,
            saveFailed = editing.saveFailed,
            saveRefused = editing.saveRefused,
            justSaved = editing.justSaved,
            newRowNumber = editing.newRowNumber,
            kind = editing.kind,
            schedule = editing.schedule,
            scheduleProblems = scheduleProblems,
            stale = editing.stale,
        )
    }

    private fun change(transform: (TransactionDraft) -> TransactionDraft) {
        editing.update { current ->
            current?.copy(draft = transform(current.draft), saveFailed = false, saveRefused = false, justSaved = false)
        }
    }

    fun changeEntry(key: Int, change: (EntryDraft) -> EntryDraft) = change { updateEntry(it, key, change) }

    fun changeSchedule(transform: (ScheduleDraft) -> ScheduleDraft) {
        editing.update { current ->
            current?.schedule?.let { current.copy(schedule = transform(it), saveFailed = false, saveRefused = false) } ?: current
        }
    }

    fun chooseCategory(key: Int, categoryId: Long?) {
        editing.update { it?.copy(chosenCategories = it.chosenCategories + key, autoCategories = it.autoCategories - key) }
        changeEntry(key) { it.copy(categoryId = categoryId) }
    }

    /** Makes the category or project that was typed in a picker, and chooses it for this entry. */
    fun addCategory(key: Int, path: String) = addThenChoose(HierarchyKind.CATEGORY, path) { chooseCategory(key, it) }

    fun addProject(key: Int, path: String) = addThenChoose(HierarchyKind.PROJECT, path) { id ->
        changeEntry(key) { it.copy(projectId = id) }
    }

    private fun addThenChoose(kind: HierarchyKind, path: String, choose: (Long) -> Unit) {
        viewModelScope.launch {
            val result = try {
                catalog.findOrAdd(kind, path)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (result is CatalogResult.Done) choose(result.id) else editing.update { it?.copy(saveFailed = true) }
        }
    }

    fun changeKind(key: Int, kind: EntryKind) = change { draft ->
        updateEntry(draft, key) { withKind(it, kind, draft.status) }
    }

    fun makeSplit() = change(::toSplit)

    /** A line just added is empty on purpose, so it must not show errors until the next press of Save. */
    /** Puts the split's remaining amount into the line [lineKey], the one open for editing, or else as [fillRemaining] chooses. */
    fun fillRemainingAmount(lineKey: Int?) {
        viewModelScope.launch {
            val accounts = choices.first().accounts.associateBy { it.id }
            change { draft -> accounts[draft.accountId]?.currency()?.let { fillRemaining(draft, it, lineKey) } ?: draft }
        }
    }

    fun addSplitLine() {
        editing.update { it?.copy(checkOnEveryChange = false) }
        change(::addLine)
    }

    fun copySplitLine(key: Int) = change { copyLine(it, key) }

    fun removeSplitLine(key: Int) = change { removeLine(it, key) }

    fun changeDate(date: LocalDate) = change { it.copy(date = date) }

    fun changeAccount(accountId: Long) = change { it.copy(accountId = accountId) }

    fun changePayee(payee: String) = change { it.copy(payee = payee) }

    fun changeStatus(status: TransactionStatus) = change { withStatus(it, status) }

    /** Copies the row as it was last saved, so that changes not saved are left behind. */
    fun copy() {
        editing.update { current ->
            current?.let { copyEditing(it).copy(newRowNumber = it.newRowNumber) }
        }
    }

    /** Saves the changes, then goes on to a copy of the saved row. If the save is refused, the form stays as it is. */
    fun saveThenCopy() = save(then = AfterSave.COPY)

    fun save(addAnother: Boolean = false) = save(if (addAnother) AfterSave.ADD_ANOTHER else AfterSave.CLOSE)

    /** Saves, then closes, starts a new row in the same account on the same date, or opens a copy. */
    private fun save(then: AfterSave) {
        val current = editing.value ?: return
        when (current.kind) {
            EditorKind.TRANSACTION -> saveTransaction(current, then)
            EditorKind.SCHEDULE -> saveSchedule(current, then)
            EditorKind.REPETITION -> enterRepetition(current)
        }
    }

    private fun refuse() = editing.update { it?.copy(checkOnEveryChange = true, saveRefused = true, saveFailed = false, justSaved = false) }

    private suspend fun <T> attempt(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        // Foreign keys are the likely cause, such as a category removed while editing.
        null
    }

    private fun saveSchedule(current: Editing, then: AfterSave) {
        viewModelScope.launch {
            val accounts = choices.first().accounts.associateBy { it.id }
            val check = checkDraft(current.draft, accounts)
            val rule = checkScheduleDraft(current.schedule ?: return@launch, current.draft.date)
            if (check !is DraftCheck.Ready || rule !is ScheduleDraftCheck.Ready) return@launch refuse()
            val id = if (current.mode == EditorMode.EDIT) ScheduleId(current.scheduleId ?: return@launch) else ScheduleId.NEW
            val schedule = Schedule(id, check.transaction.copy(id = TransactionId.NEW), rule.recurrence, rule.reminderDays)
            when (val result = attempt { schedules.save(schedule) }) {
                null -> editing.update { it?.copy(saveFailed = true, justSaved = false) }
                is ScheduleSaveResult.Refused -> refuse()
                is ScheduleSaveResult.Saved -> if (then == AfterSave.COPY) {
                    val saved = current.copy(baseline = current.draft, scheduleBaseline = current.schedule, scheduleId = result.id.value)
                    editing.value = copyEditing(saved).copy(newRowNumber = current.newRowNumber)
                } else {
                    _finished.value = true
                }
            }
        }
    }

    private fun enterRepetition(current: Editing) {
        val scheduleId = current.scheduleId ?: return
        val occurrence = current.occurrence ?: return
        viewModelScope.launch {
            val accounts = choices.first().accounts.associateBy { it.id }
            val check = checkDraft(current.draft, accounts) as? DraftCheck.Ready ?: return@launch refuse()
            val transaction = check.transaction.copy(id = TransactionId.NEW)
            when (attempt { schedules.enter(ScheduleId(scheduleId), occurrence, transaction) }) {
                null -> editing.update { it?.copy(saveFailed = true, justSaved = false) }
                is ScheduleStepResult.Refused -> refuse()
                ScheduleStepResult.Stale -> editing.update { it?.copy(stale = true) }
                is ScheduleStepResult.Done -> _finished.value = true
            }
        }
    }

    private fun saveTransaction(current: Editing, then: AfterSave) {
        viewModelScope.launch {
            val accounts = choices.first().accounts.associateBy { it.id }
            when (val check = checkDraft(current.draft, accounts)) {
                is DraftCheck.Problems -> editing.update { it?.copy(checkOnEveryChange = true, saveRefused = true, saveFailed = false, justSaved = false) }
                is DraftCheck.Ready -> {
                    val result = try {
                        repository.save(check.transaction)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        // Foreign keys are the likely cause, such as a category removed while editing.
                        null
                    }
                    when {
                        result == null -> editing.update { it?.copy(saveFailed = true, justSaved = false) }
                        result is SaveResult.Refused -> editing.update { it?.copy(checkOnEveryChange = true, saveRefused = true) }
                        then == AfterSave.COPY -> editing.value = copyEditing(current.copy(baseline = current.draft)).copy(newRowNumber = current.newRowNumber)
                        then == AfterSave.ADD_ANOTHER -> {
                            val next = TransactionDraft(date = current.draft.date, accountId = current.draft.accountId)
                            editing.value = Editing(EditorMode.NEW, next, next, justSaved = true, newRowNumber = current.newRowNumber + 1)
                        }
                        else -> _finished.value = true
                    }
                }
            }
        }
    }

    fun delete() {
        val current = editing.value ?: return
        viewModelScope.launch {
            when (current.kind) {
                EditorKind.SCHEDULE -> schedules.delete(ScheduleId(current.scheduleId ?: return@launch))
                EditorKind.TRANSACTION -> repository.deleteTransaction(TransactionId(current.draft.id ?: return@launch))
                EditorKind.REPETITION -> return@launch
            }
            _finished.value = true
        }
    }

    @AssistedFactory
    interface Factory {
        /** [key] is a [TransactionEditorRouteKey], a [ScheduleEditorRouteKey] or an [EnterRepetitionRouteKey]. */
        fun create(key: NavKey): TransactionEditorViewModel
    }

    private enum class AfterSave { CLOSE, ADD_ANOTHER, COPY }

    private companion object {
        const val PAYEE_PAUSE_MILLIS = 400L
    }
}

private fun keysOf(draft: TransactionDraft): Set<Int> = draft.lines.mapTo(mutableSetOf(draft.main.key)) { it.key }

private fun entryOf(draft: TransactionDraft, key: Int): EntryDraft? =
    if (draft.main.key == key) draft.main else draft.lines.firstOrNull { it.key == key }

/** A filled-in category stays marked only while its entry still has it, which a split, or its end, may change. */
private fun stillAuto(editing: Editing, key: Int, auto: AutoCategory): Boolean {
    val entry = entryOf(editing.draft, key) ?: return false
    return entry.categoryId == auto.categoryId && !entry.kind.isTransfer
}

/**
 * Puts [usual] into the entry [key]'s category, if nobody chose it and it is empty or was filled from the same
 * [source]. So a filled category follows the payee or memo that gave it, and goes when they give none.
 */
private fun Editing.fill(key: Int, source: CategorySource, usual: Long?): Editing {
    val entry = entryOf(draft, key) ?: return this
    if (key in chosenCategories || entry.kind.isTransfer) return this
    val own = autoCategories[key]?.takeIf { it.source == source && stillAuto(this, key, it) }
    if (entry.categoryId != null && own == null) return this
    if (entry.categoryId == usual) return this
    return copy(
        draft = updateEntry(draft, key) { it.copy(categoryId = usual) },
        autoCategories = if (usual == null) autoCategories - key else autoCategories + (key to AutoCategory(source, usual)),
    )
}
