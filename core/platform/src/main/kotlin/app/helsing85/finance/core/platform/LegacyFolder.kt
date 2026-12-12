package app.helsing85.finance.core.platform

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import java.io.InputStream

/** The old app's database, found in its folder. */
class LegacyDatabaseSource(val name: String, val hasUnfinishedWrite: Boolean, val open: () -> InputStream)

/**
 * Reads the old app's `Cash Droid` folder through a folder the user picked. This class only ever queries and opens
 * files for reading: Talarek never writes there.
 */
class LegacyFolder(context: Context, private val tree: Uri) {
    private val resolver: ContentResolver = context.contentResolver

    private class Entry(val id: String, val name: String, val isFolder: Boolean, val size: Long)

    /**
     * True if this folder is, or lies inside, the old app's folder, so that Talarek must not write here. It goes by
     * the path, and by what the folder holds in case the old folder was picked under another name.
     */
    fun isOldAppsFolder(): Boolean {
        val path = DocumentsContract.getTreeDocumentId(tree).substringAfter(':')
        return path.split('/').any { it.equals(OLD_APP_FOLDER, ignoreCase = true) } || findDatabase() != null
    }

    /** Null if the picked folder does not hold the database, directly or in `DB`. */
    fun findDatabase(): LegacyDatabaseSource? {
        val rootId = DocumentsContract.getTreeDocumentId(tree)
        val rootEntries = children(rootId)
        val entries = rootEntries.firstOrNull { it.isFolder && it.name == DB_FOLDER }?.let { children(it.id) } ?: rootEntries
        val database = entries.firstOrNull { !it.isFolder && it.name == DATABASE } ?: return null
        val unfinished = entries.any { entry -> !entry.isFolder && entry.size > 0 && SIDE_FILES.any { entry.name == DATABASE + it } }
        val uri = DocumentsContract.buildDocumentUriUsingTree(tree, database.id)
        return LegacyDatabaseSource(database.name, unfinished) {
            resolver.openInputStream(uri) ?: throw java.io.IOException("The file cannot be opened")
        }
    }

    private fun children(parentId: String): List<Entry> {
        val uri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parentId)
        val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE)
        val entries = mutableListOf<Entry>()
        resolver.query(uri, columns, null, null, null)?.use { cursor ->
            while (cursor.moveToNext()) {
                entries += Entry(cursor.getString(0), cursor.getString(1), cursor.getString(2) == Document.MIME_TYPE_DIR, cursor.getLong(3))
            }
        }
        return entries
    }

    private companion object {
        const val OLD_APP_FOLDER = "Cash Droid"
        const val DB_FOLDER = "DB"
        const val DATABASE = "CashDroidKaC.db"
        val SIDE_FILES = listOf("-journal", "-wal")
    }
}
