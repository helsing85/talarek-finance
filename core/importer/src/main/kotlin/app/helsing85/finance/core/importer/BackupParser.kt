package app.helsing85.finance.core.importer

import java.io.ByteArrayInputStream
import java.math.BigDecimal
import java.util.zip.GZIPInputStream
import javax.crypto.BadPaddingException
import javax.crypto.Cipher
import javax.crypto.IllegalBlockSizeException
import javax.crypto.spec.SecretKeySpec
import javax.xml.parsers.SAXParserFactory
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import org.xml.sax.helpers.DefaultHandler

private val GZIP_MAGIC = byteArrayOf(0x1f, 0x8b.toByte(), 0x08)

/** Decrypts if needed and decompresses, which also checks the GZIP checksum. Returns the XML. */
internal fun openBackup(file: ByteArray, password: CharArray?): ByteArray {
    val isPlain = file.size >= GZIP_MAGIC.size && GZIP_MAGIC.indices.all { file[it] == GZIP_MAGIC[it] }
    val gzip = if (isPlain) {
        file
    } else {
        if (password == null || password.isEmpty()) refuse(RefusalReason.NEEDS_PASSWORD, "The backup is encrypted")
        val cipher = Cipher.getInstance(BackupCipher.TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(BackupCipher.deriveKey(password), "AES"))
        try {
            cipher.doFinal(file)
        } catch (error: BadPaddingException) {
            throw ImportRefusedException(RefusalReason.WRONG_PASSWORD_OR_DAMAGED, "It does not decrypt", cause = error)
        } catch (error: IllegalBlockSizeException) {
            throw ImportRefusedException(RefusalReason.NOT_A_BACKUP, "It is neither a backup nor encrypted", cause = error)
        }
    }
    try {
        return GZIPInputStream(ByteArrayInputStream(gzip)).use { it.readBytes() }
    } catch (error: java.io.IOException) {
        val reason = if (isPlain) RefusalReason.NOT_A_BACKUP else RefusalReason.WRONG_PASSWORD_OR_DAMAGED
        throw ImportRefusedException(reason, "It does not decompress", cause = error)
    }
}

/** Runs [handler] over the XML, turning parser errors into refusals. Nothing outside the document is ever loaded. */
internal fun parseBackupXml(xml: ByteArray, handler: DefaultHandler) {
    try {
        SAXParserFactory.newInstance().newSAXParser().parse(ByteArrayInputStream(xml), handler)
    } catch (error: SAXException) {
        val refusal = error.exception as? ImportRefusedException
        throw refusal ?: ImportRefusedException(RefusalReason.NOT_A_BACKUP, "The XML cannot be read", cause = error)
    }
}

internal abstract class BackupHandler : DefaultHandler() {
    private val stack = ArrayDeque<String>()

    /** Lowercase element names below the root, joined by `/`. The old app matches them without regard to case. */
    protected val path: String get() = stack.drop(1).joinToString("/")

    protected fun fail(reason: RefusalReason, detail: String): Nothing =
        throw SAXException(ImportRefusedException(reason, detail))

    override fun resolveEntity(publicId: String?, systemId: String?): InputSource = fail(RefusalReason.NOT_A_BACKUP, "It refers to an outside file")

    final override fun startElement(uri: String?, localName: String?, qName: String, attributes: Attributes) {
        stack.addLast(qName.lowercase())
        if (stack.size == 1) checkRoot(attributes) else onStart(path, attributes)
    }

    final override fun endElement(uri: String?, localName: String?, qName: String) {
        if (stack.size > 1) onEnd(path)
        stack.removeLast()
    }

    private fun checkRoot(attributes: Attributes) {
        if (stack.first() != "cashdroid") fail(RefusalReason.NOT_A_BACKUP, "The root element is not a backup's")
        val version = attributes.getValue("database")?.toIntOrNull()
            ?: fail(RefusalReason.NOT_A_BACKUP, "It does not state its version")
        if (version !in 1..LEGACY_VERSION.toInt()) fail(RefusalReason.UNSUPPORTED_VERSION, "Version $version")
    }

    protected abstract fun onStart(path: String, attributes: Attributes)

    protected open fun onEnd(path: String) = Unit

    protected fun amount(text: String?): BigDecimal {
        if (text.isNullOrEmpty()) fail(RefusalReason.INVALID_DATA, "A row has no amount")
        return try {
            BigDecimal(text)
        } catch (error: NumberFormatException) {
            // The old app silently reads this as zero, which would change a balance.
            throw SAXException(ImportRefusedException(RefusalReason.INVALID_DATA, "An amount is not a number", cause = error))
        }
    }

    protected fun required(attributes: Attributes, name: String): String =
        attributes.getValue(name)?.takeIf { it.isNotEmpty() }
            ?: fail(RefusalReason.INVALID_DATA, "An element lacks its $name")

    protected fun whole(text: String?, label: String): Long? = text?.takeIf { it.isNotEmpty() }?.let {
        try {
            java.lang.Long.decode(it)
        } catch (error: NumberFormatException) {
            throw SAXException(ImportRefusedException(RefusalReason.INVALID_DATA, "A $label is not a number", cause = error))
        }
    }
}

/** Reads everything the new schema keeps. `Options` holds old settings, which are not imported, so it is skipped. */
internal class BackupParser : BackupHandler() {
    val backup = LegacyBackup()

    private var entry: BackupEntry? = null
    private var row: BackupRow? = null
    private var budget: BackupBudget? = null
    private var report: BackupReport? = null
    private var account: BackupAccount? = null
    private var group: BackupGroup? = null
    private var text: StringBuilder? = null

    override fun characters(ch: CharArray, start: Int, length: Int) {
        text?.append(ch, start, length)
    }

    override fun onStart(path: String, attributes: Attributes) {
        val parts = path.split('/')
        when {
            path == "accounts/account" -> account = BackupAccount(
                name = required(attributes, "Name"),
                type = required(attributes, "Type"),
                currency = required(attributes, "Currency"),
                position = whole(attributes.getValue("Position"), "position") ?: 0,
                closed = attributes.getValue("Closed").equals("Y", ignoreCase = true),
            ).also(backup.accounts::add)
            path == "accounts/account/description" -> text = StringBuilder()
            path == "groups/group" -> group = BackupGroup(
                required(attributes, "Name"),
                whole(attributes.getValue("Position"), "position") ?: 0,
            ).also(backup.groups::add)
            path == "groups/group/account" -> group!!.accounts += required(attributes, "Name")
            path == "categories/category" -> backup.categories += BackupNamed(
                required(attributes, "Name"),
                whole(attributes.getValue("Color"), "color")?.let { it.toInt() or OPAQUE },
            )
            path == "projects/project" -> backup.projects += BackupNamed(required(attributes, "Name"))
            path == "exchanges/exchange" -> {
                val rate = amount(attributes.getValue("Exchange"))
                if (rate.signum() < 0) fail(RefusalReason.INVALID_DATA, "An exchange rate is negative")
                // The old app skips a zero rate, and any duplicate of a pair on a date.
                if (rate.signum() != 0) {
                    val new = BackupRate(required(attributes, "Date"), attributes.getValue("From"), attributes.getValue("To"), rate)
                    if (backup.rates.none { it.date == new.date && it.from == new.from && it.to == new.to }) backup.rates += new
                }
            }
            path == "transactions/transaction" -> startEntry(attributes, schedule = false)
            path == "schedules/scheduler" -> startEntry(attributes, schedule = true)
            parts.size == 3 && isEntry(parts) && parts[2] in ENTRY_TEXT -> text = StringBuilder()
            parts.size == 3 && isEntry(parts) && parts[2] == "transfer" -> row!!.transfer = readTransfer(attributes)
            parts.size == 4 && isEntry(parts) && parts[2] == "splits" && parts[3] == "split" -> row = BackupRow(amount(attributes.getValue("Amount"))).also { entry!!.splits += it }
            parts.size == 5 && isEntry(parts) && parts[2] == "splits" && parts[4] in SPLIT_TEXT -> text = StringBuilder()
            parts.size == 5 && isEntry(parts) && parts[2] == "splits" && parts[4] == "transfer" -> row!!.transfer = readTransfer(attributes)
            path == "budgets/budget" -> budget = BackupBudget(
                required(attributes, "Name"),
                attributes.getValue("Currency"),
                amount(attributes.getValue("Amount")),
                required(attributes, "Date"),
                attributes.getValue("Pattern"),
                attributes.getValue("Ends"),
            ).also(backup.budgets::add)
            path == "budgets/budget/description" -> text = StringBuilder()
            parts.size == 4 && parts[0] == "budgets" -> readElement(parts, attributes)?.let { budget!!.elements += it }
            path == "reports/report" -> report = BackupReport(
                required(attributes, "Name"),
                attributes.getValue("Type"),
                attributes.getValue("Period"),
                attributes.getValue("Sign"),
                attributes.getValue("Currency"),
            ).also(backup.reports::add)
            path == "reports/report/transfers" -> report!!.excludeTransfers = attributes.getValue("Exclude").equals("Y", ignoreCase = true)
            path == "reports/report/payees/payee" -> attributes.getValue("Name")?.let { report!!.textElements += it to "E" }
            path == "reports/report/currencies/currency" -> attributes.getValue("Code")?.let { report!!.textElements += it to "R" }
            parts.size == 4 && parts[0] == "reports" -> readElement(parts, attributes)?.let { report!!.elements += it }
        }
    }

    override fun onEnd(path: String) {
        val value = text?.toString()
        text = null
        val parts = path.split('/')
        when {
            path == "accounts/account/description" -> account!!.description = value
            path == "budgets/budget/description" -> budget!!.description = value
            parts.size == 3 && isEntry(parts) -> when (parts[2]) {
                "payee" -> entry!!.payee = value
                "skipped" -> if (entry!!.pattern != null) entry!!.skipped = value
                "category" -> entry!!.category = value
                "project" -> entry!!.project = value
                "memo" -> entry!!.memo = value
            }
            parts.size == 5 && isEntry(parts) && parts[2] == "splits" -> when (parts[4]) {
                "category" -> row!!.category = value
                "project" -> row!!.project = value
                "memo" -> row!!.memo = value
            }
            parts.size == 4 && isEntry(parts) && parts[3] == "split" -> row = entry
        }
    }

    private fun isEntry(parts: List<String>) =
        (parts[0] == "transactions" && parts[1] == "transaction") || (parts[0] == "schedules" && parts[1] == "scheduler")

    private fun startEntry(attributes: Attributes, schedule: Boolean) {
        val new = BackupEntry(
            account = required(attributes, "Account"),
            date = required(attributes, "Date"),
            amount = amount(attributes.getValue("Amount")),
            status = attributes.getValue("Status"),
            pattern = if (schedule) normalPattern(attributes) else null,
            ends = if (schedule) attributes.getValue("Ends") else null,
            notification = if (schedule) whole(attributes.getValue("Notification"), "notification") else null,
        )
        (if (schedule) backup.schedules else backup.transactions) += new
        entry = new
        row = new
    }

    /** Old backups keep the step apart, in `Step`, or leave it out and mean 1. */
    private fun normalPattern(attributes: Attributes): String {
        val pattern = attributes.getValue("Pattern") ?: fail(RefusalReason.INVALID_DATA, "A schedule has no pattern")
        return if (WITH_STEP.matches(pattern)) pattern else pattern + (attributes.getValue("Step") ?: "1")
    }

    private fun readTransfer(attributes: Attributes) = BackupTransfer(
        required(attributes, "Account"),
        attributes.getValue("Amount")?.let(::amount),
        attributes.getValue("Status"),
    )

    /** `parts` is like `budgets/budget/categories/category`. Other shapes are not elements. */
    private fun readElement(parts: List<String>, attributes: Attributes): BackupElement? {
        val code = when ("${parts[2]}/${parts[3]}") {
            "accounts/account" -> "A"
            "categories/category" -> "C"
            "projects/project" -> "P"
            else -> return null
        }
        val name = attributes.getValue("Name")
        if (name != null) {
            if (name.isEmpty()) fail(RefusalReason.INVALID_DATA, "An element has an empty name")
            return BackupElement(code, name, null, attributes.getValue("IncludeSubelements").equals("Y", ignoreCase = true))
        }
        return when (attributes.getValue("Type")?.lowercase()) {
            "transfer" -> BackupElement(code, null, -1, false)
            "none" -> BackupElement(code, null, 0, false)
            else -> fail(RefusalReason.INVALID_DATA, "An element has neither a name nor a known type")
        }
    }

    private companion object {
        const val OPAQUE = 0xFF000000.toInt()
        val WITH_STEP = Regex("(?i)([DM][0-9]+|W[0-9]+(|:.+))")
        val ENTRY_TEXT = setOf("payee", "skipped", "category", "project", "memo")
        val SPLIT_TEXT = setOf("category", "project", "memo")
    }
}
