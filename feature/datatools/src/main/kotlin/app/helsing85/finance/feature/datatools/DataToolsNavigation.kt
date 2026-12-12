package app.helsing85.finance.feature.datatools

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

/** What Backups asks for as soon as it opens, for the first screen's shortcuts. */
@Serializable
enum class DataToolsStart { NOTHING, PICK_FILE, PICK_LEGACY_FOLDER }

@Serializable
data class DataToolsRouteKey(val start: DataToolsStart = DataToolsStart.NOTHING) : NavKey

/** Every backup in the app's folder: restore, copy elsewhere, delete. */
@Serializable
data object BackupsRouteKey : NavKey

/** QIF and CSV import and export. */
@Serializable
data object FilesRouteKey : NavKey

/** The SFTP server: where it is, how to log in, and what is sent there. */
@Serializable
data object SftpRouteKey : NavKey
