package app.helsing85.finance.feature.accounts

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.helsing85.finance.core.model.AccountPickGroup
import app.helsing85.finance.core.data.AccountsOverview
import app.helsing85.finance.core.data.accountPickGroups
import app.helsing85.finance.core.data.DatabaseHolder
import app.helsing85.finance.core.data.LedgerRepository
import app.helsing85.finance.core.database.AccountOverviewRow
import app.helsing85.finance.core.domain.convertedTotal
import app.helsing85.finance.core.domain.defaultCurrency
import app.helsing85.finance.core.model.Currency
import app.helsing85.finance.core.model.CurrencyCode
import app.helsing85.finance.core.platform.CurrencySettings
import app.helsing85.finance.core.platform.DisplaySettings
import app.helsing85.finance.core.platform.MainScreen
import app.helsing85.finance.core.platform.TalarekFiles
import app.helsing85.finance.core.data.ScheduleRepository
import app.helsing85.finance.core.domain.schedule.dueReminders
import kotlinx.coroutines.flow.map
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.LocalDate
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@HiltViewModel
class AccountsViewModel @Inject constructor(
    repository: LedgerRepository,
    schedules: ScheduleRepository,
    holder: DatabaseHolder,
    private val currencySettings: CurrencySettings,
    private val displaySettings: DisplaySettings,
    private val files: TalarekFiles,
) : ViewModel() {
    init {
        viewModelScope.launch { holder.ensureOpen() }
    }

    // The accounts that schedules with a started reminder are entered from, as the daily notification counts them.
    private val reminderAccounts = schedules.schedules().map { list ->
        dueReminders(list, LocalDate.now(), schedules.weekStart).map { it.first.template.accountId.value }.toSet()
    }

    val state: StateFlow<AccountsUiState> = combine(
        combine(repository.overview(LocalDate.now()), reminderAccounts, ::Pair),
        currencySettings.chosen,
        displaySettings.showClosed,
        displaySettings.mainScreens,
        displaySettings.mainScreenTab,
    ) { (overview, reminders), chosen, showClosed, screens, tab ->
        toUiState(overview, chosen, LocalDate.now(), showClosed, screens, tab, reminders)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AccountsUiState.Loading)

    /** The account choice's headings for a new transaction, as the editor's picker has them; empty for a plain list. */
    val pickGroups: StateFlow<List<AccountPickGroup>> = combine(displaySettings.accountsByGroup, repository.overview(LocalDate.now())) { byGroup, overview ->
        if (byGroup) accountPickGroups(overview.accounts.filterNot { it.closed }, overview.groups, overview.members) else emptyList()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Whether Back on this list must be pressed twice to leave. */
    val doubleBackToExit: StateFlow<Boolean> = displaySettings.doubleBackToExit
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    private val backups = MutableStateFlow(0)

    /** How many backups the app holds, such as one Android brought back, for the screen without accounts. */
    val backupCount: StateFlow<Int> = backups.asStateFlow()

    fun countBackups() {
        viewModelScope.launch { backups.value = withContext(Dispatchers.IO) { files.backupCount() } }
    }

    fun setTab(index: Int) {
        viewModelScope.launch { displaySettings.setMainScreenTab(index) }
    }

    fun setShowClosed(show: Boolean) {
        viewModelScope.launch { displaySettings.setShowClosed(show) }
    }
}

/** Every total is in the default currency, at today's rates; see [convertedTotal]. */
internal fun toUiState(
    overview: AccountsOverview,
    chosen: CurrencyCode?,
    today: LocalDate,
    showClosed: Boolean = true,
    mainScreens: List<MainScreen> = emptyList(),
    tab: Int = 0,
    reminderAccounts: Set<Long> = emptySet(),
): AccountsUiState {
    if (overview.accounts.isEmpty()) return AccountsUiState.Empty
    val used = overview.accounts.map { CurrencyCode(it.currencyCode) }
    val code = defaultCurrency(chosen, used)!!
    val target = overview.currencies[code] ?: Currency(code, overview.accounts.first { it.currencyCode == code.value }.exponent)
    fun total(accounts: List<AccountOverviewRow>): Total {
        val balances = accounts.map { (overview.currencies[CurrencyCode(it.currencyCode)] ?: Currency(CurrencyCode(it.currencyCode), it.exponent)) to it.balanceMinor }
        val sum = convertedTotal(balances, target, overview.rates, today)
        return Total(code.value, target.exponent, sum.minor, sum.missing.map { it.value })
    }

    val open = overview.accounts.filterNot { it.closed }
    val hasClosed = open.size < overview.accounts.size
    // Closed accounts stay in their groups, in their order, dimmed; they never count in a total.
    val shown = if (showClosed) overview.accounts else open
    val byId = shown.associateBy { it.id }
    val membersByGroup = overview.members.groupBy({ it.groupId }, { it.accountId })
    val grouped = mutableSetOf<Long>()
    fun openTotal(accounts: List<AccountOverviewRow>) = total(accounts.filterNot { it.closed })

    val sections = mutableListOf<AccountSection>()
    overview.groups.forEach { group ->
        val accounts = membersByGroup[group.id].orEmpty().mapNotNull(byId::get).sortedWith(compareBy({ it.position }, { it.name }))
        if (accounts.isNotEmpty()) {
            sections += section(group.name, accounts, openTotal(accounts), reminderAccounts)
            grouped += accounts.map { it.id }
        }
    }
    val ungrouped = shown.filterNot { it.id in grouped }
    if (ungrouped.isNotEmpty()) sections += section(null, ungrouped, openTotal(ungrouped), reminderAccounts)
    // Tabs: each shows its own groups; the first also every account and group on no tab, so nothing can disappear.
    val screens = if (mainScreens.size < 2) emptyList() else {
        val known = overview.groups.map { it.id }.toSet()
        val placed = mainScreens.flatMap { it.groupIds }.filter { it in known }.toSet()
        val groupsOf = overview.members.groupBy({ it.accountId }, { it.groupId })
        mainScreens.mapIndexed { index, screen ->
            val wanted = screen.groupIds.toSet()
            fun onScreen(accountId: Long): Boolean {
                val groups = groupsOf[accountId].orEmpty().filter { it in known }
                return groups.any { it in wanted } || (index == 0 && groups.none { it in placed })
            }
            val onTab = sections.filter { section ->
                if (section.name == null) index == 0
                else overview.groups.firstOrNull { it.name == section.name }?.id.let { id -> id in wanted || (index == 0 && id !in placed) }
            }
            AccountScreen(screen.name, onTab, total(open.filter { onScreen(it.id) }))
        }
    }
    // An account may be in several groups, or none, so the overall total comes from the accounts, not the sections.
    return AccountsUiState.Ready(
        sections, total(open), used.map { it.value }.distinct().sorted(), showClosed, hasClosed,
        screens, tab.coerceIn(0, (screens.size - 1).coerceAtLeast(0)),
    )
}

private fun section(name: String?, accounts: List<AccountOverviewRow>, total: Total, reminderAccounts: Set<Long>) = AccountSection(
    name = name,
    accounts = accounts.map {
        AccountItem(it.id, it.name, it.type, it.currencyCode, it.exponent, it.balanceMinor, it.description?.takeIf(String::isNotBlank), it.closed,
            reminderDue = !it.closed && it.id in reminderAccounts)
    },
    total = total,
)
