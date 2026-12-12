package app.helsing85.finance.debugtools

import android.database.Cursor
import android.database.MatrixCursor
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract.Document
import android.provider.DocumentsContract.Root
import android.provider.DocumentsProvider
import java.io.File
import java.io.FileNotFoundException

/** A minimal documents provider over a private folder, so that tests can exercise the storage framework. */
class TestDocumentsProvider : DocumentsProvider() {
    private val base: File get() = File(context!!.cacheDir, "test-documents")

    private fun fileOf(id: String): File = File(base, id).also { base.mkdirs() }

    private fun idOf(file: File): String = file.relativeTo(base).path

    override fun onCreate() = true

    override fun queryRoots(projection: Array<out String>?): Cursor = MatrixCursor(arrayOf(Root.COLUMN_ROOT_ID))

    private fun MatrixCursor.add(file: File) {
        val flags = Document.FLAG_SUPPORTS_DELETE or Document.FLAG_SUPPORTS_RENAME or
            if (file.isDirectory) Document.FLAG_DIR_SUPPORTS_CREATE else Document.FLAG_SUPPORTS_WRITE
        val mime = if (file.isDirectory) Document.MIME_TYPE_DIR else "application/octet-stream"
        addRow(arrayOf<Any>(idOf(file), file.name, mime, flags, file.length()))
    }

    private fun cursor() = MatrixCursor(
        arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_FLAGS, Document.COLUMN_SIZE),
    )

    override fun queryDocument(documentId: String, projection: Array<out String>?): Cursor =
        cursor().apply { add(fileOf(documentId)) }

    override fun queryChildDocuments(parentDocumentId: String, projection: Array<out String>?, sortOrder: String?): Cursor =
        cursor().apply { fileOf(parentDocumentId).listFiles().orEmpty().forEach { add(it) } }

    override fun openDocument(documentId: String, mode: String, signal: CancellationSignal?): ParcelFileDescriptor {
        val file = fileOf(documentId)
        if (!file.exists() && mode.startsWith("r")) throw FileNotFoundException(documentId)
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.parseMode(mode))
    }

    override fun createDocument(parentDocumentId: String, mimeType: String, displayName: String): String {
        val file = File(fileOf(parentDocumentId), displayName)
        if (mimeType == Document.MIME_TYPE_DIR) file.mkdirs() else file.createNewFile()
        return idOf(file)
    }

    override fun renameDocument(documentId: String, displayName: String): String {
        val file = fileOf(documentId)
        val target = File(file.parentFile, displayName)
        check(file.renameTo(target)) { "Rename failed" }
        return idOf(target)
    }

    override fun deleteDocument(documentId: String) {
        fileOf(documentId).deleteRecursively()
    }

    override fun isChildDocument(parentDocumentId: String, documentId: String) =
        documentId.startsWith("$parentDocumentId/")
}
