package app.helsing85.finance.core.platform

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import app.helsing85.finance.core.backup.BackupMirror
import app.helsing85.finance.core.backup.TalarekFolders
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * Keeps backups in `Talarek/Backups` under a folder the user picked with the system file picker, where they survive
 * an uninstall. If the picked folder is itself called `Talarek`, it is used as that root. Report exports use the same
 * root, with [subfolder] `Exports`.
 */
class SafBackupMirror(context: Context, private val tree: Uri, private val subfolder: String = TalarekFolders.BACKUPS) : BackupMirror {
    private val resolver: ContentResolver = context.contentResolver

    private class Entry(val id: String, val name: String, val isFolder: Boolean)

    private val backupsFolderId: String by lazy {
        val pickedId = DocumentsContract.getTreeDocumentId(tree)
        val pickedName = name(pickedId)
        val root = if (pickedName == TalarekFolders.ROOT) pickedId else folder(pickedId, TalarekFolders.ROOT)
        folder(root, subfolder)
    }

    override fun list(): Set<String> =
        children(backupsFolderId).filterNot { it.isFolder }.map { it.name }.toSet()

    override fun openWrite(name: String): OutputStream {
        val created = DocumentsContract.createDocument(resolver, documentsUri(backupsFolderId), BINARY, name)
            ?: throw IOException("The folder refused a new file")
        return resolver.openOutputStream(created, "wt") ?: throw IOException("The new file cannot be opened")
    }

    override fun openRead(name: String): InputStream =
        resolver.openInputStream(documentUriOf(name)) ?: throw IOException("The file cannot be opened")

    override fun rename(from: String, to: String) {
        DocumentsContract.renameDocument(resolver, documentUriOf(from), to)
            ?: throw IOException("The folder refused to rename a file")
    }

    override fun delete(name: String) {
        if (!DocumentsContract.deleteDocument(resolver, documentUriOf(name))) throw IOException("The folder refused to delete a file")
    }

    private fun documentUriOf(name: String): Uri {
        val entry = children(backupsFolderId).firstOrNull { it.name == name } ?: throw FileNotFoundException("No such file")
        return documentsUri(entry.id)
    }

    private fun folder(parentId: String, name: String): String {
        children(parentId).firstOrNull { it.isFolder && it.name == name }?.let { return it.id }
        val created = DocumentsContract.createDocument(resolver, documentsUri(parentId), Document.MIME_TYPE_DIR, name)
            ?: throw IOException("The folder refused a new folder")
        return DocumentsContract.getDocumentId(created)
    }

    private fun name(id: String): String? {
        resolver.query(documentsUri(id), arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) return cursor.getString(0)
        }
        return null
    }

    private fun children(parentId: String): List<Entry> {
        val uri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parentId)
        val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE)
        val entries = mutableListOf<Entry>()
        resolver.query(uri, columns, null, null, null)?.use { cursor ->
            while (cursor.moveToNext()) {
                entries += Entry(cursor.getString(0), cursor.getString(1), cursor.getString(2) == Document.MIME_TYPE_DIR)
            }
        } ?: throw IOException("The folder cannot be listed")
        return entries
    }

    private fun documentsUri(id: String): Uri = DocumentsContract.buildDocumentUriUsingTree(tree, id)

    private companion object {
        /** A generic type, so that a provider does not add its own extension to the name. */
        const val BINARY = "application/octet-stream"
    }
}
