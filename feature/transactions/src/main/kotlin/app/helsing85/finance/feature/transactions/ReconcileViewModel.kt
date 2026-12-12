package app.helsing85.finance.feature.transactions

import androidx.compose.runtime.getValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.helsing85.finance.core.data.LedgerKey
import app.helsing85.finance.core.data.LedgerRepository
import app.helsing85.finance.core.data.StatusChange
import app.helsing85.finance.core.domain.ReconcileAction
import app.helsing85.finance.core.domain.ReconcileLine
import app.helsing85.finance.core.domain.initiallyTicked
import app.helsing85.finance.core.domain.linesToReconcile
import app.helsing85.finance.core.domain.reconcileChanges
import app.helsing85.finance.core.domain.tickedTotal
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.LocalDate
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel(assistedFactory = ReconcileViewModel.Factory::class)
class ReconcileViewModel @AssistedInject constructor(
    private val repository: LedgerRepository,
    @Assisted private val accountId: Long,
) : ViewModel() {
    private val upTo = MutableStateFlow(LocalDate.now())
    /** Null until the lines are known; then the cleared ones, as in the old app. */
    private val ticked = MutableStateFlow<Set<LedgerKey>?>(null)
    private val _done = MutableStateFlow(false)
    val done: StateFlow<Boolean> = _done.asStateFlow()

    private val lines = repository.ledger(accountId)

    val state: StateFlow<ReconcileUiState?> = combine(
        repository.overview(LocalDate.now()), lines, upTo, ticked,
    ) { overview, ledger, upTo, ticked ->
        val account = overview.accounts.firstOrNull { it.id == accountId } ?: return@combine null
        val all = ledger.map { ReconcileLine(LedgerKey(it.txnId, it.isIncoming, it.transferId), it.date, it.amountMinor, it.status) }
        val chosen = ticked ?: initiallyTicked(linesToReconcile(all, LocalDate.MAX)).also { this.ticked.value = it }
        val open = linesToReconcile(all, upTo)
        val byKey = ledger.associateBy { LedgerKey(it.txnId, it.isIncoming, it.transferId) }
        ReconcileUiState(
            account.name,
            account.currencyCode,
            account.exponent,
            upTo,
            open.map { line ->
                val row = byKey.getValue(line.key)
                ReconcileRow(line.key, line.date, row.payee ?: row.otherAccountName ?: row.categoryName, line.amountMinor, line.status, line.key in chosen)
            },
            tickedTotal(open, chosen),
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun setUpTo(date: LocalDate) {
        upTo.value = date
    }

    fun tick(key: LedgerKey) {
        ticked.value = ticked.value.orEmpty().let { if (key in it) it - key else it + key }
    }

    /** Applies [action] to the lines shown, in one write, and closes. */
    fun apply(action: ReconcileAction) {
        val current = state.value ?: return
        val lines = current.rows.map { row -> ReconcileLine(row.key, row.date, row.amountMinor, row.status) }
        val changes = reconcileChanges(lines, ticked.value.orEmpty(), action)
        viewModelScope.launch {
            repository.setStatuses(changes.map { (key, status) -> StatusChange(key, status) })
            _done.value = true
        }
    }

    @AssistedFactory
    interface Factory {
        fun create(accountId: Long): ReconcileViewModel
    }
}
