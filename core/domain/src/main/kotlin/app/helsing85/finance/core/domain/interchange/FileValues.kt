package app.helsing85.finance.core.domain.interchange

import java.math.BigDecimal
import java.time.DateTimeException
import java.time.LocalDate

/**
 * A way of writing dates. [code] is a short name for settings; [example] shows it. The old app's eight export
 * formats, in its order.
 */
enum class DateStyle(val code: String, val example: String) {
    US_APOSTROPHE("MM/dd'yy", "12/31'26"),
    US_APOSTROPHE_DASH("MM-dd'yy", "12-31'26"),
    DAY_FIRST_SLASH("dd/MM/yy", "31/12/26"),
    DAY_FIRST_DASH("dd-MM-yy", "31-12-26"),
    ISO_SLASH("yyyy/MM/dd", "2026/12/31"),
    ISO("yyyy-MM-dd", "2026-12-31"),
    DOTTED("dd.MM'yyyy", "31.12'2026"),
    COMPACT("yyyyMMdd", "20261231"),
    ;

    fun format(date: LocalDate): String {
        fun two(n: Int) = "%02d".format(n)
        val yy = two(date.year % 100)
        val yyyy = "%04d".format(date.year)
        val mm = two(date.monthValue)
        val dd = two(date.dayOfMonth)
        return when (this) {
            US_APOSTROPHE -> "$mm/$dd'$yy"
            US_APOSTROPHE_DASH -> "$mm-$dd'$yy"
            DAY_FIRST_SLASH -> "$dd/$mm/$yy"
            DAY_FIRST_DASH -> "$dd-$mm-$yy"
            ISO_SLASH -> "$yyyy/$mm/$dd"
            ISO -> "$yyyy-$mm-$dd"
            DOTTED -> "$dd.$mm'$yyyy"
            COMPACT -> "$yyyy$mm$dd"
        }
    }
}

/**
 * Reads the dates of one file. As in the old app, one format holds for the whole file, and `1/2/26` is the 2nd of
 * January only with [usDates]. Unlike the old app, which kept the format of the first date and then read what it
 * could, the format must fit every date, or the file is refused. A two-digit year is the one within 80 years before
 * and 20 after [today], as Java's date parsing did for the old app.
 */
class DateReader(private val usDates: Boolean, private val today: LocalDate) {
    private val digit = "[0-9 ]?[0-9]"
    private val year = "([0-9 ]?[0-9]|[0-9]{4})"

    private inner class Shape(pattern: String, private val read: (List<String>) -> LocalDate?) {
        private val regex = Regex(pattern)

        fun parse(text: String): LocalDate? {
            val match = regex.matchEntire(text) ?: return null
            return try {
                read(match.groupValues.drop(1).map { it.trim() })
            } catch (_: DateTimeException) {
                null
            } catch (_: NumberFormatException) {
                null
            }
        }
    }

    /** A two-digit year falls after the day 80 years before [today], as Java's date parsing put it. */
    private fun date(y: String, m: String, d: String): LocalDate {
        val month = m.toInt()
        val day = d.toInt()
        if (y.length > 2) return LocalDate.of(y.toInt(), month, day)
        val earliest = today.minusYears(80)
        val inCentury = LocalDate.of(earliest.year - earliest.year % 100 + y.toInt(), month, day)
        return if (inCentury <= earliest) inCentury.plusYears(100) else inCentury
    }

    private val shapes: List<Shape> = listOf(
        Shape("($digit)/($digit)'$year") { (m, d, y) -> date(y, m, d) },
        Shape("($digit)-($digit)'$year") { (m, d, y) -> date(y, m, d) },
        if (usDates) Shape("($digit)/($digit)/$year") { (m, d, y) -> date(y, m, d) } else Shape("($digit)/($digit)/$year") { (d, m, y) -> date(y, m, d) },
        if (usDates) Shape("($digit)-($digit)-$year") { (m, d, y) -> date(y, m, d) } else Shape("($digit)-($digit)-$year") { (d, m, y) -> date(y, m, d) },
        Shape("([0-9]{4})/($digit)/($digit)") { (y, m, d) -> date(y, m, d) },
        Shape("([0-9]{4})-($digit)-($digit)") { (y, m, d) -> date(y, m, d) },
        Shape("($digit)\\.($digit)'([0-9]{4})") { (d, m, y) -> date(y, m, d) },
        Shape("([0-9]{4})([0-9]{2})([0-9]{2})") { (y, m, d) -> date(y, m, d) },
    )

    /**
     * Reads all of [texts] with the first format that fits each of them. Returns the dates in the same order, or the
     * index of the first text no format fits when there is none for all.
     */
    fun readAll(texts: List<String>): Result<List<LocalDate>> {
        if (texts.isEmpty()) return Result.success(emptyList())
        for (shape in shapes) {
            val dates = texts.map { shape.parse(it.trim()) ?: continue }
            if (dates.size == texts.size) return Result.success(dates)
        }
        return Result.failure(UnreadableValue(oddOneOut(texts.map { it.trim() }, shapes.map { shape -> { text: String -> shape.parse(text) } })))
    }
}

/** The value at [index] could not be read in a way that fits the whole file. */
class UnreadableValue(val index: Int) : Exception()

/**
 * Which of [texts] to name when no one of [formats] reads them all: the first that no format reads, or else the first
 * that the format most of them agree on cannot read; on a tie, the format of the first value wins, as the old app
 * kept the format of the first value. So `-5.00` then `-12.345` names `-12.345`, which reads only as twelve
 * thousand.
 */
internal fun oddOneOut(texts: List<String>, formats: List<(String) -> Any?>): Int {
    val unreadable = texts.indexOfFirst { text -> formats.none { it(text) != null } }
    if (unreadable >= 0) return unreadable
    val agreed = formats.maxWith(compareBy({ format -> texts.count { format(it) != null } }, { format -> if (format(texts[0]) != null) 1 else 0 }))
    return texts.indexOfFirst { agreed(it) == null }.coerceAtLeast(0)
}

/**
 * Reads the amounts of one file. One grouping and decimal separator hold for the whole file, chosen as the first of the
 * old app's six (`,`/`.`, `'`/`.`, space/`.`, `.`/`,`, `'`/`,`, space/`,`) under which every amount reads. Digits
 * may be grouped by threes or not grouped, and there are at most two decimals, as in the old app.
 */
object AmountReader {
    private val separators = listOf(',' to '.', '\'' to '.', ' ' to '.', '.' to ',', '\'' to ',', ' ' to ',')

    private fun regex(grouping: Char, decimal: Char): Regex {
        val g = if (grouping == ' ') "[ \\u00A0]" else Regex.escape(grouping.toString())
        return Regex("""([-+]?)([0-9]+|[0-9]{1,3}(?:$g[0-9]{3})+)(?:${Regex.escape(decimal.toString())}([0-9]{1,2}))?""")
    }

    private val formats = separators.map { (g, d) -> regex(g, d) }

    private fun parse(format: Regex, text: String): BigDecimal? {
        val match = format.matchEntire(text) ?: return null
        val (sign, whole, fraction) = match.destructured
        val digits = whole.filter(Char::isDigit) + if (fraction.isEmpty()) "" else ".$fraction"
        val value = BigDecimal(digits)
        return if (sign == "-") value.negate() else value
    }

    fun readAll(texts: List<String>): Result<List<BigDecimal>> {
        val cleaned = texts.map { it.trim() }
        for (format in formats) {
            val amounts = cleaned.map { parse(format, it) ?: continue }
            if (amounts.size == cleaned.size) return Result.success(amounts)
        }
        return Result.failure(UnreadableValue(oddOneOut(cleaned, formats.map { format -> { text: String -> parse(format, text) } })))
    }
}
