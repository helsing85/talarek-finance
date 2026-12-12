package app.helsing85.finance.feature.reports.budgets

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.helsing85.finance.core.model.AccountPicking
import app.helsing85.finance.core.data.BudgetRepository
import app.helsing85.finance.core.data.LedgerRepository
import app.helsing85.finance.core.data.BudgetSaveResult
import app.helsing85.finance.core.data.ReportLabels
import app.helsing85.finance.core.data.ReportRepository
import app.helsing85.finance.core.model.BudgetId
import app.helsing85.finance.core.model.Currency
import app.helsing85.finance.core.model.CurrencyCode
import app.helsing85.finance.core.platform.CurrencySettings
import app.helsing85.finance.core.platform.DisplaySettings
import app.helsing85.finance.feature.reports.accountPickingFlow
import app.helsing85.finance.feature.reports.mainCurrency
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.LocalDate
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@Immutable
data class BudgetEditorUiState(
    /** Null while loading. */
    val draft: BudgetDraft? = null,
    val labels: ReportLabels = ReportLabels(),
    /** Currencies the accounts use, with the budget's own. */
    val currencies: List<Currency> = emptyList(),
    /** What the account filter offers, under their groups when Settings asks to pick them so. */
    val accounts: AccountPicking = AccountPicking(),
    /** Problems show once Save has been pressed. */
    val showProblems: Boolean = false,
    val nameTaken: Boolean = false,
    /** The budget was saved or deleted, so the editor closes. */
    val done: Boolean = false,
    /** The draft differs from what was opened. */
    val changed: Boolean = false,
) {
    val problems: Set<DraftProblem>
        get() = draft?.problems.orEmpty() + if (nameTaken) setOf(DraftProblem.NAME_TAKEN) else emptySet()
}

@HiltViewModel(assistedFactory = BudgetEditorViewModel.Factory::class)
class BudgetEditorViewModel @AssistedInject constructor(
    private val budgets: BudgetRepository,
    private val reports: ReportRepository,
    private val currencySettings: CurrencySettings,
    displaySettings: DisplaySettings,
    ledger: LedgerRepository,
    @Assisted private val budgetId: Long?,
) : ViewModel() {
    private val _state = MutableStateFlow(BudgetEditorUiState())
    val state: StateFlow<BudgetEditorUiState> = _state.asStateFlow()

    private var opened: BudgetDraft? = null

    init {
        viewModelScope.launch {
            val data = reports.load()
            val known = data.catalog.currencies
            val main = mainCurrency(data, currencySettings.chosen.first())
            fun currency(code: CurrencyCode) = known[code] ?: Currency(code, 2)
            val draft = budgetId?.let { budgets.budget(BudgetId(it)) }?.let { BudgetDraft.of(it, currency(it.currency)) }
                ?: BudgetDraft.new(currency(main), LocalDate.now())
            val codes = (data.labels.currencies + draft.currency.code.value).distinct().sorted()
            opened = draft
            _state.update { it.copy(draft = draft, labels = data.labels, currencies = codes.map { code -> currency(CurrencyCode(code)) }) }
        }
        viewModelScope.launch {
            accountPickingFlow(displaySettings, ledger).collect { picking -> _state.update { it.copy(accounts = picking) } }
        }
    }

    fun change(transform: (BudgetDraft) -> BudgetDraft) {
        _state.update { state ->
            val draft = state.draft?.let(transform) ?: return@update state
            state.copy(draft = draft, nameTaken = state.nameTaken && draft.name.trim().equals(state.draft.name.trim(), ignoreCase = true), changed = draft != opened)
        }
    }

    fun save() {
        val state = _state.value
        val budget = state.draft?.toBudget()
        if (budget == null || state.nameTaken) {
            _state.update { it.copy(showProblems = true) }
            return
        }
        viewModelScope.launch {
            when (val result = budgets.save(budget)) {
                is BudgetSaveResult.Saved -> _state.update { it.copy(done = true) }
                is BudgetSaveResult.Refused -> _state.update { it.copy(showProblems = true, nameTaken = true) }
            }
        }
    }

    fun delete() {
        val id = budgetId ?: return
        viewModelScope.launch {
            budgets.delete(BudgetId(id))
            _state.update { it.copy(done = true) }
        }
    }

    @AssistedFactory
    interface Factory {
        fun create(budgetId: Long?): BudgetEditorViewModel
    }
}
