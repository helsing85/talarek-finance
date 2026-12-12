package app.helsing85.finance.feature.accounts

import kotlinx.coroutines.flow.first
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.helsing85.finance.core.data.AccountInput
import app.helsing85.finance.core.data.CatalogRepository
import app.helsing85.finance.core.data.CatalogResult
import app.helsing85.finance.core.data.knownCurrencies
import app.helsing85.finance.core.model.Currency
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.LocalDate
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@HiltViewModel(assistedFactory = AccountEditorViewModel.Factory::class)
class AccountEditorViewModel @AssistedInject constructor(
    private val catalog: CatalogRepository,
    private val currencySettings: app.helsing85.finance.core.platform.CurrencySettings,
    private val displaySettings: app.helsing85.finance.core.platform.DisplaySettings,
    @Assisted private val key: AccountEditorRouteKey,
) : ViewModel() {
    private val _state = MutableStateFlow<AccountEditorState>(AccountEditorState.Loading)
    val state: StateFlow<AccountEditorState> = _state.asStateFlow()

    private val _finished = MutableStateFlow<AccountEditorResult?>(null)
    val finished: StateFlow<AccountEditorResult?> = _finished.asStateFlow()

    private val currencies = knownCurrencies()

    init {
        viewModelScope.launch { load() }
    }

    private suspend fun load() {
        val groups = catalog.groups()
        val id = key.accountId
        if (id == null) {
            val draft = AccountDraft(
                // The default currency from Settings, as in the old app; without one, the most used, then the phone's.
                currencyCode = currencySettings.chosen.first()?.value ?: catalog.usualCurrency() ?: localCurrency(),
                positionText = catalog.nextAccountPosition().toString(),
            )
            _state.value = AccountEditorState.Ready(draft, draft, groups, currencyLocked = false, usedCurrencies = catalog.usedCurrencies())
            return
        }
        val details = catalog.accountDetails(id)
        if (details == null) {
            _finished.value = AccountEditorResult.CLOSED
            return
        }
        val account = details.account
        val draft = AccountDraft(
            id = account.id,
            name = account.name,
            type = account.type,
            currencyCode = account.currencyCode,
            description = account.description.orEmpty(),
            closed = account.closed,
            positionText = account.position.toString(),
            groupIds = details.groupIds,
        )
        _state.value = AccountEditorState.Ready(draft, draft, groups, currencyLocked = details.hasRows, usedCurrencies = catalog.usedCurrencies())
    }

    private fun localCurrency(): String =
        runCatching { java.util.Currency.getInstance(Locale.getDefault()).currencyCode }.getOrNull()
            ?.takeIf { code -> currencies.any { it.code.value == code } }
            ?: currencies.first().code.value

    fun change(transform: (AccountDraft) -> AccountDraft) {
        _state.update { state ->
            (state as? AccountEditorState.Ready)?.copy(draft = transform(state.draft), problem = null, saveFailed = false) ?: state
        }
    }

    fun save() {
        val ready = _state.value as? AccountEditorState.Ready ?: return
        val draft = ready.draft
        // An imported account may use a code the platform does not list, and then it keeps what it has.
        val currency = currencies.firstOrNull { it.code.value == draft.currencyCode }
        val position = draft.positionText.trim().ifEmpty { "0" }.toIntOrNull()
        val opening = if (currency == null || draft.id != null) 0L else parseOpening(draft.openingText, currency)
        if (currency == null || position == null || opening == null) {
            _state.update {
                (it as AccountEditorState.Ready).copy(positionBad = position == null, openingBad = opening == null, saveFailed = currency == null)
            }
            return
        }
        viewModelScope.launch {
            val input = AccountInput(
                id = draft.id,
                name = draft.name,
                type = draft.type,
                currency = currency,
                description = draft.description,
                closed = draft.closed,
                position = position,
                groupIds = draft.groupIds,
                openingMinor = opening,
                openingDate = LocalDate.now(),
            )
            report(AccountEditorResult.CLOSED) { catalog.saveAccount(input) }
        }
    }

    fun delete() {
        val id = (_state.value as? AccountEditorState.Ready)?.draft?.id ?: return
        viewModelScope.launch {
            report(AccountEditorResult.DELETED) {
                catalog.deleteAccount(id).also { if (it is CatalogResult.Done) displaySettings.forgetAccountFilter(id) }
            }
        }
    }

    private suspend fun report(whenDone: AccountEditorResult, action: suspend () -> CatalogResult) {
        val result = try {
            action()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        when (result) {
            is CatalogResult.Done -> _finished.value = whenDone
            is CatalogResult.Refused -> _state.update {
                (it as AccountEditorState.Ready).copy(problem = result.problem, positionBad = false, openingBad = false, saveFailed = false)
            }
            null -> _state.update { (it as AccountEditorState.Ready).copy(saveFailed = true) }
        }
    }

    @AssistedFactory
    interface Factory {
        fun create(key: AccountEditorRouteKey): AccountEditorViewModel
    }
}
