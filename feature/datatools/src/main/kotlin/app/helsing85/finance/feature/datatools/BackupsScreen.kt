package app.helsing85.finance.feature.datatools

import app.helsing85.finance.core.designsystem.SheetAction
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import android.text.format.Formatter
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.SaveAs
import app.helsing85.finance.core.designsystem.BottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import kotlinx.coroutines.launch

/** Asks where to save a copy of a backup, offering its own name. */
private object SaveBackupAs : ActivityResultContract<String, Uri?>() {
    override fun createIntent(context: android.content.Context, input: String): Intent =
        Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/octet-stream").putExtra(Intent.EXTRA_TITLE, input)

    override fun parseResult(resultCode: Int, intent: Intent?): Uri? = intent?.data
}

/** Every backup in the app's own folder, newest first, each to restore, copy elsewhere or delete. */
@Composable
fun BackupsRoute(onBack: () -> Unit, viewModel: DataToolsViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var copying by remember { mutableStateOf<BackupItem?>(null) }
    val saveAs = rememberLauncherForActivityResult(SaveBackupAs) { target ->
        val item = copying
        copying = null
        if (target != null && item != null) viewModel.onCopyItem(item, target)
    }
    LifecycleResumeEffect(Unit) {
        viewModel.refresh()
        onPauseOrDispose { }
    }
    ApplyRestoredLanguage(state.applyLanguage, viewModel::languageApplied)
    BackupsScreen(
        state,
        DataToolsActions(
            onBack = onBack,
            onDismissMessage = viewModel::dismissMessage,
            onRestore = viewModel::onRestoreItem,
            onConfirm = viewModel::onConfirm,
            onCancelConfirm = viewModel::onCancelConfirm,
            onRestoreSettings = viewModel::onRestoreSettings,
            onFilePassword = viewModel::onFilePassword,
            onCancelFilePassword = viewModel::onCancelFilePassword,
            onCopyTo = { item ->
                copying = item
                saveAs.launch(item.name)
            },
            onDelete = viewModel::onDeleteItem,
            onConfirmDelete = viewModel::onConfirmDelete,
            onCancelDelete = viewModel::onCancelDelete,
        ),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackupsScreen(state: DataToolsUiState, actions: DataToolsActions) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.tools_backups_page)) },
                navigationIcon = {
                    IconButton(onClick = actions.onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.tools_back))
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (state.isWorking) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text(stringResource(R.string.tools_working), Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium)
            }
            state.message?.let { MessageCard(it, actions.onDismissMessage) }
            Text(
                stringResource(R.string.tools_backups_page_body),
                Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (state.backups.isEmpty()) {
                Text(stringResource(R.string.tools_no_backups), Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium)
            }
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
                items(state.backups, key = { it.name }) { backup ->
                    BackupRow(backup, enabled = !state.isWorking, actions)
                    HorizontalDivider()
                }
            }
        }
    }
    ToolsDialogs(state, actions)
}

/** A tap on the row, or on its ⋮, opens the backup's sheet. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BackupRow(backup: BackupItem, enabled: Boolean, actions: DataToolsActions) {
    var sheetOpen by rememberSaveable { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().clickable(enabled = enabled) { sheetOpen = true }.padding(start = 16.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(backup.name, style = MaterialTheme.typography.bodyMedium)
            Text(backupDetails(backup), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        IconButton(onClick = { sheetOpen = true }, enabled = enabled) {
            Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.tools_backup_actions, backup.name))
        }
    }
    if (sheetOpen) {
        val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val scope = rememberCoroutineScope()
        val then = { action: () -> Unit ->
            scope.launch { sheet.hide() }.invokeOnCompletion {
                sheetOpen = false
                action()
            }
            Unit
        }
        BottomSheet(onDismissRequest = { sheetOpen = false }, sheetState = sheet) {
            BackupSheet(
                backup,
                onRestore = { then { actions.onRestore(backup) } },
                onCopyTo = { then { actions.onCopyTo(backup) } },
                onDelete = { then { actions.onDelete(backup) } },
            )
        }
    }
}

@Composable
private fun backupDetails(backup: BackupItem): String = when {
    backup.isEncrypted -> stringResource(R.string.tools_backup_locked)
    !backup.isReadable -> stringResource(R.string.tools_backup_unreadable)
    else -> stringResource(R.string.tools_backup_details, backup.createdAt.orEmpty().take(10), backup.transactions ?: 0L)
}

/**
 * Which backup this is, so that a restore is not done on the wrong one: its name, what it holds and its size. Then
 * restoring, copying elsewhere, and deleting last in the error color; restoring and deleting still ask first.
 */
@Composable
internal fun BackupSheet(backup: BackupItem, onRestore: () -> Unit, onCopyTo: () -> Unit, onDelete: () -> Unit) {
    val context = LocalContext.current
    val size = remember(backup.file) { if (backup.file.exists()) Formatter.formatShortFileSize(context, backup.file.length()) else null }
    Column(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 8.dp)) {
            Text(backup.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                listOfNotNull(backupDetails(backup), size).joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        SheetAction(Icons.Filled.Restore, stringResource(R.string.tools_restore), onRestore, enabled = backup.isReadable)
        SheetAction(Icons.Filled.SaveAs, stringResource(R.string.tools_copy_to), onCopyTo)
        HorizontalDivider(Modifier.padding(vertical = 4.dp))
        SheetAction(Icons.Filled.Delete, stringResource(R.string.tools_delete), onDelete, color = MaterialTheme.colorScheme.error)
    }
}

