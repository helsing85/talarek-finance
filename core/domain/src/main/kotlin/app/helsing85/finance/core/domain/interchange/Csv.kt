package app.helsing85.finance.core.domain.interchange

import app.helsing85.finance.core.model.TransactionStatus
import java.math.BigDecimal
import java.time.LocalDate

/** The CSV columns, in the order the old app writes them. */
enum class CsvColumn(val header: String) {
    ACCOUNT("Account"),
    DATE("Date"),
    AMOUNT("Amount"),
    AMOUNT_TO("AmountTo"),
    STATUS("Status"),
    STATUS_TO("StatusTo"),
    PAYEE("Payee"),
    CATEGORY("Category"),
    PROJECT("Project"),
    MEMO("Memo"),
}

/** The old app's CSV layout, which it reads and writes alike. */
object CsvFormat {
    /**
     * Writes [transactions], which must all name their account, one line each, or one per split line. Dates are
     * `yyyy-MM-dd` and amounts plain decimals with a point and at least two places, as in the old app.
     */
    fun write(transactions: List<FileTransaction>): String = buildString {
        line(CsvColumn.entries.map { it.header })
        for (t in transactions) {
            val account = requireNotNull(t.account) { "A CSV line needs an account" }
            val lines = t.lines.ifEmpty {
                listOf(FileLine(t.amount, t.category, t.project, t.memo, t.transferAccount, t.amountTo, t.statusTo))
            }
            for (l in lines) {
                line(
                    listOf(
                        account,
                        DateStyle.ISO.format(t.date),
                        plain(l.amount),
                        l.amountTo?.let(::plain).orEmpty(),
                        t.status.code,
                        l.statusTo?.code.orEmpty(),
                        t.payee.orEmpty(),
                        l.transferAccount?.let { "[$it]" } ?: l.category.orEmpty(),
                        l.project.orEmpty(),
                        l.memo.orEmpty(),
                    ),
                )
            }
        }
    }

    private fun StringBuilder.line(fields: List<String>) {
        fields.joinTo(this, ",") { quote(it) }
        append('\n')
    }

    private fun quote(field: String): String =
        if (field.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + field.replace("\"", "\"\"") + "\"" else field

    internal fun plain(amount: BigDecimal): String = amount.setScale(maxOf(2, amount.scale())).toPlainString()

    /**
     * Reads a CSV file as the old app does: a header naming the columns in any order and case, of which `Date` and
     * `Amount` are needed and unknown ones are ignored; consecutive lines with the same account, date, non-empty payee
     * and status make one split, whose own memo is dropped. Blank lines are passed over.
     */
    fun read(text: String, usDates: Boolean, today: LocalDate): ReadResult {
        val records = when (val split = records(text.removePrefix("\uFEFF"))) {
            is Records.Refused -> return ReadResult.Refused(split.problem)
            is Records.Read -> split.records
        }
        val header = records.firstOrNull() ?: return ReadResult.Refused(FileProblem(0, FileProblem.Kind.MISSING_COLUMNS))
        val columns = header.fields.map { name -> CsvColumn.entries.firstOrNull { it.header.equals(name.trim(), ignoreCase = true) } }
        if (CsvColumn.DATE !in columns || CsvColumn.AMOUNT !in columns) {
            return ReadResult.Refused(FileProblem(header.line, FileProblem.Kind.MISSING_COLUMNS))
        }

        class Row(val line: Int, val values: Map<CsvColumn, String>) {
            operator fun get(column: CsvColumn): String? = values[column]?.takeIf { it.isNotEmpty() }
        }
        val rows = records.drop(1).map { record ->
            if (record.fields.size != columns.size) return ReadResult.Refused(FileProblem(record.line, FileProblem.Kind.WRONG_FIELD_COUNT))
            val values = buildMap { columns.forEachIndexed { i, column -> if (column != null) put(column, record.fields[i]) } }
            Row(record.line, values).also {
                if (it[CsvColumn.DATE] == null) return ReadResult.Refused(FileProblem(record.line, FileProblem.Kind.EMPTY_DATE))
                if (it[CsvColumn.AMOUNT] == null) return ReadResult.Refused(FileProblem(record.line, FileProblem.Kind.EMPTY_AMOUNT))
            }
        }

        val dates = DateReader(usDates, today).readAll(rows.map { it[CsvColumn.DATE]!! }).getOrElse { failure ->
            val row = rows[(failure as UnreadableValue).index]
            return ReadResult.Refused(FileProblem(row.line, FileProblem.Kind.UNKNOWN_DATE, row[CsvColumn.DATE]!!))
        }
        // Both amount columns share one format.
        class AmountText(val row: Int, val to: Boolean, val text: String)
        val amountTexts = rows.flatMapIndexed { i, row ->
            listOfNotNull(AmountText(i, false, row[CsvColumn.AMOUNT]!!), row[CsvColumn.AMOUNT_TO]?.let { AmountText(i, true, it) })
        }
        val amounts = AmountReader.readAll(amountTexts.map { it.text }).getOrElse { failure ->
            val bad = amountTexts[(failure as UnreadableValue).index]
            return ReadResult.Refused(FileProblem(rows[bad.row].line, FileProblem.Kind.UNKNOWN_AMOUNT, bad.text))
        }
        val read = amountTexts.indices.associate { (amountTexts[it].row to amountTexts[it].to) to amounts[it] }

        val transactions = mutableListOf<FileTransaction>()
        rows.forEachIndexed { i, row ->
            fun amount(to: Boolean) = read[i to to]
            val category = row[CsvColumn.CATEGORY]
            val transfer = category?.takeIf { it.length >= 2 && it.startsWith("[") && it.endsWith("]") }?.let { it.substring(1, it.length - 1) }
            val line = FileLine(
                amount = amount(false)!!,
                category = if (transfer == null) category else null,
                project = row[CsvColumn.PROJECT],
                memo = row[CsvColumn.MEMO],
                transferAccount = transfer,
                amountTo = amount(true),
                statusTo = row[CsvColumn.STATUS_TO]?.let(::statusOf) ?: if (transfer != null) TransactionStatus.UNRECONCILED else null,
            )
            val account = row[CsvColumn.ACCOUNT]
            val payee = row[CsvColumn.PAYEE]
            val status = statusOf(row[CsvColumn.STATUS])
            val previous = transactions.lastOrNull()
            if (previous != null && payee != null && previous.account == account && previous.date == dates[i] &&
                previous.payee.equals(payee, ignoreCase = true) && previous.status == status
            ) {
                val lines = previous.lines.ifEmpty {
                    listOf(FileLine(previous.amount, previous.category, previous.project, previous.memo, previous.transferAccount, previous.amountTo, previous.statusTo))
                } + line
                transactions[transactions.size - 1] = previous.copy(
                    amount = lines.fold(BigDecimal.ZERO) { sum, l -> sum + l.amount },
                    memo = null, category = null, project = null, transferAccount = null, amountTo = null, statusTo = null,
                    lines = lines,
                )
            } else {
                transactions += FileTransaction(
                    account = account,
                    date = dates[i],
                    amount = line.amount,
                    payee = payee,
                    memo = line.memo,
                    status = status,
                    category = line.category,
                    project = line.project,
                    transferAccount = line.transferAccount,
                    amountTo = line.amountTo,
                    statusTo = line.statusTo,
                    lineNumber = row.line,
                )
            }
        }
        return ReadResult.Read(FileContents(transactions = transactions))
    }

    private class Record(val line: Int, val fields: List<String>)

    private sealed interface Records {
        class Read(val records: List<Record>) : Records
        class Refused(val problem: FileProblem) : Records
    }

    /** Splits [text] into records of fields: commas between fields, quotes around fields holding them or line breaks. */
    private fun records(text: String): Records {
        val records = mutableListOf<Record>()
        var fields = mutableListOf<String>()
        val field = StringBuilder()
        var line = 1
        var start = 1
        var quoted = false
        var i = 0
        fun endRecord() {
            fields += field.toString()
            field.clear()
            if (!(fields.size == 1 && fields[0].isBlank())) records += Record(start, fields)
            fields = mutableListOf()
        }
        while (i < text.length) {
            val c = text[i]
            when {
                quoted && c == '"' && i + 1 < text.length && text[i + 1] == '"' -> { field.append('"'); i++ }
                quoted && c == '"' -> quoted = false
                quoted -> { if (c == '\n') line++; field.append(c) }
                c == '"' && field.isEmpty() -> quoted = true
                c == ',' -> { fields += field.toString(); field.clear() }
                c == '\r' && i + 1 < text.length && text[i + 1] == '\n' -> Unit
                c == '\n' || c == '\r' -> { endRecord(); line++; start = line }
                else -> field.append(c)
            }
            i++
        }
        if (quoted) return Records.Refused(FileProblem(start, FileProblem.Kind.UNCLOSED_QUOTE))
        if (field.isNotEmpty() || fields.isNotEmpty()) endRecord()
        return Records.Read(records)
    }
}
