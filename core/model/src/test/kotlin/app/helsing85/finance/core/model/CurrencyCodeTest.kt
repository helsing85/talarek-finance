package app.helsing85.finance.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test

class CurrencyCodeTest {
    @Test
    fun `keeps a valid code`() {
        assertThat(CurrencyCode("PLN").value).isEqualTo("PLN")
    }

    @Test
    fun `rejects codes of the wrong shape`() {
        listOf("", "PL", "PLNX", "pln", "P1N", "PŁN").forEach { code ->
            assertThrows(IllegalArgumentException::class.java) { CurrencyCode(code) }
        }
    }
}
