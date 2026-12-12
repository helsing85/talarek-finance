package app.helsing85.finance.feature.datatools

import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.material3.Switch
import androidx.compose.ui.res.pluralStringResource
import app.helsing85.finance.core.platform.BackupSettings
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.helsing85.finance.core.designsystem.TalarekTheme
import app.helsing85.finance.core.designsystem.NumberStepper
import app.helsing85.finance.core.designsystem.ChoiceSheet
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.FlowRow

internal fun storageFolder(path: String): Uri =
    DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:$path")

/** Asks for a folder, starting in [start]. It does not by itself allow writing: only reading is ever used for the old app's. */
private class PickFolder(private val start: String) : ActivityResultContract<Unit, Uri?>() {
    override fun createIntent(context: android.content.Context, input: Unit): Intent =
        Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).putExtra(DocumentsContract.EXTRA_INITIAL_URI, storageFolder(start))

    override fun parseResult(resultCode: Int, intent: Intent?): Uri? = intent?.data
}

private object PickFile : ActivityResultContract<Unit, Uri?>() {
    override fun createIntent(context: android.content.Context, input: Unit): Intent =
        Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("*/*")
            .putExtra(DocumentsContract.EXTRA_INITIAL_URI, storageFolder("Cash Droid/Backups"))

    override fun parseResult(resultCode: Int, intent: Intent?): Uri? = intent?.data
}

@Composable
fun DataToolsRoute(
    onBack: () -> Unit,
    onOpenBackups: () -> Unit = {},
    start: DataToolsStart = DataToolsStart.NOTHING,
    viewModel: DataToolsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = androidx.compose.ui.platform.LocalContext.current
    val androidBackupSettings = remember { androidBackupSettingsIntent(context) }
    // The backup files page may have deleted some.
    LifecycleResumeEffect(Unit) {
        viewModel.refresh()
        onPauseOrDispose { }
    }
    ApplyRestoredLanguage(state.applyLanguage, viewModel::languageApplied)
    val legacyFolder = rememberLauncherForActivityResult(remember { PickFolder("Cash Droid") }) { it?.let(viewModel::onLegacyFolderPicked) }
    val file = rememberLauncherForActivityResult(PickFile) { it?.let(viewModel::onFilePicked) }
    val mirrorFolder = rememberLauncherForActivityResult(remember { PickFolder("Documents") }) { it?.let(viewModel::onMirrorFolderPicked) }
    // Once only: not again when the picker closes or the screen turns.
    var started by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (started) return@LaunchedEffect
        started = true
        when (start) {
            DataToolsStart.NOTHING -> Unit
            DataToolsStart.PICK_FILE -> file.launch(Unit)
            DataToolsStart.PICK_LEGACY_FOLDER -> legacyFolder.launch(Unit)
        }
    }
    DataToolsScreen(
        state = state,
        actions = DataToolsActions(
            onBack = onBack,
            onDismissMessage = viewModel::dismissMessage,
            onPickLegacyFolder = { legacyFolder.launch(Unit) },
            onPickFile = { file.launch(Unit) },
            onBackUpNow = viewModel::onBackUpNow,
            onRestore = viewModel::onRestoreItem,
            onPickMirrorFolder = { mirrorFolder.launch(Unit) },
            onStopMirroring = viewModel::onStopMirroring,
            onAskNewPassword = viewModel::onAskNewPassword,
            onEncryptionOff = viewModel::onEncryptionOff,
            onAutoBackup = viewModel::setAutoBackup,
            onAutoBackupEvery = viewModel::setAutoBackupEvery,
            onCloudBackup = viewModel::setCloudBackup,
            onKeepBackups = viewModel::setKeepBackups,
            onOpenBackups = onOpenBackups,
            onAndroidBackupSettings = androidBackupSettings?.let { intent -> { context.startActivity(intent) } },
            onConfirm = viewModel::onConfirm,
            onCancelConfirm = viewModel::onCancelConfirm,
            onRestoreSettings = viewModel::onRestoreSettings,
            onFilePassword = viewModel::onFilePassword,
            onCancelFilePassword = viewModel::onCancelFilePassword,
            onNewPassword = viewModel::onNewPassword,
            onCancelNewPassword = viewModel::onCancelNewPassword,
        ),
    )
}

class DataToolsActions(
    val onBack: () -> Unit = {},
    val onDismissMessage: () -> Unit = {},
    val onPickLegacyFolder: () -> Unit = {},
    val onPickFile: () -> Unit = {},
    val onBackUpNow: () -> Unit = {},
    val onRestore: (BackupItem) -> Unit = {},
    val onPickMirrorFolder: () -> Unit = {},
    val onStopMirroring: () -> Unit = {},
    val onAskNewPassword: () -> Unit = {},
    val onEncryptionOff: () -> Unit = {},
    val onConfirm: () -> Unit = {},
    val onCancelConfirm: () -> Unit = {},
    val onFilePassword: (CharArray) -> Unit = {},
    val onCancelFilePassword: () -> Unit = {},
    val onNewPassword: (CharArray) -> Unit = {},
    val onCancelNewPassword: () -> Unit = {},
    val onAutoBackup: (Boolean) -> Unit = {},
    val onAutoBackupEvery: (Int) -> Unit = {},
    val onCloudBackup: (Boolean) -> Unit = {},
    val onKeepBackups: (Int) -> Unit = {},
    val onOpenBackups: () -> Unit = {},
    /** Null when this phone has no backup settings Talarek can open. */
    val onAndroidBackupSettings: (() -> Unit)? = null,
    val onCopyTo: (BackupItem) -> Unit = {},
    val onDelete: (BackupItem) -> Unit = {},
    val onConfirmDelete: () -> Unit = {},
    val onCancelDelete: () -> Unit = {},
    val onRestoreSettings: (Boolean) -> Unit = {},
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DataToolsScreen(state: DataToolsUiState, actions: DataToolsActions) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.tools_title)) },
                navigationIcon = {
                    IconButton(onClick = actions.onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.tools_back))
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding)) {
        // Above the list, not in it: the user may have scrolled far down to press the button that started this.
        if (state.isWorking) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Text(stringResource(R.string.tools_working), Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium)
        }
        state.message?.let { MessageCard(it, actions.onDismissMessage) }
        LazyColumn(
            Modifier.padding(horizontal = 16.dp),
            contentPadding = PaddingValues(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Section(R.string.tools_backups_title, R.string.tools_backups_body) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(actions.onBackUpNow, enabled = !state.isWorking) { Text(stringResource(R.string.tools_back_up_now)) }
                        OutlinedButton(actions.onPickFile, enabled = !state.isWorking) { Text(stringResource(R.string.tools_restore_file)) }
                    }
                    HorizontalDivider(Modifier.padding(top = 4.dp))
                    CardRow(stringResource(R.string.tools_backups_page), onClick = actions.onOpenBackups, trailing = state.backups.size.toString())
                    var choosing by rememberSaveable { mutableStateOf(false) }
                    CardRow(stringResource(R.string.tools_keep_title), keepName(state.keepBackups), enabled = !state.isWorking) { choosing = true }
                    if (choosing) {
                        ChoiceSheet(
                            stringResource(R.string.tools_keep_title),
                            BackupSettings.KEEP_CHOICES,
                            state.keepBackups,
                            { keepName(it) },
                            actions.onKeepBackups,
                            onDismiss = { choosing = false },
                            note = stringResource(R.string.tools_keep_hint),
                        )
                    }
                }
            }
            item {
                Section(R.string.tools_auto_title, R.string.tools_auto_body) {
                    val on = state.autoBackupDays > 0
                    SwitchRow(stringResource(R.string.tools_auto_switch), on, actions.onAutoBackup, enabled = !state.isWorking)
                    if (on) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(R.string.tools_auto_days), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                            NumberStepper(state.autoBackupEvery, actions.onAutoBackupEvery, 1..BackupSettings.MAX_AUTO_BACKUP_DAYS)
                        }
                    }
                    SwitchRow(stringResource(R.string.tools_cloud_title), state.cloudBackup, actions.onCloudBackup, hint = stringResource(R.string.tools_cloud_body))
                    actions.onAndroidBackupSettings?.let { open ->
                        TextButton(open) { Text(stringResource(R.string.tools_cloud_settings)) }
                    }
                }
            }
            item {
                Section(R.string.tools_encryption_title, R.string.tools_encryption_body) {
                    // On only once a password is set: the dialog's Cancel leaves it off.
                    SwitchRow(stringResource(R.string.tools_encryption_switch), state.encryptionOn, { on ->
                        if (on) actions.onAskNewPassword() else actions.onEncryptionOff()
                    }, enabled = !state.isWorking)
                }
            }
            item {
                Section(R.string.tools_folder_title, R.string.tools_folder_body) {
                    // On only once a folder is picked: leaving the picker leaves it off.
                    SwitchRow(stringResource(R.string.tools_folder_switch), state.mirrorFolderName != null, { on ->
                        if (on) actions.onPickMirrorFolder() else actions.onStopMirroring()
                    }, enabled = !state.isWorking)
                    state.mirrorFolderName?.let { folder ->
                        CardRow(stringResource(R.string.tools_folder_row), folder, enabled = !state.isWorking, onClick = actions.onPickMirrorFolder)
                        Text(
                            stringResource(R.string.tools_folder_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            // Last: most use it once, when moving from the old app, or never.
            item {
                Section(R.string.tools_import_title, R.string.tools_import_body) {
                    Button(actions.onPickLegacyFolder, enabled = !state.isWorking) { Text(stringResource(R.string.tools_import_folder)) }
                    OutlinedButton(actions.onPickFile, enabled = !state.isWorking) { Text(stringResource(R.string.tools_import_file)) }
                }
            }
        }
        }
    }

    ToolsDialogs(state, actions)
}

/** The questions both backup pages ask: replace the data, a file's password, a new password, deleting a backup. */
@Composable
internal fun ToolsDialogs(state: DataToolsUiState, actions: DataToolsActions) {
    state.deleting?.let { item ->
        AlertDialog(
            onDismissRequest = actions.onCancelDelete,
            title = { Text(stringResource(R.string.tools_delete_title)) },
            text = { Text(stringResource(R.string.tools_delete_body, item.name)) },
            confirmButton = { TextButton(actions.onConfirmDelete) { Text(stringResource(R.string.tools_delete)) } },
            dismissButton = { TextButton(actions.onCancelDelete) { Text(stringResource(R.string.tools_cancel)) } },
        )
    }
    state.confirming?.let { work ->
        val settings = (work as? PendingWork.RestoreFile)?.withSettings ?: (work as? PendingWork.RestoreItem)?.withSettings
        AlertDialog(
            onDismissRequest = actions.onCancelConfirm,
            title = { Text(stringResource(R.string.tools_confirm_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(R.string.tools_confirm_body))
                    if (settings != null) {
                        SwitchRow(
                            stringResource(R.string.tools_restore_settings),
                            settings,
                            actions.onRestoreSettings,
                            hint = stringResource(R.string.tools_restore_settings_hint),
                        )
                    }
                }
            },
            confirmButton = { TextButton(actions.onConfirm) { Text(stringResource(R.string.tools_confirm_action)) } },
            dismissButton = { TextButton(actions.onCancelConfirm) { Text(stringResource(R.string.tools_cancel)) } },
        )
    }
    if (state.askingFilePassword != null) PasswordDialog(R.string.tools_password_for_file, actions.onFilePassword, actions.onCancelFilePassword)
    if (state.askingNewPassword) PasswordDialog(R.string.tools_password_new, actions.onNewPassword, actions.onCancelNewPassword)
}

/** Applies a restored backup's language, which needs the activity; Android then redraws the screens. */
@Composable
internal fun ApplyRestoredLanguage(language: app.helsing85.finance.core.platform.LanguageChoice?, onDone: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    androidx.compose.runtime.LaunchedEffect(language) {
        if (language == null) return@LaunchedEffect
        onDone()
        val activity = context.findActivity()
        if (activity != null && app.helsing85.finance.core.platform.AppLanguage.current(context) != language) {
            app.helsing85.finance.core.platform.AppLanguage.set(activity, language)
        }
    }
}

private tailrec fun android.content.Context.findActivity(): android.app.Activity? = when (this) {
    is android.app.Activity -> this
    is android.content.ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
private fun keepName(count: Int): String =
    if (count <= 0) stringResource(R.string.tools_keep_all) else pluralStringResource(R.plurals.tools_keep_count, count, count)

/**
 * Android's backup settings, where the phone has a page Talarek can open: Android names no such page, so known ones are
 * tried in turn. Null if none answers.
 */
internal fun androidBackupSettingsIntent(context: android.content.Context): Intent? =
    listOf(
        Intent().setClassName("com.google.android.gms", "com.google.android.gms.backup.component.BackupSettingsActivity"),
        Intent("android.settings.BACKUP_AND_RESET_SETTINGS"),
    ).firstOrNull { intent ->
        runCatching { context.packageManager.resolveActivity(intent, 0)?.activityInfo?.exported == true }.getOrDefault(false)
    }?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

/** A line with a switch at its end, the whole line toggling it, and a [hint] under its [title] when given. */
@Composable
private fun SwitchRow(title: String, checked: Boolean, onChange: (Boolean) -> Unit, enabled: Boolean = true, hint: String? = null) {
    Row(
        Modifier.fillMaxWidth().toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (hint != null) Text(hint, style = MaterialTheme.typography.bodySmall)
        }
        Switch(checked = checked, onCheckedChange = null, enabled = enabled, modifier = Modifier.padding(start = 12.dp))
    }
}

/**
 * A line of a card that opens something: its [title], the current [value] under it when there is one, a short
 * [trailing] text such as a count, and an arrow, the whole line tappable.
 */
@Composable
private fun CardRow(title: String, value: String? = null, trailing: String? = null, enabled: Boolean = true, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onClick).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (value != null) Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
        }
        if (trailing != null) {
            Text(trailing, Modifier.padding(horizontal = 8.dp), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Section(title: Int, body: Int, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(body), style = MaterialTheme.typography.bodyMedium)
            content()
        }
    }
}

@Composable
internal fun MessageCard(message: ToolsMessage, onDismiss: () -> Unit) {
    val reason = message.reason?.let { stringResource(it, *message.reasonArguments.toTypedArray()) }
    // "Nothing was changed" takes the reason into its sentence; other messages have it as a line of its own.
    val text = if (message.text == R.string.tools_result_nothing_changed) {
        stringResource(message.text, reason.orEmpty())
    } else {
        listOfNotNull(stringResource(message.text, *message.arguments.toTypedArray()), reason).joinToString("\n")
    }
    Card(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
    ) {
        Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 4.dp)) {
            Text(text, style = MaterialTheme.typography.bodyLarge)
            TextButton(onDismiss, Modifier.align(Alignment.End)) { Text(stringResource(R.string.tools_dismiss)) }
        }
    }
}

@Composable
internal fun PasswordDialog(prompt: Int, onDone: (CharArray) -> Unit, onCancel: () -> Unit) {
    var text by remember { mutableStateOf("") }
    // Hidden at first, and again each time the dialog opens; neither is kept when the screen turns.
    var shown by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(stringResource(R.string.tools_password_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(prompt))
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text(stringResource(R.string.tools_password_label)) },
                    singleLine = true,
                    visualTransformation = if (shown) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    trailingIcon = { ShowPasswordButton(shown) { shown = !shown } },
                )
            }
        },
        confirmButton = { TextButton({ onDone(text.toCharArray()) }, enabled = text.isNotEmpty()) { Text(stringResource(R.string.tools_ok)) } },
        dismissButton = { TextButton(onCancel) { Text(stringResource(R.string.tools_cancel)) } },
    )
}

/** The eye at the end of a password field: shows what is typed, or hides it again. */
@Composable
internal fun ShowPasswordButton(shown: Boolean, onToggle: () -> Unit) {
    IconButton(onToggle) {
        Icon(
            if (shown) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
            contentDescription = stringResource(if (shown) R.string.tools_password_hide else R.string.tools_password_show),
        )
    }
}

internal val previewTools = DataToolsUiState(
    message = ToolsMessage(R.string.tools_result_imported, listOf(1234L, 5)),
    backups = listOf(
        BackupItem(java.io.File("a"), "Talarek Backup 2026-03-15_10-00-00-000 manual.talarek", false, true, "2026-03-15T09:00:00Z", 1234),
        BackupItem(java.io.File("b"), "Talarek Backup 2026-03-14_10-00-00-000 automatic.talarek", true, true, null, null),
    ),
    mirrorFolderName = "Documents",
)

@Preview
@Composable
private fun DataToolsPreview() {
    TalarekTheme(dynamicColor = false) { DataToolsScreen(previewTools, DataToolsActions()) }
}
