package app.helsing85.finance.core.domain.interchange

import app.helsing85.finance.core.model.TransactionStatus
import java.math.BigDecimal
import java.time.LocalDate

/** An account and its transactions for a QIF export, each seen from that account. [type] is the stored type code. */
data class QifAccount(val name: String, val type: String?, val transactions: List<FileTransaction>)

/** How a QIF file is written; the old app's export choices. */
data class QifOptions(
    val dateStyle: DateStyle = DateStyle.ISO,
    /** A comma before the decimals instead of a point. */
    val decimalComma: Boolean = false,
    /** Leave out the `!Account` definitions. */
    val withoutAccounts: Boolean = false,
    /** Write each transfer once, from the side that sends money: leave out the side with a positive amount. */
    val transfersOnce: Boolean = false,
)

/** The old app's QIF dialect, which it reads and writes alike. */
object QifFormat {
    /** Writes [accounts] as the old app does. Accounts without transactions are only defined. */
    fun write(accounts: List<QifAccount>, options: QifOptions = QifOptions()): String = buildString {
        fun line(text: String) = append(text).append('\n')
        fun amount(value: BigDecimal): String {
            val text = value.setScale(maxOf(2, value.scale())).toPlainString()
            return if (options.decimalComma) text.replace('.', ',') else text
        }
        fun target(category: String?, transfer: String?, project: String?): String {
            val first = transfer?.let { "[$it]" } ?: category.orEmpty()
            return if (project.isNullOrEmpty()) first else "$first/$project"
        }
        if (!options.withoutAccounts) {
            line("!Account")
            accounts.forEach { line("N${it.name}"); line("T${qifAccountType(it.type)}"); line("^") }
        }
        for (account in accounts) {
            val transactions = account.transactions.filter { t ->
                !(options.transfersOnce && t.lines.isEmpty() && t.transferAccount != null && t.amount.signum() >= 0)
            }
            if (transactions.isEmpty()) continue
            if (!options.withoutAccounts) {
                line("!Account")
                line("N${account.name}")
                line("T${qifAccountType(account.type)}")
                line("^")
            }
            line("!Type:${qifAccountType(account.type)}")
            for (t in transactions) {
                line("D${options.dateStyle.format(t.date)}")
                line("P${t.payee.orEmpty()}")
                t.memo?.let(::flatMemo)?.takeIf { it.isNotEmpty() }?.let { line("M$it") }
                line("U${amount(t.amount)}")
                line("T${amount(t.amount)}")
                if (t.lines.isEmpty()) target(t.category, t.transferAccount, t.project).takeIf { it.isNotEmpty() }?.let { line("L$it") }
                when (t.status) {
                    TransactionStatus.VOID -> line("C?")
                    TransactionStatus.RECONCILED -> line("CX")
                    TransactionStatus.CLEARED -> line("C*")
                    TransactionStatus.UNRECONCILED -> Unit
                }
                for (l in t.lines) {
                    target(l.category, l.transferAccount, l.project).takeIf { it.isNotEmpty() }?.let { line("S$it") }
                    l.memo?.let(::flatMemo)?.takeIf { it.isNotEmpty() }?.let { line("E$it") }
                    line("$${amount(l.amount)}")
                }
                line("^")
            }
        }
    }

    /** A memo on one line, as the old app writes it: line breaks with the commas and spaces around them become `, `. */
    fun flatMemo(memo: String): String = memo.trim().replace(Regex("""[\s,]*[\f\n]+\s*"""), ", ")

    private enum class Section { NONE, ACCOUNTS, CATEGORIES, CLASSES, TRANSACTIONS, OTHER }

    private val TRANSACTION_TYPES = Regex("""(?i)Type:\s*(Bank|Cash|CCard|Oth A|Oth L|Invst)""")

    /**
     * Reads a QIF file: account definitions (the last one chosen holds the transactions that follow), categories,
     * classes (projects) and transactions of the bank, cash, card, asset, liability and investment kinds. Sections of
     * other kinds are passed over. `L` and `S` take `Category/Project` or `[Account]/Project`.
     */
    fun read(text: String, usDates: Boolean, today: LocalDate): ReadResult {
        val accounts = mutableListOf<FileAccount>()
        val categories = mutableListOf<String>()
        val projects = mutableListOf<String>()

        class RawLine(var target: String? = null, var memo: String? = null, var amount: String? = null)
        class Raw(val line: Int, val account: String?) {
            var date: String? = null
            var amount: String? = null
            var payee: String? = null
            var memo: String? = null
            var target: String? = null
            var status: String? = null
            val lines = mutableListOf<RawLine>()
            var pending: RawLine? = null
        }
        val raws = mutableListOf<Raw>()

        var section = Section.NONE
        var account: String? = null
        var record = mutableListOf<Pair<Char, String>>()
        var recordStart = 0

        fun finish(lineNumber: Int): FileProblem? {
            if (record.isEmpty()) return null
            val fields = record
            record = mutableListOf()
            fun value(code: Char) = fields.lastOrNull { it.first == code }?.second?.takeIf { it.isNotEmpty() }
            when (section) {
                Section.ACCOUNTS -> {
                    val name = value('N') ?: return FileProblem(recordStart, FileProblem.Kind.INCOMPLETE)
                    // A second definition, as before each account's transactions, keeps what the first said.
                    val earlier = accounts.indexOfFirst { it.name == name }
                    val defined = FileAccount(name, accountTypeOfQif(value('T')), value('D') ?: accounts.getOrNull(earlier)?.description)
                    if (earlier < 0) accounts += defined else accounts[earlier] = defined
                    account = name
                }
                Section.CATEGORIES -> value('N')?.let { categories += it } ?: return FileProblem(recordStart, FileProblem.Kind.INCOMPLETE)
                Section.CLASSES -> value('N')?.let { projects += it } ?: return FileProblem(recordStart, FileProblem.Kind.INCOMPLETE)
                Section.TRANSACTIONS -> {
                    val raw = Raw(recordStart, account)
                    for ((code, value) in fields) {
                        when (code) {
                            'D' -> raw.date = value
                            'T' -> raw.amount = value
                            'U' -> if (raw.amount == null) raw.amount = value
                            'P' -> raw.payee = value
                            'M' -> raw.memo = if (raw.memo == null) value else raw.memo + "\n" + value
                            'L' -> raw.target = value
                            'C' -> raw.status = value
                            'S' -> RawLine(target = value).also { raw.lines += it; raw.pending = it }
                            'E' -> (raw.pending ?: RawLine().also { raw.lines += it; raw.pending = it }).memo = value
                            '$' -> {
                                (raw.pending ?: RawLine().also { raw.lines += it }).amount = value
                                raw.pending = null
                            }
                        }
                    }
                    if (raw.date.isNullOrBlank() || raw.amount.isNullOrBlank() || raw.lines.any { it.amount.isNullOrBlank() }) {
                        return FileProblem(recordStart, FileProblem.Kind.INCOMPLETE)
                    }
                    raws += raw
                }
                Section.NONE, Section.OTHER -> Unit
            }
            return null
        }

        val lines = text.removePrefix("﻿").split(Regex("\r\n|\r|\n"))
        for ((index, rawLine) in lines.withIndex()) {
            val number = index + 1
            val content = rawLine.trimEnd()
            if (content.isEmpty()) continue
            val code = content[0]
            val value = content.substring(1)
            when {
                code == '!' -> {
                    finish(number)?.let { return ReadResult.Refused(it) }
                    val header = value.trim()
                    section = when {
                        header.equals("Account", ignoreCase = true) -> Section.ACCOUNTS
                        header.equals("Type:Cat", ignoreCase = true) -> Section.CATEGORIES
                        header.equals("Type:Class", ignoreCase = true) -> Section.CLASSES
                        TRANSACTION_TYPES.matches(header) -> Section.TRANSACTIONS
                        header.startsWith("Option:", ignoreCase = true) || header.startsWith("Clear:", ignoreCase = true) -> section
                        else -> Section.OTHER
                    }
                }
                code == '^' -> finish(number)?.let { return ReadResult.Refused(it) }
                section == Section.NONE -> return ReadResult.Refused(FileProblem(number, FileProblem.Kind.UNKNOWN_LINE, content.take(40)))
                else -> {
                    if (record.isEmpty()) recordStart = number
                    record += code to value
                }
            }
        }
        finish(lines.size)?.let { return ReadResult.Refused(it) }

        val dates = DateReader(usDates, today).readAll(raws.map { it.date!! }).getOrElse { failure ->
            val raw = raws[(failure as UnreadableValue).index]
            return ReadResult.Refused(FileProblem(raw.line, FileProblem.Kind.UNKNOWN_DATE, raw.date!!))
        }
        val amountTexts = raws.flatMapIndexed { i, raw -> listOf(i to raw.amount!!) + raw.lines.map { i to it.amount!! } }
        val amounts = AmountReader.readAll(amountTexts.map { it.second }).getOrElse { failure ->
            val (i, value) = amountTexts[(failure as UnreadableValue).index]
            return ReadResult.Refused(FileProblem(raws[i].line, FileProblem.Kind.UNKNOWN_AMOUNT, value))
        }
        var next = 0
        val transactions = raws.mapIndexed { i, raw ->
            val amount = amounts[next++]
            val fileLines = raw.lines.map { l ->
                val (category, transfer, project) = target(l.target)
                FileLine(amounts[next++], category, project, l.memo, transfer, statusTo = transfer?.let { TransactionStatus.UNRECONCILED })
            }
            val (category, transfer, project) = target(raw.target)
            FileTransaction(
                account = raw.account,
                date = dates[i],
                amount = amount,
                payee = raw.payee?.takeIf { it.isNotEmpty() },
                memo = raw.memo,
                status = statusOf(raw.status),
                category = if (fileLines.isEmpty()) category else null,
                project = if (fileLines.isEmpty()) project else null,
                transferAccount = if (fileLines.isEmpty()) transfer else null,
                statusTo = if (fileLines.isEmpty() && transfer != null) TransactionStatus.UNRECONCILED else null,
                lines = fileLines,
                lineNumber = raw.line,
            )
        }
        return ReadResult.Read(FileContents(accounts, categories.distinct(), projects.distinct(), transactions))
    }

    /** `Category/Project` or `[Account]/Project` as category, transfer account and project; empty parts are none. */
    private fun target(text: String?): Triple<String?, String?, String?> {
        if (text.isNullOrEmpty()) return Triple(null, null, null)
        val slash = text.indexOf('/')
        val first = if (slash < 0) text else text.substring(0, slash)
        val project = if (slash < 0) null else text.substring(slash + 1).takeIf { it.isNotEmpty() }
        val transfer = first.takeIf { it.length >= 2 && it.startsWith("[") && it.endsWith("]") }?.let { it.substring(1, it.length - 1) }
        return Triple(if (transfer == null) first.takeIf { it.isNotEmpty() } else null, transfer, project)
    }
}
