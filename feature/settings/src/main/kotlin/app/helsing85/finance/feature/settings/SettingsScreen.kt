package app.helsing85.finance.feature.settings

import java.time.format.FormatStyle
import java.time.format.DateTimeFormatter
import java.time.LocalTime
import app.helsing85.finance.core.platform.Reminders
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TextButton
import androidx.compose.material3.AlertDialog
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Tab
import androidx.compose.material.icons.filled.Screenshot
import androidx.compose.material.icons.filled.Timer
import android.content.Context
import android.content.ContextWrapper
import androidx.fragment.app.FragmentActivity
import app.helsing85.finance.core.platform.AppLock
import app.helsing85.finance.core.domain.security.Autolock
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.compose.ui.platform.LocalContext
import android.provider.Settings
import android.content.Intent
import android.content.ActivityNotFoundException
import android.app.admin.DevicePolicyManager
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.ImportExport
import androidx.compose.material.icons.filled.Update
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.helsing85.finance.core.data.RateDownloadMode
import app.helsing85.finance.core.designsystem.ChoiceSheet
import app.helsing85.finance.core.designsystem.currencyName
import app.helsing85.finance.core.designsystem.NumberSheet
import app.helsing85.finance.core.designsystem.TalarekIcons
import app.helsing85.finance.core.platform.ScheduleSettings
import app.helsing85.finance.core.platform.ThemeChoice
import app.helsing85.finance.core.platform.AppLanguage
import app.helsing85.finance.core.platform.LanguageChoice
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.automirrored.filled.ExitToApp

class SettingsActions(
    val onBack: () -> Unit = {},
    val onTheme: (ThemeChoice) -> Unit = {},
    val onCurrency: (String) -> Unit = {},
    val onOpenRates: () -> Unit = {},
    val onOpenDataTools: () -> Unit = {},
    val onOpenAbout: () -> Unit = {},
    val onOpenGroups: () -> Unit = {},
    val onOpenCategories: () -> Unit = {},
    val onOpenProjects: () -> Unit = {},
    val onOpenPayees: () -> Unit = {},
    val onScheduleDaysAhead: (Int) -> Unit = {},
    val onReminders: (Boolean) -> Unit = {},
    val onReminderTime: (LocalTime) -> Unit = {},
    val onOpenNotificationSettings: () -> Unit = {},
    /** Asks for the fingerprint or screen lock before turning the lock on or off. */
    val onLock: (Boolean) -> Unit = {},
    val onAutolock: (Autolock) -> Unit = {},
    val onSecureWindow: (Boolean) -> Unit = {},
    val onOpenMainScreens: () -> Unit = {},
    val onOpenSftp: () -> Unit = {},
    val onLanguage: (LanguageChoice) -> Unit = {},
    val onDoubleBack: (Boolean) -> Unit = {},
    val onAccountsByGroup: (Boolean) -> Unit = {},
    val onOpenMemos: () -> Unit = {},
    val onOpenAccounts: () -> Unit = {},
    val onOpenFiles: () -> Unit = {},
)

@Composable
fun SettingsRoute(
    onBack: () -> Unit,
    onOpenRates: () -> Unit,
    onOpenDataTools: () -> Unit,
    onOpenAbout: () -> Unit,
    onOpenGroups: () -> Unit,
    onOpenCategories: () -> Unit,
    onOpenProjects: () -> Unit,
    onOpenPayees: () -> Unit,
    onOpenMainScreens: () -> Unit = {},
    onOpenSftp: () -> Unit = {},
    onOpenMemos: () -> Unit = {},
    onOpenAccounts: () -> Unit = {},
    onOpenFiles: () -> Unit = {},
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val stored by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    // Read from Android, which keeps it from 13 on; choosing one recreates the screen, so it is read again then.
    val language = remember { AppLanguage.current(context) }
    val state = stored.copy(language = language)
    var noScreenLock by remember { mutableStateOf(false) }
    // Sent to Android's settings to set a screen lock: coming back with one, turning the lock on carries on.
    var settingScreenLock by rememberSaveable { mutableStateOf(false) }
    val lockTitle = stringResource(R.string.settings_lock_prompt)
    // Checked again on coming back, as the user may have changed it in Android's settings meanwhile.
    var allowed by remember { mutableStateOf(Reminders.canNotify(context)) }
    LifecycleResumeEffect(Unit) {
        allowed = Reminders.canNotify(context)
        if (settingScreenLock) {
            settingScreenLock = false
            val activity = context.findActivity()
            if (activity != null && AppLock.canLock(context)) AppLock.ask(activity, lockTitle) { viewModel.setLockOn(true) }
        }
        onPauseOrDispose { }
    }
    SettingsScreen(
        state,
        SettingsActions(
            onBack, viewModel::setTheme, viewModel::setCurrency,
            onOpenRates, onOpenDataTools, onOpenAbout, onOpenGroups, onOpenCategories, onOpenProjects, onOpenPayees,
            viewModel::setScheduleDaysAhead,
            viewModel::setReminders,
            viewModel::setReminderTime,
            onOpenNotificationSettings = {
                context.startActivity(
                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
                )
            },
            onLock = { on ->
                val activity = context.findActivity()
                when {
                    activity == null -> Unit
                    on && !AppLock.canLock(context) -> noScreenLock = true
                    else -> AppLock.ask(activity, lockTitle) { viewModel.setLockOn(on) }
                }
            },
            onAutolock = viewModel::setAutolock,
            onSecureWindow = viewModel::setSecureWindow,
            onOpenMainScreens = onOpenMainScreens,
            onOpenSftp = onOpenSftp,
            onLanguage = { choice -> context.findActivity()?.let { AppLanguage.set(it, choice) } },
            onDoubleBack = viewModel::setDoubleBackToExit,
            onAccountsByGroup = viewModel::setAccountsByGroup,
            onOpenMemos = onOpenMemos,
            onOpenAccounts = onOpenAccounts,
            onOpenFiles = onOpenFiles,
        ),
        notificationsAllowed = allowed,
    )
    if (noScreenLock) {
        AlertDialog(
            onDismissRequest = { noScreenLock = false },
            text = { Text(stringResource(R.string.settings_lock_needs_screen_lock)) },
            confirmButton = {
                TextButton({
                    noScreenLock = false
                    settingScreenLock = openScreenLockSettings(context)
                }) { Text(stringResource(R.string.settings_lock_set_screen_lock)) }
            },
            dismissButton = { TextButton({ noScreenLock = false }) { Text(stringResource(R.string.settings_cancel)) } },
        )
    }
}

/**
 * Opens Android's choice of a screen lock, or else its security settings, or else its settings; false if none opens.
 */
private fun openScreenLockSettings(context: Context): Boolean =
    listOf(DevicePolicyManager.ACTION_SET_NEW_PASSWORD, Settings.ACTION_SECURITY_SETTINGS, Settings.ACTION_SETTINGS).any { action ->
        try {
            context.startActivity(Intent(action))
            true
        } catch (_: ActivityNotFoundException) {
            false
        }
    }

/** Every option in one place, in sections; each row shows its current value and changes it in a dialog or a switch. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(state: SettingsUiState, actions: SettingsActions, notificationsAllowed: Boolean = true) {
    var dialog by rememberSaveable { mutableStateOf<String?>(null) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_title)) },
                navigationIcon = {
                    IconButton(onClick = actions.onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.settings_back))
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())) {
            Section(stringResource(R.string.settings_display))
            Item(Icons.Filled.Language, stringResource(R.string.settings_language), languageName(state.language)) { dialog = LANGUAGE }
            Item(Icons.Filled.DarkMode, stringResource(R.string.settings_theme), themeName(state.theme)) { dialog = THEME }
            Link(Icons.Filled.Tab, stringResource(R.string.settings_main_screens), actions.onOpenMainScreens, stringResource(R.string.settings_main_screens_hint))
            Toggle(Icons.AutoMirrored.Filled.ExitToApp, stringResource(R.string.settings_double_back), stringResource(R.string.settings_double_back_hint), state.doubleBackToExit, actions.onDoubleBack)
            Toggle(TalarekIcons.AccountGroup, stringResource(R.string.settings_accounts_by_group), stringResource(R.string.settings_accounts_by_group_hint), state.accountsByGroup, actions.onAccountsByGroup)

            Section(stringResource(R.string.settings_money))
            Item(
                TalarekIcons.Currency,
                stringResource(R.string.settings_default_currency),
                state.currency ?: stringResource(R.string.settings_no_accounts),
                hint = stringResource(R.string.settings_default_currency_hint),
                enabled = state.currencies.isNotEmpty(),
            ) { dialog = CURRENCY }
            // Only what is set; the rates screen is the one place to change it, with the list it applies to.
            Item(
                TalarekIcons.ExchangeRates,
                stringResource(R.string.settings_rates),
                stringResource(
                    R.string.settings_rates_summary,
                    rateModeName(state.rates.mode),
                    stringResource(if (state.rates.automatic) R.string.settings_rates_daily else R.string.settings_rates_on_request),
                ),
                opensScreen = true,
                onClick = actions.onOpenRates,
            )

            Section(stringResource(R.string.settings_lists))
            Link(TalarekIcons.Account, stringResource(R.string.settings_accounts), actions.onOpenAccounts, stringResource(R.string.settings_accounts_hint))
            Link(TalarekIcons.AccountGroup, stringResource(R.string.settings_groups), actions.onOpenGroups, stringResource(R.string.settings_groups_hint))
            Link(TalarekIcons.Category, stringResource(R.string.settings_categories), actions.onOpenCategories)
            Link(TalarekIcons.Project, stringResource(R.string.settings_projects), actions.onOpenProjects)
            Link(TalarekIcons.Payee, stringResource(R.string.settings_payees), actions.onOpenPayees, stringResource(R.string.settings_payees_hint))
            Link(TalarekIcons.Memo, stringResource(R.string.settings_memos), actions.onOpenMemos, stringResource(R.string.settings_memos_hint))

            Section(stringResource(R.string.settings_schedules))
            // Any number of days, set in a sheet with − and + or typed, rather than a few to choose from.
            Item(
                TalarekIcons.Schedules,
                stringResource(R.string.settings_days_ahead),
                // What it means is in the sheet, not repeated here.
                if (state.scheduleDaysAhead == 0) {
                    stringResource(R.string.settings_days_ahead_today)
                } else {
                    pluralStringResource(R.plurals.settings_days_ahead_value, state.scheduleDaysAhead, state.scheduleDaysAhead)
                },
            ) { dialog = DAYS_AHEAD }
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_reminders)) },
                supportingContent = { Text(stringResource(R.string.settings_reminders_hint)) },
                leadingContent = { Icon(Icons.Filled.Notifications, contentDescription = null) },
                trailingContent = { Switch(checked = state.reminders.on, onCheckedChange = null) },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                modifier = Modifier.toggleable(value = state.reminders.on, role = Role.Switch, onValueChange = actions.onReminders),
            )
            if (state.reminders.on) {
                Item(
                    Icons.Filled.Schedule,
                    stringResource(R.string.settings_reminder_time),
                    state.reminders.time.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)),
                ) { dialog = REMINDER_TIME }
                if (!notificationsAllowed) {
                    ListItem(
                        headlineContent = { Text(stringResource(R.string.settings_notifications_blocked), color = MaterialTheme.colorScheme.error) },
                        supportingContent = { Text(stringResource(R.string.settings_notifications_blocked_hint)) },
                        leadingContent = { Icon(Icons.Filled.NotificationsOff, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
                        trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        modifier = Modifier.clickable(onClick = actions.onOpenNotificationSettings),
                    )
                }
            }

            Section(stringResource(R.string.settings_security))
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_lock)) },
                supportingContent = { Text(stringResource(R.string.settings_lock_hint)) },
                leadingContent = { Icon(Icons.Filled.Lock, contentDescription = null) },
                trailingContent = { Switch(checked = state.lock.on, onCheckedChange = null) },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                modifier = Modifier.toggleable(value = state.lock.on, role = Role.Switch, onValueChange = actions.onLock),
            )
            if (state.lock.on) {
                Item(Icons.Filled.Timer, stringResource(R.string.settings_autolock), autolockName(state.lock.autolock)) { dialog = AUTOLOCK }
            }
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_secure_window)) },
                supportingContent = { Text(stringResource(R.string.settings_secure_window_hint)) },
                leadingContent = { Icon(Icons.Filled.Screenshot, contentDescription = null) },
                trailingContent = { Switch(checked = state.lock.secureWindow, onCheckedChange = null) },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                modifier = Modifier.toggleable(value = state.lock.secureWindow, role = Role.Switch, onValueChange = actions.onSecureWindow),
            )

            Section(stringResource(R.string.settings_data))
            Link(Icons.Filled.ImportExport, stringResource(R.string.settings_files), actions.onOpenFiles, stringResource(R.string.settings_files_hint))
            Link(Icons.Filled.Storage, stringResource(R.string.settings_data_tools), actions.onOpenDataTools, stringResource(R.string.settings_data_tools_hint))
            Link(TalarekIcons.Sftp, stringResource(R.string.settings_sftp), actions.onOpenSftp, stringResource(R.string.settings_sftp_hint))

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Link(Icons.Filled.Info, stringResource(R.string.settings_about), actions.onOpenAbout)
        }
    }

    when (dialog) {
        LANGUAGE -> Pick(stringResource(R.string.settings_language), LanguageChoice.entries, state.language, { languageName(it) }, actions.onLanguage) { dialog = null }
        THEME -> Pick(stringResource(R.string.settings_theme), ThemeChoice.entries, state.theme, { themeName(it) }, actions.onTheme) { dialog = null }
        CURRENCY -> Pick(stringResource(R.string.settings_default_currency), state.currencies, state.currency, { it }, actions.onCurrency, hint = { currencyName(it) }) { dialog = null }
        DAYS_AHEAD -> NumberSheet(
            stringResource(R.string.settings_days_ahead),
            state.scheduleDaysAhead,
            0..ScheduleSettings.MAX_DAYS_AHEAD,
            pluralStringResource(R.plurals.settings_days_unit, state.scheduleDaysAhead),
            actions.onScheduleDaysAhead,
            onDismiss = { dialog = null },
            hint = stringResource(R.string.settings_days_ahead_hint),
        )
        REMINDER_TIME -> TimeDialog(state.reminders.time, actions.onReminderTime) { dialog = null }
        AUTOLOCK -> Pick(stringResource(R.string.settings_autolock), Autolock.CHOICES, state.lock.autolock, { autolockName(it) }, actions.onAutolock) { dialog = null }
    }
}

private const val DAYS_AHEAD = "days ahead"
private const val THEME = "theme"
private const val LANGUAGE = "language"
private const val AUTOLOCK = "autolock"
private const val CURRENCY = "currency"
private const val REMINDER_TIME = "reminder time"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimeDialog(time: LocalTime, onPick: (LocalTime) -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val picker = rememberTimePickerState(time.hour, time.minute, is24Hour = android.text.format.DateFormat.is24HourFormat(context))
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.settings_reminder_time)) },
        text = { TimePicker(picker) },
        confirmButton = {
            TextButton(onClick = {
                onClose()
                onPick(LocalTime.of(picker.hour, picker.minute))
            }) { Text(stringResource(R.string.settings_ok)) }
        },
        dismissButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.settings_cancel)) } },
    )
}

@Composable
private fun Section(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 4.dp),
    )
}

@Composable
private fun Item(
    icon: ImageVector,
    label: String,
    value: String,
    hint: String? = null,
    enabled: Boolean = true,
    /** Marks a row that opens a screen of its own, as [Link] does, rather than a choice. */
    opensScreen: Boolean = false,
    onClick: () -> Unit,
) {
    ListItem(
        headlineContent = { Text(label) },
        supportingContent = {
            Column {
                Text(value, color = MaterialTheme.colorScheme.primary)
                if (hint != null) Text(hint, style = MaterialTheme.typography.bodySmall)
            }
        },
        leadingContent = { Icon(icon, contentDescription = null) },
        trailingContent = if (opensScreen) {
            { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) }
        } else {
            null
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable(enabled = enabled, onClick = onClick),
    )
}

@Composable
private fun Link(icon: ImageVector, label: String, onClick: () -> Unit, hint: String? = null) {
    ListItem(
        headlineContent = { Text(label) },
        supportingContent = hint?.let { { Text(it) } },
        leadingContent = { Icon(icon, contentDescription = null) },
        trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable(onClick = onClick),
    )
}

/** A short choice as a sheet with radio buttons, the current one marked; a tap picks and closes. */
@Composable
private fun <T> Pick(
    title: String,
    options: List<T>,
    selected: T?,
    name: @Composable (T) -> String,
    onPick: (T) -> Unit,
    hint: @Composable (T) -> String? = { null },
    onClose: () -> Unit,
) = ChoiceSheet(title, options, selected, name, onPick, onClose, hint)

@Composable
private fun autolockName(autolock: Autolock): String = when (autolock.minutes) {
    Autolock.AT_ONCE -> stringResource(R.string.settings_autolock_at_once)
    Autolock.ONLY_AT_START -> stringResource(R.string.settings_autolock_at_start)
    else -> pluralStringResource(R.plurals.settings_autolock_minutes, autolock.minutes, autolock.minutes)
}

private tailrec fun Context.findActivity(): FragmentActivity? = when (this) {
    is FragmentActivity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
private fun Toggle(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, hint: String, on: Boolean, onChange: (Boolean) -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(hint) },
        leadingContent = { Icon(icon, contentDescription = null) },
        trailingContent = { Switch(checked = on, onCheckedChange = null) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.toggleable(value = on, role = Role.Switch, onValueChange = onChange),
    )
}

/** Each language is named in itself, so it can be found whatever the current one is. */
@Composable
private fun languageName(choice: LanguageChoice): String = when (choice) {
    LanguageChoice.SYSTEM -> stringResource(R.string.settings_language_system)
    LanguageChoice.ENGLISH -> "English"
    LanguageChoice.POLISH -> "Polski"
}

@Composable
internal fun themeName(choice: ThemeChoice): String = stringResource(
    when (choice) {
        ThemeChoice.SYSTEM -> R.string.settings_theme_system
        ThemeChoice.LIGHT -> R.string.settings_theme_light
        ThemeChoice.DARK -> R.string.settings_theme_dark
    },
)

@Composable
private fun rateModeName(mode: RateDownloadMode): String = stringResource(
    when (mode) {
        RateDownloadMode.LATEST -> R.string.settings_rates_latest_short
        RateDownloadMode.MONTH_END -> R.string.settings_rates_month_end_short
    },
)
