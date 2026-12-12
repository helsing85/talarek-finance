package app.helsing85.finance.feature.settings

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.helsing85.finance.core.data.LedgerRepository
import app.helsing85.finance.core.data.RateDownloadMode
import app.helsing85.finance.core.domain.defaultCurrency
import app.helsing85.finance.core.model.CurrencyCode
import app.helsing85.finance.core.platform.CurrencySettings
import app.helsing85.finance.core.platform.DisplaySettings
import app.helsing85.finance.core.platform.RatePreferences
import app.helsing85.finance.core.platform.RateSettings
import app.helsing85.finance.core.platform.ScheduleSettings
import app.helsing85.finance.core.platform.AppLock
import app.helsing85.finance.core.platform.LockPreferences
import app.helsing85.finance.core.platform.LanguageChoice
import app.helsing85.finance.core.platform.LockSettings
import app.helsing85.finance.core.domain.security.Autolock
import app.helsing85.finance.core.platform.ThemeChoice
import app.helsing85.finance.core.rates.RateSources
import dagger.hilt.android.lifecycle.HiltViewModel
import android.content.Context
import app.helsing85.finance.core.platform.ReminderSettings
import app.helsing85.finance.core.platform.Reminders
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.LocalDate
import java.time.LocalTime
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@Immutable
data class SettingsUiState(
    val theme: ThemeChoice = ThemeChoice.SYSTEM,
    /** The currency totals are in now, which is the one chosen or the one most accounts use. */
    val currency: String? = null,
    /** Every currency an account uses. */
    val currencies: List<String> = emptyList(),
    val rates: RatePreferences = RatePreferences(),
    val rateSources: String = "",
    /** How many days ahead an account's list shows scheduled transactions; 0 for none. */
    val scheduleDaysAhead: Int = ScheduleSettings.DEFAULT_DAYS_AHEAD,
    val reminders: ReminderSettings = ReminderSettings(),
    val lock: LockPreferences = LockPreferences(),
    val language: LanguageChoice = LanguageChoice.SYSTEM,
    val doubleBackToExit: Boolean = false,
    val accountsByGroup: Boolean = false,
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    ledger: LedgerRepository,
    private val display: DisplaySettings,
    private val currency: CurrencySettings,
    private val rateSettings: RateSettings,
    private val scheduleSettings: ScheduleSettings,
    private val lockSettings: LockSettings,
    private val appLock: AppLock,
    sources: RateSources,
    @ApplicationContext private val context: Context,
) : ViewModel() {
    private val sourceNames = sources.sources.joinToString(", ") { it.name }

    val state: StateFlow<SettingsUiState> = combine(
        combine(display.theme, display.doubleBackToExit, display.accountsByGroup, ::Triple),
        currency.chosen,
        ledger.overview(LocalDate.now()),
        rateSettings.preferences,
        combine(scheduleSettings.daysAhead, scheduleSettings.reminders, lockSettings.preferences, ::Triple),
    ) { (theme, doubleBack, byGroup), chosen, overview, rates, (daysAhead, reminders, lock) ->
        val used = overview.accounts.map { CurrencyCode(it.currencyCode) }
        SettingsUiState(
            theme, defaultCurrency(chosen, used)?.value, used.map { it.value }.distinct().sorted(), rates, sourceNames, daysAhead, reminders, lock,
            doubleBackToExit = doubleBack, accountsByGroup = byGroup,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsUiState(rateSources = sourceNames))

    fun setTheme(choice: ThemeChoice) {
        viewModelScope.launch { display.setTheme(choice) }
    }

    fun setDoubleBackToExit(on: Boolean) {
        viewModelScope.launch { display.setDoubleBackToExit(on) }
    }

    fun setAccountsByGroup(on: Boolean) {
        viewModelScope.launch { display.setAccountsByGroup(on) }
    }

    fun setCurrency(code: String) {
        viewModelScope.launch { currency.choose(CurrencyCode(code)) }
    }


    fun setScheduleDaysAhead(days: Int) {
        viewModelScope.launch { scheduleSettings.setDaysAhead(days) }
    }

    fun setReminders(on: Boolean) {
        viewModelScope.launch {
            scheduleSettings.setReminders(on)
            Reminders.reschedule(context, scheduleSettings)
        }
    }

    fun setReminderTime(time: LocalTime) {
        viewModelScope.launch {
            scheduleSettings.setReminderTime(time)
            Reminders.reschedule(context, scheduleSettings)
        }
    }

    /** Called after the fingerprint or screen lock was given, so that only its owner can change the lock. */
    fun setLockOn(on: Boolean) {
        viewModelScope.launch {
            lockSettings.setOn(on)
            appLock.unlock()
        }
    }

    fun setAutolock(autolock: Autolock) {
        viewModelScope.launch { lockSettings.setAutolock(autolock) }
    }

    fun setSecureWindow(on: Boolean) {
        viewModelScope.launch { lockSettings.setSecureWindow(on) }
    }

}
