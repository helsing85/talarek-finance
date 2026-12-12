package app.helsing85.finance.feature.reports

import app.helsing85.finance.core.model.TransactionStatus
import java.math.BigDecimal
import java.math.RoundingMode

/*
 * A report as CSV: comma-separated, one header line, quoted where needed (RFC 4180), UTF-8. Amounts are plain
 * decimals with a point and dates are ISO, so that any spreadsheet reads them the same in every language. Summaries
 * and the transactions list keep the old app's columns; the monthly analysis and cash flow, which it could not
 * export, get two columns each.
 */

private fun quote(value: String): String =
    if (value.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + value.replace("\"", "\"\"") + "\"" else value

private fun line(vararg values: String?): String = values.joinToString(",") { quote(it.orEmpty()) } + "\r\n"

private fun amount(minor: Long, exponent: Int): String = BigDecimal.valueOf(minor, exponent).toPlainString()

private fun statusText(status: TransactionStatus) = when (status) {
    TransactionStatus.UNRECONCILED -> ""
    TransactionStatus.CLEARED -> "Cleared"
    TransactionStatus.RECONCILED -> "Reconciled"
    TransactionStatus.VOID -> "Void"
}

/** [state]'s report as CSV text, or null before it has loaded. [labelText] gives the words for the app's labels. */
fun reportCsv(state: ReportUiState, labelText: (Label) -> String): String? {
    val exponent = state.exponent
    val text = StringBuilder()
    when (val body = state.body ?: return null) {
        is ReportBody.Summary -> {
            text.append(line("Name", "Percent", "Value"))
            body.rows.forEach { row ->
                val percent = BigDecimal(row.share * 100).setScale(2, RoundingMode.HALF_UP).toPlainString()
                text.append(line(labelText(row.label), percent, amount(row.totalMinor, exponent)))
            }
        }
        is ReportBody.Monthly -> {
            text.append(line("Month", "Value"))
            body.months.forEach { text.append(line(it.month.toString(), amount(it.totalMinor, exponent))) }
        }
        is ReportBody.CashFlow -> {
            text.append(line("Date", "Balance"))
            state.range?.let { text.append(line(it.start.minusDays(1).toString(), amount(body.openingMinor, exponent))) }
            body.points.forEach { (date, balance) -> text.append(line(date.toString(), amount(balance, exponent))) }
        }
        is ReportBody.Transactions -> {
            text.append(line("Account", "Date", "Payee", "Category", "Project", "Amount", "Status", "Memo"))
            body.lines.forEach { row ->
                val category = if (row.otherAccount != null) labelText(Label.Transfers) + ": " + row.otherAccount else row.category
                val payee = (row.title as? Label.Text)?.text
                text.append(line(row.account, row.date.toString(), payee, category, row.project, amount(row.amountMinor, exponent), statusText(row.status), row.memo))
            }
        }
    }
    return text.toString()
}

/**
 * A report export's file name, as in the old app: [base], then the report's dates if [withRange], then the moment of
 * the export if [now] is given, as in `Budget 2026-10-01_2026-10-31 2026-10-27_14-30-45.csv`, without characters that
 * file systems refuse.
 */
fun exportFileName(base: String, range: app.helsing85.finance.core.domain.report.DateRange?, withRange: Boolean, now: java.time.LocalDateTime?): String {
    val dates = range?.takeIf { withRange }?.let { " ${it.start}_${it.end}" }.orEmpty()
    val stamp = now?.let { " " + it.format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss")) }.orEmpty()
    return (base.trim() + dates + stamp).replace(Regex("""[\\/:*?"<>|]"""), "_") + ".csv"
}

/** A file name holding the report's name and dates, without characters that file systems refuse. */
fun reportFileName(title: String, state: ReportUiState): String {
    val range = state.range?.let { " ${it.start}_${it.end}" }.orEmpty()
    return (title + range).replace(Regex("""[\\/:*?"<>|]"""), "_") + ".csv"
}
