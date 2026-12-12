package app.helsing85.finance.feature.widgets

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Button
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.fragment.app.FragmentActivity
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewModelScope
import app.helsing85.finance.core.data.DatabaseHolder
import app.helsing85.finance.core.data.LedgerRepository
import app.helsing85.finance.core.data.picking
import app.helsing85.finance.core.designsystem.TalarekTheme
import app.helsing85.finance.core.platform.AppLanguage
import app.helsing85.finance.core.platform.AppLock
import app.helsing85.finance.core.platform.DisplaySettings
import app.helsing85.finance.core.platform.LockSettings
import app.helsing85.finance.core.platform.ThemeChoice
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.LocalDate
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Where a widget is set up, when it is placed and when the launcher offers to change it. Account names are private,
 * so it asks to unlock first when the lock is on, and follows the secure window setting.
 */
abstract class WidgetSetupActivity : FragmentActivity() {
    @Inject lateinit var displaySettings: DisplaySettings
    @Inject lateinit var lockSettings: LockSettings

    protected var appWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID
        private set

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLanguage.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // Leaving without saving must not place the widget.
        setResult(RESULT_CANCELED)
        appWidgetId = intent?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
            ?: AppWidgetManager.INVALID_APPWIDGET_ID
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }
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
                var unlocked by remember { mutableStateOf<Boolean?>(null) }
                val ask = { AppLock.ask(this, getString(R.string.widget_unlock_prompt)) { unlocked = true } }
                LaunchedEffect(Unit) {
                    val on = lockSettings.preferences.first().on && AppLock.canLock(this@WidgetSetupActivity)
                    unlocked = !on
                    if (on) ask()
                }
                when (unlocked) {
                    true -> Content()
                    false -> Surface(Modifier.fillMaxSize()) {
                        Box(contentAlignment = Alignment.Center) {
                            Button(onClick = ask) { Text(stringResource(R.string.widget_unlock)) }
                        }
                    }
                    null -> Surface(Modifier.fillMaxSize()) {}
                }
            }
        }
    }

    @Composable
    protected abstract fun Content()

    protected fun placed() {
        setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId))
        finish()
    }
}

@AndroidEntryPoint
class BalanceWidgetSetupActivity : WidgetSetupActivity() {
    @Composable
    override fun Content() {
        val model: BalanceSetupViewModel = hiltViewModel()
        val state by model.state.collectAsStateWithLifecycle()
        val scope = rememberCoroutineScope()
        state?.let {
            BalanceSetupScreen(
                it,
                onToggle = model::toggle,
                onSave = { scope.launch { model.save(); placed() } },
                onCancel = ::finish,
            )
        }
    }
}

@AndroidEntryPoint
class QuickAddWidgetSetupActivity : WidgetSetupActivity() {
    @Composable
    override fun Content() {
        val model: QuickAddSetupViewModel = hiltViewModel()
        val state by model.state.collectAsStateWithLifecycle()
        val scope = rememberCoroutineScope()
        state?.let {
            QuickAddSetupScreen(
                it,
                onAccount = model::chooseAccount,
                onColor = model::chooseColor,
                onShowName = model::showName,
                onSave = { scope.launch { model.save(); placed() } },
                onCancel = ::finish,
            )
        }
    }
}

private fun SavedStateHandle.appWidgetId(): Int =
    get<Int>(AppWidgetManager.EXTRA_APPWIDGET_ID) ?: AppWidgetManager.INVALID_APPWIDGET_ID

@HiltViewModel
class BalanceSetupViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    repository: LedgerRepository,
    displaySettings: DisplaySettings,
    holder: DatabaseHolder,
    handle: SavedStateHandle,
) : ViewModel() {
    private val appWidgetId = handle.appWidgetId()
    private val chosen = MutableStateFlow<Set<Long>?>(null)
    private var isNew = true

    init {
        viewModelScope.launch {
            holder.ensureOpen()
            val saved = WidgetStore.balance(context, appWidgetId).accountIds
            isNew = saved.isEmpty()
            if (chosen.value == null) chosen.value = saved
        }
    }

    val state: StateFlow<BalanceSetupState?> = combine(
        repository.overview(LocalDate.now()),
        displaySettings.accountsByGroup,
        chosen.filterNotNull(),
    ) { overview, byGroup, chosen ->
        // Closed accounts only while chosen, so a widget set up earlier can still let go of one.
        val shown = overview.accounts.filter { !it.closed || it.id in chosen }
        BalanceSetupState(overview.picking(byGroup, shown), chosen.filter { id -> shown.any { it.id == id } }.toSet(), isNew)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun toggle(accountId: Long) {
        chosen.value = chosen.value.orEmpty().let { if (accountId in it) it - accountId else it + accountId }
    }

    suspend fun save() {
        WidgetStore.save(context, appWidgetId, BalanceSetup(state.value?.chosen.orEmpty()))
    }
}

@HiltViewModel
class QuickAddSetupViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    repository: LedgerRepository,
    displaySettings: DisplaySettings,
    holder: DatabaseHolder,
    handle: SavedStateHandle,
) : ViewModel() {
    private val appWidgetId = handle.appWidgetId()
    private val setup = MutableStateFlow<QuickAddSetup?>(null)
    private var isNew = true

    init {
        viewModelScope.launch {
            holder.ensureOpen()
            val saved = WidgetStore.quickAdd(context, appWidgetId)
            isNew = saved.accountId == null
            if (setup.value == null) setup.value = saved
        }
    }

    val state: StateFlow<QuickAddSetupState?> = combine(
        repository.overview(LocalDate.now()),
        displaySettings.accountsByGroup,
        setup.filterNotNull(),
    ) { overview, byGroup, setup ->
        val accounts = overview.accounts
        val open = accounts.filterNot { it.closed }
        val accountId = setup.accountId?.takeIf { id -> accounts.any { it.id == id } } ?: open.firstOrNull()?.id
        val shown = open + accounts.filter { it.closed && it.id == accountId }
        QuickAddSetupState(
            overview.picking(byGroup, shown),
            accountId,
            setup.color ?: accountId?.let { defaultWidgetColor(accounts, it) } ?: WIDGET_PALETTE.first(),
            setup.showName,
            isNew,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun chooseAccount(accountId: Long) {
        setup.value = setup.value?.copy(accountId = accountId)
    }

    /** A chosen color stays when the account changes; until then the color follows the account. */
    fun chooseColor(color: Int) {
        setup.value = setup.value?.copy(color = color)
    }

    fun showName(show: Boolean) {
        setup.value = setup.value?.copy(showName = show)
    }

    suspend fun save() {
        val state = state.value ?: return
        WidgetStore.save(context, appWidgetId, QuickAddSetup(state.accountId, state.color, state.showName))
    }
}
