package app.helsing85.finance.core.backup

import kotlinx.serialization.Serializable

/** Why a backup was made. The label ends the file name, so that the user can tell backups apart by eye. */
enum class BackupReason(val label: String) {
    MANUAL("manual"),
    AUTOMATIC("automatic"),
    BEFORE_IMPORT("before import"),
    BEFORE_RESTORE("before restore"),
    BEFORE_MIGRATION("before migration"),
}

/** The description stored in each backup. Everything in it is rechecked against the database before a restore. */
@Serializable
data class BackupManifest(
    val format: Int,
    val schemaVersion: Int,
    val appVersion: String,
    val createdAt: String,
    val reason: BackupReason,
    /** SHA-256 of the database file. */
    val fileSha256: String,
    /** SHA-256 of the schema and every row, which stays the same if the data does. */
    val dataSha256: String,
    val rowCounts: Map<String, Long>,
    /** All-time balance per account id, in minor units. */
    val balances: Map<String, Long>,
)
