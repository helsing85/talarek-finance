package app.helsing85.finance.core.designsystem

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

/**
 * The calculator's arithmetic, in exact decimals: + − × ÷ with × and ÷ before + and −, either decimal separator, and a
 * leading minus. Division keeps 16 significant digits; the result is rounded to a currency only when it is used.
 */
object CalculatorMath {
    const val PLUS = '+'
    const val MINUS = '−'
    const val TIMES = '×'
    const val DIVIDE = '÷'
    private val OPERATORS = setOf(PLUS, MINUS, TIMES, DIVIDE)

    fun isOperator(char: Char) = char in OPERATORS

    /** The value of [expression], or null when it is unfinished, malformed, or divides by zero. */
    fun evaluate(expression: String): BigDecimal? {
        val text = expression.filterNot { it.isWhitespace() }.replace('-', MINUS).replace('*', TIMES).replace('/', DIVIDE)
        if (text.isEmpty()) return null
        val numbers = mutableListOf<BigDecimal>()
        val operators = mutableListOf<Char>()
        var index = 0
        var expectNumber = true
        while (index < text.length) {
            val char = text[index]
            if (expectNumber) {
                var end = index
                if (text[end] == MINUS) end++ // a sign, only where a number is expected
                val start = end
                while (end < text.length && (text[end].isDigit() || text[end] == '.' || text[end] == ',')) end++
                if (end == start) return null
                val digits = text.substring(start, end).replace(',', '.')
                if (digits.count { it == '.' } > 1 || digits == ".") return null
                val number = BigDecimal(digits.let { if (it.startsWith('.')) "0$it" else it })
                numbers += if (text[index] == MINUS) number.negate() else number
                index = end
                expectNumber = false
            } else {
                if (char !in OPERATORS) return null
                operators += char
                index++
                expectNumber = true
            }
        }
        if (expectNumber) return null
        // × and ÷ first, left to right, then + and −.
        val terms = mutableListOf(numbers[0])
        val additive = mutableListOf<Char>()
        for (i in operators.indices) {
            val next = numbers[i + 1]
            when (operators[i]) {
                TIMES -> terms[terms.lastIndex] = terms.last().multiply(next)
                DIVIDE -> {
                    if (next.signum() == 0) return null
                    terms[terms.lastIndex] = terms.last().divide(next, MathContext.DECIMAL64)
                }
                else -> {
                    additive += operators[i]
                    terms += next
                }
            }
        }
        var result = terms[0]
        for (i in additive.indices) result = if (additive[i] == PLUS) result.add(terms[i + 1]) else result.subtract(terms[i + 1])
        return result
    }

    /** [value] rounded half up to [decimals] places, as the amount the calculator gives. */
    fun rounded(value: BigDecimal, decimals: Int): BigDecimal = value.setScale(decimals, RoundingMode.HALF_UP)
}
