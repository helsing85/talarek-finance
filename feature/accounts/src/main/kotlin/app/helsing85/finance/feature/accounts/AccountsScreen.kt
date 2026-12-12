package app.helsing85.finance.feature.accounts

import app.helsing85.finance.core.designsystem.RoomForAddButton
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedButton
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material.icons.filled.Add
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.helsing85.finance.core.designsystem.ChoiceDialog
import app.helsing85.finance.core.model.AccountPickGroup
import app.helsing85.finance.core.model.AccountPicking
import app.helsing85.finance.core.model.PickAccount
import app.helsing85.finance.core.designsystem.accountChoices
import app.helsing85.finance.core.designsystem.Choice
import androidx.activity.compose.BackHandler
import android.widget.Toast
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.delay
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.launch
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.helsing85.finance.core.designsystem.TalarekIcons
import app.helsing85.finance.core.designsystem.AccountTypeIcon
import app.helsing85.finance.core.designsystem.MoneyText
import app.helsing85.finance.core.designsystem.rowAmountStyle
import app.helsing85.finance.core.designsystem.TalarekTheme

@Composable
fun AccountsRoute(
    onOpenAccount: (Long) -> Unit,
    onImportFolder: () -> Unit,
    onAddAccount: () -> Unit,
    onSearch: () -> Unit,
    onOpenReports: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenSchedules: () -> Unit,
    onOpenBudgets: () -> Unit,
    onAddTransaction: (Long) -> Unit = {},
    onRestoreFile: () -> Unit = {},
    onOpenBackups: () -> Unit = {},
    viewModel: AccountsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val doubleBack by viewModel.doubleBackToExit.collectAsStateWithLifecycle()
    val pickGroups by viewModel.pickGroups.collectAsStateWithLifecycle()
    val backupCount by viewModel.backupCount.collectAsStateWithLifecycle()
    // Again on every return, as the backups page may have changed it.
    LifecycleResumeEffect(Unit) {
        viewModel.countBackups()
        onPauseOrDispose { }
    }
    // The first Back only warns; a second one within 2 seconds goes through to Android and leaves.
    var warned by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val again = stringResource(R.string.accounts_back_again)
    BackHandler(enabled = doubleBack && !warned) {
        warned = true
        Toast.makeText(context, again, Toast.LENGTH_SHORT).show()
    }
    LaunchedEffect(warned) {
        if (warned) {
            delay(2_000)
            warned = false
        }
    }
    AccountsScreen(
        state, onOpenAccount, onImportFolder, onAddAccount, onSearch, onOpenReports, onOpenSettings,
        onOpenSchedules, viewModel::setShowClosed, onOpenBudgets, viewModel::setTab, onAddTransaction, pickGroups,
        backupCount, onRestoreFile, onOpenBackups,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountsScreen(
    state: AccountsUiState,
    onOpenAccount: (Long) -> Unit,
    onImportFolder: () -> Unit,
    onAddAccount: () -> Unit,
    onSearch: () -> Unit,
    onOpenReports: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onOpenSchedules: () -> Unit = {},
    onShowClosed: (Boolean) -> Unit = {},
    onOpenBudgets: () -> Unit = {},
    onTab: (Int) -> Unit = {},
    onAddTransaction: (Long) -> Unit = {},
    /** Headings for choosing the account, with Settings → Pick accounts by group on. */
    pickGroups: List<AccountPickGroup> = emptyList(),
    /** Backups in the app, offered while there are no accounts. */
    backupCount: Int = 0,
    onRestoreFile: () -> Unit = {},
    onOpenBackups: () -> Unit = {},
) {
    var menuOpen by remember { mutableStateOf(false) }
    var choosingAccount by rememberSaveable { mutableStateOf(false) }
    // Open accounts only, once each, as the account list shows them.
    val open = (state as? AccountsUiState.Ready)?.sections.orEmpty().flatMap { it.accounts }.filterNot { it.closed }.distinctBy { it.id }
    Scaffold(
        floatingActionButton = {
            if (open.isNotEmpty()) {
                FloatingActionButton(onClick = { if (open.size == 1) onAddTransaction(open.single().id) else choosingAccount = true }) {
                    Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.accounts_new_transaction))
                }
            }
        },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.accounts_title)) },
                actions = {
                    IconButton(onClick = onOpenReports) {
                        Icon(Icons.Filled.BarChart, contentDescription = stringResource(R.string.accounts_reports))
                    }
                    IconButton(onClick = onSearch) {
                        Icon(Icons.Filled.Search, contentDescription = stringResource(R.string.accounts_search))
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Filled.Settings, contentDescription = stringResource(R.string.accounts_settings))
                    }
                    Box {
                        IconButton(onClick = { menuOpen = true }) {
                            Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.accounts_more))
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            val item = @Composable { label: Int, icon: ImageVector, action: () -> Unit ->
                                DropdownMenuItem(
                                    text = { Text(stringResource(label)) },
                                    leadingIcon = { Icon(icon, contentDescription = null) },
                                    onClick = {
                                        menuOpen = false
                                        action()
                                    },
                                )
                            }
                            item(R.string.account_new, TalarekIcons.Account, onAddAccount)
                            item(R.string.accounts_schedules, TalarekIcons.Schedules, onOpenSchedules)
                            item(R.string.accounts_budgets, TalarekIcons.Budgets, onOpenBudgets)
                            if (state is AccountsUiState.Ready && state.hasClosed) {
                                if (state.showClosed) {
                                    item(R.string.accounts_hide_closed, Icons.Filled.VisibilityOff) { onShowClosed(false) }
                                } else {
                                    item(R.string.accounts_show_closed, Icons.Filled.Visibility) { onShowClosed(true) }
                                }
                            }
                        }
                    }
                },
            )
        },
        bottomBar = {
            if (state is AccountsUiState.Ready) {
                val screen = state.screens.getOrNull(state.tab)
                if (screen == null) TotalsBar(state.total) else TotalsBar(screen.total, all = state.total)
            }
        },
    ) { padding ->
        when (state) {
            AccountsUiState.Loading -> Column(
                Modifier.fillMaxSize().padding(padding),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) { CircularProgressIndicator() }
            AccountsUiState.Empty -> EmptyState(backupCount, onOpenBackups, onRestoreFile, onImportFolder, onAddAccount, Modifier.padding(padding))
            is AccountsUiState.Ready -> if (state.screens.isEmpty()) {
                AccountList(state.sections, onOpenAccount, padding)
            } else {
                TabbedLists(state, onOpenAccount, onTab, padding)
            }
        }
    }
    if (choosingAccount) {
        AccountChoice(open, pickGroups, onPick = { choosingAccount = false; onAddTransaction(it) }, onDismiss = { choosingAccount = false })
    }
}

@Composable
private fun AccountChoice(accounts: List<AccountItem>, groups: List<AccountPickGroup>, onPick: (Long) -> Unit, onDismiss: () -> Unit) {
    // Under their group headings, as every account picker lists them.
    val options = accountChoices(AccountPicking(accounts.map { PickAccount(it.id, it.name, it.currencyCode) }, groups))
    ChoiceDialog(
        title = stringResource(R.string.accounts_choose_account),
        options = options,
        noneLabel = null,
        onPick = { id -> id?.let(onPick) ?: onDismiss() },
        onDismiss = onDismiss,
    )
}

/** A fresh start, or every account removed: each way to bring data in, and a new account. */
@Composable
private fun EmptyState(
    backupCount: Int,
    onOpenBackups: () -> Unit,
    onRestoreFile: () -> Unit,
    onImportFolder: () -> Unit,
    onAddAccount: () -> Unit,
    modifier: Modifier,
) {
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(stringResource(R.string.accounts_empty_title), style = MaterialTheme.typography.headlineSmall)
        Text(
            stringResource(R.string.accounts_empty_body),
            Modifier.padding(bottom = 16.dp),
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyMedium,
        )
        if (backupCount > 0) {
            Button(onClick = onOpenBackups) { Text(stringResource(R.string.accounts_empty_backups, backupCount)) }
        }
        OutlinedButton(onClick = onRestoreFile) { Text(stringResource(R.string.accounts_empty_file)) }
        OutlinedButton(onClick = onImportFolder) { Text(stringResource(R.string.accounts_empty_folder)) }
        TextButton(onClick = onAddAccount) { Text(stringResource(R.string.account_new)) }
    }
}

/** Tabs above pages that can also be swiped; the tab shown is remembered. */
@Composable
private fun TabbedLists(state: AccountsUiState.Ready, onOpenAccount: (Long) -> Unit, onTab: (Int) -> Unit, padding: PaddingValues) {
    val pager = rememberPagerState(initialPage = state.tab) { state.screens.size }
    val scope = rememberCoroutineScope()
    LaunchedEffect(pager) { snapshotFlow { pager.settledPage }.collect(onTab) }
    Column(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding())) {
        PrimaryScrollableTabRow(selectedTabIndex = pager.currentPage, edgePadding = 8.dp) {
            state.screens.forEachIndexed { index, screen ->
                Tab(
                    selected = pager.currentPage == index,
                    onClick = { scope.launch { pager.animateScrollToPage(index) } },
                    text = { Text(screen.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                )
            }
        }
        HorizontalPager(pager, Modifier.weight(1f)) { page ->
            val sections = state.screens[page].sections
            if (sections.isEmpty()) {
                Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                    Text(
                        stringResource(R.string.accounts_screen_empty),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            } else {
                AccountList(sections, onOpenAccount, PaddingValues(bottom = padding.calculateBottomPadding()))
            }
        }
    }
}

@Composable
private fun AccountList(sections: List<AccountSection>, onOpenAccount: (Long) -> Unit, padding: PaddingValues) {
    // Room below the last account, so that the add button never covers its balance, as on an account's own list.
    val layout = LocalLayoutDirection.current
    val listPadding = PaddingValues(
        start = padding.calculateStartPadding(layout),
        top = padding.calculateTopPadding(),
        end = padding.calculateEndPadding(layout),
        bottom = padding.calculateBottomPadding() + RoomForAddButton,
    )
    LazyColumn(Modifier.fillMaxSize(), contentPadding = listPadding) {
        sections.forEach { section ->
            item(key = "header ${section.name}") { SectionHeader(section) }
            items(section.accounts, key = { "${section.name} ${it.id}" }) { account ->
                AccountRow(account, muted = account.closed) { onOpenAccount(account.id) }
            }
            item(key = "divider ${section.name}") { HorizontalDivider() }
        }
    }
}

@Composable
private fun SectionHeader(section: AccountSection) {
    val title = section.name ?: stringResource(R.string.accounts_other_group)
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp)) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        TotalText(section.total, MaterialTheme.typography.titleSmall, colored = false)
    }
}

@Composable
private fun AccountRow(account: AccountItem, muted: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AccountTypeIcon(account.type, Modifier.padding(end = 16.dp).alpha(if (muted) 0.5f else 1f), size = 36.dp, bell = account.reminderDue)
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            Text(
                account.name,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                color = if (muted) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            )
            account.description?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (muted) {
            // A closed account's balance is dimmed with the rest of its row, in grey rather than income or expense.
            CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurfaceVariant) {
                MoneyText(account.balanceMinor, account.currencyCode, account.exponent, style = rowAmountStyle(), colored = false)
            }
        } else {
            MoneyText(account.balanceMinor, account.currencyCode, account.exponent, style = rowAmountStyle())
        }
    }
}

/** The total, or with tabs the tab's total, and under it [all], the total of every account. */
@Composable
private fun TotalsBar(total: Total, all: Total? = null) {
    Surface(tonalElevation = 3.dp) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row {
                Text(stringResource(R.string.accounts_total), Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                TotalText(total, MaterialTheme.typography.bodyLarge, colored = true)
            }
            if (all != null) {
                Row(Modifier.padding(top = 4.dp)) {
                    Text(
                        stringResource(R.string.accounts_total_all),
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TotalText(all, MaterialTheme.typography.bodyMedium, colored = false)
                }
            }
        }
    }
}

/** A total, and under it any currency it leaves out for want of a rate, so a partial sum never passes for a whole one. */
@Composable
private fun TotalText(total: Total, style: TextStyle, colored: Boolean) {
    Column(horizontalAlignment = Alignment.End) {
        MoneyText(total.minor, total.currencyCode, total.exponent, style = style, colored = colored)
        if (total.missing.isNotEmpty()) {
            Text(
                stringResource(R.string.accounts_total_without, total.missing.joinToString(", ")),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

internal val previewState = AccountsUiState.Ready(
    sections = listOf(
        AccountSection(
            "Everyday",
            listOf(
                AccountItem(1, "Checking", "Bank", "PLN", 2, 989300, "City Bank, main account", reminderDue = true),
                AccountItem(2, "Wallet", "Cash", "PLN", 2, -4100),
                AccountItem(8, "Old savings", "Bank", "PLN", 2, 1250, "City Bank", closed = true),
            ),
            Total("PLN", 2, 985200),
        ),
        AccountSection(
            null,
            listOf(
                AccountItem(3, "Holiday money", "Cash", "EUR", 2, 90000),
                AccountItem(4, "Visa", "CCard", "PLN", 2, -120050),
                AccountItem(5, "Index fund", "Invst", "PLN", 2, 1250000),
                AccountItem(6, "Pension", "Retir", "PLN", 2, 3400000),
                AccountItem(7, "Car loan", "Loan", "PLN", 2, -2100000),
            ),
            Total("PLN", 2, 2816950),
        ),
    ),
    total = Total("PLN", 2, 3802150),
    currencies = listOf("EUR", "PLN"),
)

@Preview
@Composable
private fun AccountsPreview() {
    TalarekTheme(dynamicColor = false) { AccountsScreen(previewState, {}, {}, {}, {}) }
}
