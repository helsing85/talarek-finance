package app.helsing85.finance.core.domain.security

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class AutolockTest {
    private val minute = 60_000L

    @Test
    fun `locks once the minutes have passed`() {
        val five = Autolock(5)
        assertThat(five.locksOnReturn(0, 5 * minute - 1)).isFalse()
        assertThat(five.locksOnReturn(0, 5 * minute)).isTrue()
    }

    @Test
    fun `at once and only at the start`() {
        assertThat(Autolock(Autolock.AT_ONCE).locksOnReturn(0, 0)).isTrue()
        assertThat(Autolock(Autolock.ONLY_AT_START).locksOnReturn(0, 1_000 * minute)).isFalse()
    }

    @Test
    fun `a clock turned back locks`() {
        assertThat(Autolock(30).locksOnReturn(10 * minute, 9 * minute)).isTrue()
    }
}
