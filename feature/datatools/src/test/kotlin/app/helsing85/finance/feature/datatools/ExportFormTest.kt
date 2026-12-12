package app.helsing85.finance.feature.datatools

import com.google.common.truth.Truth.assertThat
import java.time.LocalDate
import java.time.LocalDateTime
import org.junit.Test

class ExportFormTest {
    private val form = ExportForm.initial(LocalDate.of(2026, 11, 20)).copy(fileName = " Talarek Export ")
    private val now = LocalDateTime.of(2026, 11, 20, 19, 30, 12)

    @Test
    fun `the name starts without a date`() {
        assertThat(ExportForm.initial(LocalDate.of(2026, 11, 20)).fileName).isEqualTo("Talarek Export")
    }

    @Test
    fun `the dates and the moment follow the name only when asked`() {
        assertThat(form.copy(withRange = false).request(now).fileName).isEqualTo("Talarek Export")
        assertThat(form.request(now).fileName).isEqualTo("Talarek Export 2026-01-01_2026-12-31")
        assertThat(form.copy(withTime = true).request(now).fileName).isEqualTo("Talarek Export 2026-01-01_2026-12-31 2026-11-20_19-30-12")
        assertThat(form.copy(withRange = false, withTime = true).request(now).fileName).isEqualTo("Talarek Export 2026-11-20_19-30-12")
    }
}
