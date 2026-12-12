package app.helsing85.finance.core.backup

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** The folder structure Talarek makes for itself in a folder the user picks. It has nothing to do with `Cash Droid/`. */
object TalarekFolders {
    const val ROOT = "Talarek"
    const val BACKUPS = "Backups"
    const val EXPORTS = "Exports"
}

/** A second place for backups, outside the app's private storage, so that they survive an uninstall. */
interface BackupMirror {
    /** The names of the files there. */
    @Throws(IOException::class)
    fun list(): Set<String>

    @Throws(IOException::class)
    fun openWrite(name: String): OutputStream

    @Throws(IOException::class)
    fun openRead(name: String): InputStream

    @Throws(IOException::class)
    fun rename(from: String, to: String)

    /** Used only to clear away a partial copy that failed. */
    @Throws(IOException::class)
    fun delete(name: String)
}
