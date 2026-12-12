package app.helsing85.finance.core.designsystem

import com.google.common.truth.Truth.assertThat
import java.math.BigDecimal
import org.junit.Test

class CalculatorMathTest {
    private fun eval(text: String) = CalculatorMath.evaluate(text)

    @Test
    fun `the four operations, times and divide first`() {
        assertThat(eval("12.50+7.50")).isEqualTo(BigDecimal("20.00"))
        assertThat(eval("100−30×2")).isEqualTo(BigDecimal("40"))
        assertThat(eval("100÷4+1")).isEqualTo(BigDecimal("26"))
        assertThat(eval("2×3×4")).isEqualTo(BigDecimal("24"))
        assertThat(eval("10−2−3")).isEqualTo(BigDecimal("5"))
    }

    @Test
    fun `either decimal separator and a leading minus`() {
        assertThat(eval("12,5×2")).isEqualTo(BigDecimal("25.0"))
        assertThat(eval("−5+8")).isEqualTo(BigDecimal("3"))
        assertThat(eval(",5+1")).isEqualTo(BigDecimal("1.5"))
    }

    @Test
    fun `exact decimals, no floating point`() {
        assertThat(eval("0.1+0.2")).isEqualTo(BigDecimal("0.3"))
        assertThat(CalculatorMath.rounded(eval("10÷3")!!, 2)).isEqualTo(BigDecimal("3.33"))
        assertThat(CalculatorMath.rounded(eval("2÷3")!!, 2)).isEqualTo(BigDecimal("0.67"))
    }

    @Test
    fun `unfinished or wrong input gives nothing`() {
        assertThat(eval("")).isNull()
        assertThat(eval("12+")).isNull()
        assertThat(eval("×3")).isNull()
        assertThat(eval("1.2.3")).isNull()
        assertThat(eval("5÷0")).isNull()
        assertThat(eval("5++3")).isNull()
    }
}
