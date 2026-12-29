package app.helsing85.finance

import androidx.compose.animation.core.tween
import androidx.compose.animation.togetherWith
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideInHorizontally
import kotlinx.coroutines.flow.first
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.biometric.BiometricPrompt
import kotlinx.coroutines.flow.MutableStateFlow
import app.helsing85.finance.core.platform.ScheduleSettings
import app.helsing85.finance.core.platform.Reminders
import android.content.Context
import android.content.Intent
import app.helsing85.finance.core.platform.AppLanguage
import android.os.Bundle
import androidx.fragment.app.FragmentActivity
import android.os.SystemClock
import android.view.WindowManager
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import app.helsing85.finance.core.platform.AppLock
import app.helsing85.finance.core.platform.LockSettings
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import app.helsing85.finance.core.designsystem.TalarekTheme
import app.helsing85.finance.core.platform.DisplaySettings
import app.helsing85.finance.core.platform.ThemeChoice
import app.helsing85.finance.feature.settings.SettingsRoute
import app.helsing85.finance.feature.settings.SettingsRouteKey
import app.helsing85.finance.feature.settings.MainScreensRoute
import app.helsing85.finance.feature.settings.MainScreensRouteKey
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.helsing85.finance.core.platform.AutomaticRates
import app.helsing85.finance.feature.about.AboutRoute
import app.helsing85.finance.feature.about.AboutRouteKey
import app.helsing85.finance.feature.accounts.AccountEditorRoute
import app.helsing85.finance.feature.accounts.AccountEditorRouteKey
import app.helsing85.finance.feature.accounts.AccountsRoute
import app.helsing85.finance.feature.accounts.AccountsRouteKey
import app.helsing85.finance.feature.accounts.CatalogRoute
import app.helsing85.finance.feature.accounts.CatalogKind
import app.helsing85.finance.feature.accounts.CatalogRouteKey
import app.helsing85.finance.feature.accounts.ManageAccountsRoute
import app.helsing85.finance.feature.accounts.ManageAccountsRouteKey
import app.helsing85.finance.feature.accounts.MemosRoute
import app.helsing85.finance.feature.accounts.MemosRouteKey
import app.helsing85.finance.feature.accounts.PayeesRoute
import app.helsing85.finance.feature.accounts.PayeesRouteKey
import app.helsing85.finance.feature.accounts.RatesRoute
import app.helsing85.finance.feature.accounts.RatesRouteKey
import app.helsing85.finance.feature.datatools.BackupsRoute
import app.helsing85.finance.feature.datatools.BackupsRouteKey
import app.helsing85.finance.feature.datatools.DataToolsRoute
import app.helsing85.finance.feature.datatools.DataToolsRouteKey
import app.helsing85.finance.feature.datatools.DataToolsStart
import app.helsing85.finance.feature.datatools.FilesRoute
import app.helsing85.finance.feature.datatools.FilesRouteKey
import app.helsing85.finance.feature.datatools.SftpRoute
import app.helsing85.finance.feature.datatools.SftpRouteKey
import app.helsing85.finance.core.platform.SftpUploads
import app.helsing85.finance.feature.reports.ReportRoute
import app.helsing85.finance.feature.reports.ReportRouteKey
import app.helsing85.finance.feature.reports.ReportSpec
import app.helsing85.finance.core.domain.report.ReportType
import app.helsing85.finance.feature.reports.ReportsRouteKey
import app.helsing85.finance.feature.reports.ReportsRoute
import app.helsing85.finance.feature.transactions.SearchRoute
import app.helsing85.finance.feature.transactions.ReconcileRoute
import app.helsing85.finance.feature.transactions.ReconcileRouteKey
import app.helsing85.finance.feature.transactions.SearchFilter
import app.helsing85.finance.feature.transactions.SearchRouteKey
import app.helsing85.finance.feature.transactions.TransactionEditorRoute
import app.helsing85.finance.feature.transactions.TransactionEditorRouteKey
import app.helsing85.finance.feature.transactions.ScheduleEditorRouteKey
import app.helsing85.finance.feature.transactions.EnterRepetitionRouteKey
import app.helsing85.finance.feature.schedules.SchedulesRoute
import app.helsing85.finance.feature.reports.budgets.BudgetEditorRoute
import app.helsing85.finance.feature.reports.budgets.BudgetEditorRouteKey
import app.helsing85.finance.feature.reports.budgets.BudgetsRoute
import app.helsing85.finance.feature.reports.budgets.BudgetsRouteKey
import app.helsing85.finance.feature.schedules.SchedulesRouteKey
import app.helsing85.finance.feature.transactions.TransactionsRoute
import app.helsing85.finance.feature.transactions.TransactionsRouteKey
import app.helsing85.finance.core.data.LedgerRepository
import app.helsing85.finance.feature.widgets.WidgetLinks
import app.helsing85.finance.feature.widgets.WidgetRefresh
import app.helsing85.finance.feature.widgets.WidgetRequest
import dagger.hilt.android.AndroidEntryPoint
import java.time.LocalDate
import javax.inject.Inject
import kotlinx.coroutines.launch

@AndroidEntryPoint
class MainActivity : FragmentActivity() {
    @Inject lateinit var automaticRates: AutomaticRates
    @Inject lateinit var displaySettings: DisplaySettings
    @Inject lateinit var scheduleSettings: ScheduleSettings
    @Inject lateinit var appLock: AppLock
    @Inject lateinit var lockSettings: LockSettings
    @Inject lateinit var ledger: LedgerRepository
    @Inject lateinit var schedules: app.helsing85.finance.core.data.ScheduleRepository
    @Inject lateinit var reports: app.helsing85.finance.core.data.ReportRepository
    @Inject lateinit var searchIndex: app.helsing85.finance.feature.transactions.SearchIndex

    /** Raised by a reminder's tap, here or in [onNewIntent], and lowered once the schedules list is open. */
    private val openSchedules = MutableStateFlow(false)

    /** Raised by a failed upload's notification, like [openSchedules]. */
    private val openSftp = MutableStateFlow(false)

    /** Raised by a widget's tap, like [openSchedules]. */
    private val widgetRequest = MutableStateFlow<WidgetRequest?>(null)

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLanguage.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null && intent?.getBooleanExtra(Reminders.OPEN_SCHEDULES, false) == true) openSchedules.value = true
        if (savedInstanceState == null) widgetRequest.value = WidgetLinks.request(intent)
        if (savedInstanceState == null && intent?.getBooleanExtra(SftpUploads.OPEN_SFTP, false) == true) openSftp.value = true
        Reminders.createChannel(this)
        // The next reminder follows the current settings; this also starts them after an update or a restart.
        lifecycleScope.launch { Reminders.reschedule(applicationContext, scheduleSettings) }
        // Each time the app comes to the front; it downloads only on the first start of a day, if turned on.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) { automaticRates.runIfDue(LocalDate.now()) }
        }
        // Search's rows are slow to read on a phone, so they are read in the background soon after the start, once the
        // first screen is drawn, and the first search finds them ready.
        lifecycleScope.launch {
            kotlinx.coroutines.delay(3_000)
            searchIndex.warm()
            // What every account's list waits for besides its own lines, so that an account opens at once.
            launch { schedules.schedules().first() }
            launch { ledger.categories().first() }
            // Budgets and reports count from every entry, read once and shared.
            launch { reports.data().first() }
        }
        // Data changes only while the app is on screen, so that is when the widgets follow it.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) { WidgetRefresh.whileShown(applicationContext, ledger) }
        }
        // Secure window: out of screenshots, recordings and the recent apps' picture, while the setting is on.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.CREATED) {
                lockSettings.preferences.collect { preferences ->
                    if (preferences.secureWindow) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                    else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
            }
        }
        setContent {
            val theme by displaySettings.theme.collectAsStateWithLifecycle(ThemeChoice.SYSTEM)
            val dark = when (theme) {
                ThemeChoice.SYSTEM -> isSystemInDarkTheme()
                ThemeChoice.LIGHT -> false
                ThemeChoice.DARK -> true
            }
            TalarekTheme(darkTheme = dark) {
                val locked by appLock.locked.collectAsStateWithLifecycle()
                // The screens stay composed under the lock, so unlocking returns to the same place.
                Box(Modifier.fillMaxSize()) {
                    Box(if (locked == false) Modifier.fillMaxSize() else Modifier.fillMaxSize().clearAndSetSemantics {}) {
                        TalarekNavigation(openSchedules, widgetRequest, openSftp)
                    }
                    when (locked) {
                        null -> BlankScreen()
                        true -> {
                            // Each time the app is fully in front: asked earlier, Android may show nothing, and the lock
                            // screen may have stayed up while the app was away, so asking only when it appears is not enough.
                            LaunchedEffect(resumes.intValue) {
                                if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) && !askedThisVisit) askToUnlock()
                            }
                            LockScreen(onUnlock = ::askToUnlock, onBack = { moveTaskToBack(true) })
                        }
                        false -> Unit
                    }
                }
            }
        }
    }

    /** Counts the times the app came fully to the front, so that the lock screen can ask again each time. */
    private val resumes = mutableIntStateOf(0)

    /** A prompt is open; another would only stack on it. */
    private var prompting = false

    /** The prompt came up since the app was last brought to the front, so a cancel is not answered by a new prompt. */
    private var askedThisVisit = false

    /** The app went to the background with the prompt open, which Android then closes, at times only once the app is back. */
    private var leftWhilePrompting = false

    private fun askToUnlock() {
        if (prompting) return
        prompting = true
        askedThisVisit = true
        leftWhilePrompting = false
        AppLock.ask(
            this,
            getString(R.string.lock_prompt),
            onError = { code ->
                prompting = false
                if (leftWhilePrompting) {
                    // Closed by leaving: ask again now if the app is already back, or else when it comes back.
                    askedThisVisit = false
                    resumes.intValue++
                } else if (code == BiometricPrompt.ERROR_CANCELED) {
                    // Closed by Android, not by a cancel: ask again on the next visit.
                    askedThisVisit = false
                }
                leftWhilePrompting = false
            },
        ) {
            prompting = false
            leftWhilePrompting = false
            appLock.unlock()
        }
    }

    override fun onStart() {
        super.onStart()
        lifecycleScope.launch { appLock.onReturn(SystemClock.elapsedRealtime()) }
    }

    override fun onResume() {
        super.onResume()
        resumes.intValue++
    }

    override fun onStop() {
        super.onStop()
        // Turning the phone is not leaving.
        if (!isChangingConfigurations) appLock.onLeave(SystemClock.elapsedRealtime())
        if (prompting) leftWhilePrompting = true else askedThisVisit = false
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra(Reminders.OPEN_SCHEDULES, false)) openSchedules.value = true
        WidgetLinks.request(intent)?.let { widgetRequest.value = it }
        if (intent.getBooleanExtra(SftpUploads.OPEN_SFTP, false)) openSftp.value = true
    }
}

@Composable
private fun TalarekNavigation(
    openSchedules: MutableStateFlow<Boolean>,
    widgetRequest: MutableStateFlow<WidgetRequest?>,
    openSftp: MutableStateFlow<Boolean>,
) {
    val backStack = rememberNavBackStack(AccountsRouteKey)
    val schedulesWanted by openSchedules.collectAsStateWithLifecycle()
    LaunchedEffect(schedulesWanted) {
        if (schedulesWanted) {
            if (backStack.lastOrNull() != SchedulesRouteKey) backStack.add(SchedulesRouteKey)
            openSchedules.value = false
        }
    }
    val sftpWanted by openSftp.collectAsStateWithLifecycle()
    LaunchedEffect(sftpWanted) {
        if (sftpWanted) {
            if (backStack.lastOrNull() != SftpRouteKey) backStack.add(SftpRouteKey)
            openSftp.value = false
        }
    }
    val fromWidget by widgetRequest.collectAsStateWithLifecycle()
    LaunchedEffect(fromWidget) {
        val key = when (val request = fromWidget) {
            is WidgetRequest.NewTransaction -> TransactionEditorRouteKey(request.accountId)
            is WidgetRequest.OpenAccount -> TransactionsRouteKey(request.accountId)
            null -> return@LaunchedEffect
        }
        // The same widget again, with its transaction still open, returns to it.
        if (backStack.lastOrNull() != key) backStack.add(key)
        widgetRequest.value = null
    }
    NavDisplay(
        backStack = backStack,
        onBack = { backStack.removeLastOrNull() },
        entryDecorators = listOf(
            rememberSaveableStateHolderNavEntryDecorator(),
            rememberViewModelStoreNavEntryDecorator(),
        ),
        // Short slides instead of the library's slow cross-fades: forward from the right, back to the right, and the
        // back swipe follows the finger the same way (the user found back slow on Android 17, 2026-11-20).
        transitionSpec = {
            slideInHorizontally(tween(SCREEN_SLIDE_MILLIS)) { it } togetherWith slideOutHorizontally(tween(SCREEN_SLIDE_MILLIS)) { -it / 4 }
        },
        popTransitionSpec = {
            slideInHorizontally(tween(SCREEN_SLIDE_MILLIS)) { -it / 4 } togetherWith slideOutHorizontally(tween(SCREEN_SLIDE_MILLIS)) { it }
        },
        predictivePopTransitionSpec = {
            slideInHorizontally(tween(SCREEN_SLIDE_MILLIS)) { -it / 4 } togetherWith slideOutHorizontally(tween(SCREEN_SLIDE_MILLIS)) { it }
        },
        entryProvider = entryProvider {
            entry<AccountsRouteKey> {
                AccountsRoute(
                    onOpenAccount = { backStack.add(TransactionsRouteKey(it)) },
                    onImportFolder = { backStack.add(DataToolsRouteKey(DataToolsStart.PICK_LEGACY_FOLDER)) },
                    onRestoreFile = { backStack.add(DataToolsRouteKey(DataToolsStart.PICK_FILE)) },
                    onOpenBackups = { backStack.add(BackupsRouteKey) },
                    onAddAccount = { backStack.add(AccountEditorRouteKey()) },
                    onSearch = { backStack.add(SearchRouteKey()) },
                    onOpenReports = { backStack.add(ReportsRouteKey) },
                    onOpenSettings = { backStack.add(SettingsRouteKey) },
                    onOpenSchedules = { backStack.add(SchedulesRouteKey) },
                    onOpenBudgets = { backStack.add(BudgetsRouteKey) },
                    onAddTransaction = { backStack.add(TransactionEditorRouteKey(it)) },
                )
            }
            entry<TransactionsRouteKey> { key ->
                TransactionsRoute(
                    key.accountId,
                    onBack = { backStack.removeLastOrNull() },
                    onOpen = { backStack.add(TransactionEditorRouteKey(key.accountId, it)) },
                    onCopy = { backStack.add(TransactionEditorRouteKey(key.accountId, it, copy = true)) },
                    onAdd = { backStack.add(TransactionEditorRouteKey(key.accountId)) },
                    onEditAccount = { backStack.add(AccountEditorRouteKey(key.accountId)) },
                    onSearch = { backStack.add(SearchRouteKey(key.accountId)) },
                    onEnterRepetition = { id, occurrence -> backStack.add(EnterRepetitionRouteKey(id, occurrence.repetition, occurrence.date.toString())) },
                    onEditSchedule = { backStack.add(ScheduleEditorRouteKey(key.accountId, it)) },
                    onReconcile = { backStack.add(ReconcileRouteKey(key.accountId)) },
                    onCashFlow = { currency ->
                        val cashFlow = ReportType.CASH_FLOW
                        backStack.add(ReportRouteKey(ReportSpec(cashFlow.code, cashFlow.defaultPeriod.code, currency = currency, accounts = listOf(key.accountId))))
                    },
                )
            }
            entry<TransactionEditorRouteKey> { key ->
                TransactionEditorRoute(
                    key,
                    onClose = { backStack.removeLastOrNull() },
                    onMakeSchedule = { accountId, id -> backStack.add(ScheduleEditorRouteKey(accountId, fromTransactionId = id)) },
                )
            }
            entry<ReconcileRouteKey> { key ->
                ReconcileRoute(
                    key,
                    onClose = { backStack.removeLastOrNull() },
                    onOpen = { accountId, txnId -> backStack.add(TransactionEditorRouteKey(accountId, txnId)) },
                )
            }
            entry<ScheduleEditorRouteKey> { key ->
                TransactionEditorRoute(key, onClose = { backStack.removeLastOrNull() })
            }
            entry<EnterRepetitionRouteKey> { key ->
                TransactionEditorRoute(key, onClose = { backStack.removeLastOrNull() })
            }
            entry<SchedulesRouteKey> {
                SchedulesRoute(
                    onBack = { backStack.removeLastOrNull() },
                    onAdd = { backStack.add(ScheduleEditorRouteKey(it)) },
                    onEdit = { id, accountId -> backStack.add(ScheduleEditorRouteKey(accountId, id)) },
                    onCopy = { id, accountId -> backStack.add(ScheduleEditorRouteKey(accountId, id, copy = true)) },
                    onEnter = { id, next -> backStack.add(EnterRepetitionRouteKey(id, next.repetition, next.date.toString())) },
                )
            }
            entry<BudgetsRouteKey> {
                BudgetsRoute(
                    onBack = { backStack.removeLastOrNull() },
                    onAdd = { backStack.add(BudgetEditorRouteKey()) },
                    onEdit = { backStack.add(BudgetEditorRouteKey(it)) },
                    onOpenReport = { backStack.add(ReportRouteKey(it)) },
                )
            }
            entry<BudgetEditorRouteKey> { key ->
                BudgetEditorRoute(key, onClose = { backStack.removeLastOrNull() })
            }
            entry<SearchRouteKey> { key ->
                SearchRoute(
                    key,
                    onBack = { backStack.removeLastOrNull() },
                    onOpen = { accountId, txnId -> backStack.add(TransactionEditorRouteKey(accountId, txnId)) },
                )
            }
            entry<AccountEditorRouteKey> { key ->
                AccountEditorRoute(
                    key,
                    onClose = { backStack.removeLastOrNull() },
                    // The account's own screen is gone too, so go all the way back to the list.
                    onDeleted = { while (backStack.size > 1) backStack.removeLastOrNull() },
                )
            }
            entry<ManageAccountsRouteKey> {
                ManageAccountsRoute(
                    onBack = { backStack.removeLastOrNull() },
                    onEdit = { id -> backStack.add(AccountEditorRouteKey(id)) },
                )
            }
            entry<CatalogRouteKey> { key ->
                CatalogRoute(key.kind, onBack = { backStack.removeLastOrNull() })
            }
            entry<PayeesRouteKey> {
                PayeesRoute(
                    onBack = { backStack.removeLastOrNull() },
                    onShow = { payee -> backStack.add(SearchRouteKey(filter = SearchFilter(payee = payee))) },
                )
            }
            entry<MemosRouteKey> {
                MemosRoute(
                    onBack = { backStack.removeLastOrNull() },
                    onShow = { memo -> backStack.add(SearchRouteKey(filter = SearchFilter(memo = memo.name, categoryId = memo.categoryId))) },
                )
            }
            entry<RatesRouteKey> {
                RatesRoute(onBack = { backStack.removeLastOrNull() })
            }
            entry<SettingsRouteKey> {
                SettingsRoute(
                    onBack = { backStack.removeLastOrNull() },
                    onOpenRates = { backStack.add(RatesRouteKey) },
                    onOpenDataTools = { backStack.add(DataToolsRouteKey()) },
                    onOpenAbout = { backStack.add(AboutRouteKey) },
                    onOpenGroups = { backStack.add(CatalogRouteKey(CatalogKind.GROUPS)) },
                    onOpenCategories = { backStack.add(CatalogRouteKey(CatalogKind.CATEGORIES)) },
                    onOpenProjects = { backStack.add(CatalogRouteKey(CatalogKind.PROJECTS)) },
                    onOpenPayees = { backStack.add(PayeesRouteKey) },
                    onOpenMainScreens = { backStack.add(MainScreensRouteKey) },
                    onOpenSftp = { backStack.add(SftpRouteKey) },
                    onOpenMemos = { backStack.add(MemosRouteKey) },
                    onOpenAccounts = { backStack.add(ManageAccountsRouteKey) },
                    onOpenFiles = { backStack.add(FilesRouteKey) },
                )
            }
            entry<MainScreensRouteKey> {
                MainScreensRoute(onBack = { backStack.removeLastOrNull() })
            }
            entry<AboutRouteKey> {
                AboutRoute(onBack = { backStack.removeLastOrNull() })
            }
            entry<ReportsRouteKey> {
                ReportsRoute(
                    onBack = { backStack.removeLastOrNull() },
                    onOpen = { backStack.add(ReportRouteKey(it)) },
                    onOpenEditing = { backStack.add(ReportRouteKey(it, editFirst = true)) },
                )
            }
            entry<ReportRouteKey> { key ->
                ReportRoute(
                    key,
                    onBack = { backStack.removeLastOrNull() },
                    onOpenReport = { backStack.add(ReportRouteKey(it)) },
                    onOpenTransaction = { accountId, txnId -> backStack.add(TransactionEditorRouteKey(accountId, txnId)) },
                )
            }
            entry<DataToolsRouteKey> { key ->
                DataToolsRoute(
                    start = key.start,
                    onBack = { backStack.removeLastOrNull() },
                    onOpenBackups = { backStack.add(BackupsRouteKey) },
                )
            }
            entry<BackupsRouteKey> {
                BackupsRoute(onBack = { backStack.removeLastOrNull() })
            }
            entry<SftpRouteKey> {
                SftpRoute(onBack = { backStack.removeLastOrNull() })
            }
            entry<FilesRouteKey> {
                FilesRoute(onBack = { backStack.removeLastOrNull() })
            }
        },
    )
}

/** How long a screen takes to slide in or out. */
private const val SCREEN_SLIDE_MILLIS = 250
