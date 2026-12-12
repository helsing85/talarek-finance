package app.helsing85.finance.core.platform

import com.google.common.truth.Truth.assertThat
import java.time.Duration
import java.time.LocalDateTime
import java.time.LocalTime
import org.junit.Test

class ReminderTimingTest {
    private val eight = LocalTime.of(8, 0)

    @Test
    fun `the next run is later today, or tomorrow once the time has passed`() {
        assertThat(Reminders.delayUntil(eight, LocalDateTime.of(2026, 11, 10, 7, 30))).isEqualTo(Duration.ofMinutes(30))
        assertThat(Reminders.delayUntil(eight, LocalDateTime.of(2026, 11, 10, 8, 0))).isEqualTo(Duration.ofHours(24))
        assertThat(Reminders.delayUntil(eight, LocalDateTime.of(2026, 11, 10, 21, 0))).isEqualTo(Duration.ofHours(11))
    }
}
