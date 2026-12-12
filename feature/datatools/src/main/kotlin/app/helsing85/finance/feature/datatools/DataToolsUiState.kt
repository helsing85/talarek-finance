package app.helsing85.finance.feature.datatools

import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import java.io.File

@Immutable
data class BackupItem(
    val file: File,
    val name: String,
    val isEncrypted: Boolean,
    val isReadable: Boolean,
    val createdAt: String?,
    val transactions: Long?,
)

/** A message for the user: a string with its arguments, and an optional further line or reason. */
@Immutable
data class ToolsMessage(
    @StringRes val text: Int,
    val arguments: List<Any> = emptyList(),
    @StringRes val reason: Int? = null,
    val reasonArguments: List<Any> = emptyList(),
)

/** Work waiting for the user's answer. */
sealed interface PendingWork {
    data class ImportFolder(val folder: android.net.Uri) : PendingWork

    data class ImportDatabaseFile(val file: android.net.Uri) : PendingWork

    data class ImportBackupFile(val file: android.net.Uri, val password: CharArray? = null) : PendingWork

    /** A file picked from elsewhere, most likely another phone's: its settings come too unless the user says no. */
    data class RestoreFile(val file: android.net.Uri, val password: CharArray? = null, val withSettings: Boolean = true) : PendingWork

    /** One of this app's backups: its settings come too only if the user asks. */
    data class RestoreItem(val item: BackupItem, val password: CharArray? = null, val withSettings: Boolean = false) : PendingWork
}

@Immutable
data class DataToolsUiState(
    val isWorking: Boolean = false,
    val message: ToolsMessage? = null,
    val backups: List<BackupItem> = emptyList(),
    val mirrorFolderName: String? = null,
    val encryptionOn: Boolean = false,
    /** Days between automatic backups, 0 for none. */
    val autoBackupDays: Int = 1,
    /** The days chosen between automatic backups, kept while they are off. */
    val autoBackupEvery: Int = 1,
    val cloudBackup: Boolean = false,
    /** How many backups of each kind stay in the app; 0 keeps all. */
    val keepBackups: Int = 0,
    /** Asks before deleting this backup. */
    val deleting: BackupItem? = null,
    /** Asks to replace the current data, for this work. */
    val confirming: PendingWork? = null,
    /** Asks for the password of a file, for this work. */
    val askingFilePassword: PendingWork? = null,
    /** Asks for a new backup password. */
    val askingNewPassword: Boolean = false,
    /** A restored backup's language, for the screen to apply; null once applied. */
    val applyLanguage: app.helsing85.finance.core.platform.LanguageChoice? = null,
)
