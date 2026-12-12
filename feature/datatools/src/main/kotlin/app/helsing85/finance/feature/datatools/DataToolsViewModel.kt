package app.helsing85.finance.feature.datatools

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.helsing85.finance.core.backup.BackupException
import app.helsing85.finance.core.backup.BackupProblem
import app.helsing85.finance.core.backup.RestoreResult
import app.helsing85.finance.core.data.DatabaseHolder
import app.helsing85.finance.core.importer.ImportResult
import app.helsing85.finance.core.importer.RefusalReason
import app.helsing85.finance.core.platform.BackupSettings
import app.helsing85.finance.core.platform.DataTools
import app.helsing85.finance.core.platform.LegacyFolder
import app.helsing85.finance.core.platform.PickedFileKind
import app.helsing85.finance.core.platform.TalarekFiles
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@HiltViewModel
class DataToolsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val tools: DataTools,
    private val settings: BackupSettings,
    private val files: TalarekFiles,
    private val holder: DatabaseHolder,
) : ViewModel() {
    private val mutableState = MutableStateFlow(DataToolsUiState())
    val state: StateFlow<DataToolsUiState> = mutableState.asStateFlow()

    init {
        viewModelScope.launch { holder.ensureOpen() }
        viewModelScope.launch {
            settings.preferences.collectLatest { preferences ->
                mutableState.update {
                    it.copy(
                        mirrorFolderName = preferences.mirrorFolder?.let(::folderName),
                        encryptionOn = preferences.encryptionOn,
                        autoBackupDays = preferences.autoBackupDays,
                        autoBackupEvery = preferences.autoBackupEvery,
                        cloudBackup = preferences.cloudBackup,
                        keepBackups = preferences.keepBackups,
                    )
                }
            }
        }
        refreshBackups()
    }

    fun setAutoBackup(on: Boolean) {
        viewModelScope.launch { settings.setAutoBackup(on) }
    }

    fun setAutoBackupEvery(days: Int) {
        viewModelScope.launch { settings.setAutoBackupEvery(days) }
    }

    fun setCloudBackup(on: Boolean) {
        viewModelScope.launch { settings.setCloudBackup(on) }
    }

    fun setKeepBackups(count: Int) {
        viewModelScope.launch { settings.setKeepBackups(count) }
    }

    /** Reads the list again, as another screen may have changed it. */
    fun refresh() {
        if (!mutableState.value.isWorking) refreshBackups()
    }

    fun onDeleteItem(item: BackupItem) = mutableState.update { it.copy(deleting = item) }

    fun onCancelDelete() = mutableState.update { it.copy(deleting = null) }

    fun onConfirmDelete() {
        val item = mutableState.value.deleting ?: return
        mutableState.update { it.copy(deleting = null) }
        run { if (tools.deleteBackup(item.file)) ToolsMessage(R.string.tools_result_deleted) else ToolsMessage(R.string.tools_result_failed) }
    }

    /** The user chose where a copy goes. */
    fun onCopyItem(item: BackupItem, target: Uri) = run {
        tools.copyBackup(item.file, target)
        ToolsMessage(R.string.tools_result_copied)
    }

    private fun refreshBackups() {
        viewModelScope.launch {
            val items = withContext(Dispatchers.IO) { tools.listBackups() }.map { backup ->
                BackupItem(
                    file = backup.file,
                    name = backup.file.name,
                    isEncrypted = backup.isEncrypted,
                    isReadable = backup.isEncrypted || backup.manifest != null,
                    createdAt = backup.manifest?.createdAt,
                    transactions = backup.manifest?.rowCounts?.get("txn"),
                )
            }
            mutableState.update { it.copy(backups = items) }
        }
    }

    private fun folderName(uri: Uri): String =
        runCatching { DocumentsContract.getTreeDocumentId(uri).substringAfterLast(':').ifEmpty { "/" } }.getOrDefault("?")

    fun dismissMessage() = mutableState.update { it.copy(message = null) }

    /** Runs [work] with the busy indicator up, turning unexpected failures into a message. Refreshes the list after. */
    private fun run(work: suspend () -> ToolsMessage?) {
        if (mutableState.value.isWorking) return
        mutableState.update { it.copy(isWorking = true, message = null) }
        viewModelScope.launch {
            val message = try {
                withContext(Dispatchers.IO) { work() }
            } catch (error: IOException) {
                ToolsMessage(R.string.tools_result_failed)
            } catch (error: SecurityException) {
                ToolsMessage(R.string.tools_result_failed)
            }
            mutableState.update { it.copy(isWorking = false, message = message ?: it.message) }
            refreshBackups()
        }
    }

    // Choosing what to import or restore.

    fun onLegacyFolderPicked(folder: Uri) = confirmThenRun(PendingWork.ImportFolder(folder))

    fun onFilePicked(file: Uri) {
        viewModelScope.launch {
            val kind = withContext(Dispatchers.IO) { runCatching { tools.kindOf(file) }.getOrDefault(PickedFileKind.UNKNOWN) }
            when (kind) {
                PickedFileKind.LEGACY_DATABASE -> confirmThenRun(PendingWork.ImportDatabaseFile(file))
                PickedFileKind.LEGACY_BACKUP -> confirmThenRun(PendingWork.ImportBackupFile(file))
                PickedFileKind.TALAREK_BACKUP -> confirmThenRun(PendingWork.RestoreFile(file))
                PickedFileKind.UNKNOWN -> mutableState.update { it.copy(message = ToolsMessage(R.string.tools_result_unknown_file)) }
            }
        }
    }

    fun onRestoreItem(item: BackupItem) = confirmThenRun(PendingWork.RestoreItem(item))

    private fun confirmThenRun(work: PendingWork) {
        viewModelScope.launch {
            val hasData = holder.database.value?.overviewDao()?.transactionCount()?.let { it > 0 } ?: true
            val restores = work is PendingWork.RestoreFile || work is PendingWork.RestoreItem
            when {
                hasData -> mutableState.update { it.copy(confirming = work) }
                // A restore asks even without transactions, as it can replace accounts and settings. This is most likely a
                // new phone or a fresh start, so the settings start on.
                restores -> mutableState.update { it.copy(confirming = withSettings(work, true)) }
                else -> perform(work)
            }
        }
    }

    /** The switch in the question before restoring: whether the backup's settings come too. */
    fun onRestoreSettings(on: Boolean) = mutableState.update { it.copy(confirming = it.confirming?.let { work -> withSettings(work, on) }) }

    private fun withSettings(work: PendingWork, on: Boolean): PendingWork = when (work) {
        is PendingWork.RestoreFile -> work.copy(withSettings = on)
        is PendingWork.RestoreItem -> work.copy(withSettings = on)
        else -> work
    }

    fun languageApplied() = mutableState.update { it.copy(applyLanguage = null) }

    fun onConfirm() {
        val work = mutableState.value.confirming ?: return
        mutableState.update { it.copy(confirming = null) }
        perform(work)
    }

    fun onCancelConfirm() = mutableState.update { it.copy(confirming = null) }

    fun onFilePassword(password: CharArray) {
        val work = mutableState.value.askingFilePassword ?: return
        mutableState.update { it.copy(askingFilePassword = null) }
        perform(
            when (work) {
                is PendingWork.ImportBackupFile -> work.copy(password = password)
                is PendingWork.RestoreFile -> work.copy(password = password)
                is PendingWork.RestoreItem -> work.copy(password = password)
                else -> work
            },
        )
    }

    fun onCancelFilePassword() = mutableState.update { it.copy(askingFilePassword = null) }

    private fun perform(work: PendingWork) = run {
        when (work) {
            is PendingWork.ImportFolder -> {
                val result = tools.importFromFolder(work.folder)
                if (result == null) ToolsMessage(R.string.tools_result_no_database_in_folder) else importMessage(result, work)
            }
            is PendingWork.ImportDatabaseFile ->
                importMessage(tools.importDatabase({ tools.openPicked(work.file) }, tools.displayName(work.file), false), work)
            is PendingWork.ImportBackupFile ->
                importMessage(tools.importBackup({ tools.openPicked(work.file) }, tools.displayName(work.file), work.password), work)
            is PendingWork.RestoreFile -> restoreMessage(tools.restore({ tools.openPicked(work.file) }, work.password), work)
            is PendingWork.RestoreItem -> restoreMessage(tools.restore({ work.item.file.inputStream() }, work.password), work)
        }
    }

    private suspend fun importMessage(result: ImportResult, work: PendingWork): ToolsMessage? = when (result) {
        is ImportResult.Imported -> {
            tools.mirror()
            val warnings = result.report.ruleWarnings.values.sum()
            ToolsMessage(
                R.string.tools_result_imported,
                listOf(result.report.rowCounts["txn"] ?: 0L, result.report.accountsChecked),
                if (warnings > 0) R.string.tools_result_warnings else null,
                listOf(warnings),
            )
        }
        is ImportResult.Refused -> {
            val hadPassword = (work as? PendingWork.ImportBackupFile)?.password != null
            if (result.reason == RefusalReason.NEEDS_PASSWORD || (result.reason == RefusalReason.WRONG_PASSWORD_OR_DAMAGED && !hadPassword)) {
                mutableState.update { it.copy(askingFilePassword = work) }
                null
            } else {
                ToolsMessage(R.string.tools_result_nothing_changed, reason = reasonText(result.reason))
            }
        }
    }

    private suspend fun restoreMessage(result: RestoreResult, work: PendingWork): ToolsMessage? = when (result) {
        is RestoreResult.Restored -> {
            tools.mirror()
            val wanted = (work as? PendingWork.RestoreFile)?.withSettings ?: (work as? PendingWork.RestoreItem)?.withSettings ?: false
            val language = result.settings?.takeIf { wanted }?.let { tools.applySettings(it) }
            if (language != null) {
                mutableState.update { it.copy(applyLanguage = language) }
                ToolsMessage(R.string.tools_result_restored_with_settings)
            } else {
                ToolsMessage(R.string.tools_result_restored)
            }
        }
        is RestoreResult.Refused -> if (result.problem == BackupProblem.NEEDS_PASSWORD || (result.problem == BackupProblem.WRONG_PASSWORD_OR_DAMAGED && !hasPassword(work))) {
            mutableState.update { it.copy(askingFilePassword = work) }
            null
        } else {
            ToolsMessage(R.string.tools_result_nothing_changed, reason = problemText(result.problem))
        }
    }

    private fun hasPassword(work: PendingWork): Boolean = when (work) {
        is PendingWork.RestoreFile -> work.password != null
        is PendingWork.RestoreItem -> work.password != null
        else -> false
    }

    private fun reasonText(reason: RefusalReason): Int = when (reason) {
        RefusalReason.NOT_A_DATABASE -> R.string.tools_refused_not_database
        RefusalReason.NOT_A_BACKUP -> R.string.tools_refused_not_backup
        RefusalReason.NEEDS_PASSWORD, RefusalReason.WRONG_PASSWORD_OR_DAMAGED -> R.string.tools_refused_wrong_password
        RefusalReason.DATABASE_DAMAGED -> R.string.tools_refused_damaged
        RefusalReason.UNFINISHED_WRITE -> R.string.tools_refused_unfinished
        RefusalReason.UNSUPPORTED_VERSION -> R.string.tools_refused_version
        RefusalReason.UNEXPECTED_STRUCTURE -> R.string.tools_refused_structure
        RefusalReason.INVALID_DATA -> R.string.tools_refused_invalid
        RefusalReason.AMOUNT_NOT_REPRESENTABLE -> R.string.tools_refused_amount
        RefusalReason.UNKNOWN_CURRENCY -> R.string.tools_refused_currency
        RefusalReason.BAD_DATE -> R.string.tools_refused_date
        RefusalReason.BROKEN_REFERENCES -> R.string.tools_refused_references
        RefusalReason.VERIFICATION_FAILED -> R.string.tools_refused_verification
        RefusalReason.COULD_NOT_WRITE -> R.string.tools_refused_write
    }

    private fun problemText(problem: BackupProblem): Int = when (problem) {
        BackupProblem.NOT_A_BACKUP -> R.string.tools_refused_not_backup
        BackupProblem.DAMAGED -> R.string.tools_refused_damaged
        BackupProblem.NEWER_THAN_THIS_APP -> R.string.tools_refused_newer
        BackupProblem.DOES_NOT_MATCH_ITS_MANIFEST -> R.string.tools_refused_mismatch
        BackupProblem.NEEDS_PASSWORD, BackupProblem.WRONG_PASSWORD_OR_DAMAGED -> R.string.tools_refused_wrong_password
        BackupProblem.COULD_NOT_WRITE -> R.string.tools_refused_write
    }

    // Backups.

    fun onBackUpNow() = run {
        try {
            tools.backUpNow()
            val mirrored = tools.mirror()
            mirrorMessage(mirrored) ?: ToolsMessage(R.string.tools_result_backed_up)
        } catch (error: BackupException) {
            ToolsMessage(R.string.tools_result_nothing_changed, reason = problemText(error.problem))
        }
    }

    private fun mirrorMessage(result: app.helsing85.finance.core.backup.MirrorResult?): ToolsMessage? =
        if (result != null && result.failed.isNotEmpty()) ToolsMessage(R.string.tools_result_mirror_failed, listOf(result.failed.size)) else null

    // The backup folder.

    fun onMirrorFolderPicked(folder: Uri) = run {
        // The hard rule: Talarek never writes to the old app's folder, whatever is picked.
        if (LegacyFolder(context, folder).isOldAppsFolder()) return@run ToolsMessage(R.string.tools_result_folder_is_old_apps)
        context.contentResolver.takePersistableUriPermission(
            folder,
            android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
        )
        tools.startMirroringTo(folder)
        val result = tools.mirror()
        mirrorMessage(result) ?: ToolsMessage(R.string.tools_result_mirrored, listOf(result?.copied ?: 0))
    }

    fun onStopMirroring() {
        viewModelScope.launch { settings.setMirrorFolder(null) }
    }

    // Encryption.

    fun onAskNewPassword() = mutableState.update { it.copy(askingNewPassword = true) }

    fun onCancelNewPassword() = mutableState.update { it.copy(askingNewPassword = false) }

    fun onNewPassword(password: CharArray) {
        mutableState.update { it.copy(askingNewPassword = false) }
        viewModelScope.launch { settings.setBackupPassword(password) }
    }

    fun onEncryptionOff() {
        viewModelScope.launch { settings.setBackupPassword(null) }
    }
}
