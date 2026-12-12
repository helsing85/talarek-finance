package app.helsing85.finance.feature.datatools

import app.helsing85.finance.core.domain.interchange.DateStyle
import app.helsing85.finance.core.platform.FileEncoding
import app.helsing85.finance.core.platform.FileFormat
import com.google.common.truth.Truth.assertThat
import java.time.LocalDate
import org.junit.Test

class FileChoicesTest {
    private val start = ExportForm.initial(LocalDate.of(2026, 11, 20))

    @Test
    fun `an export's choices come back, but not its dates`() {
        val used = start.copy(
            format = FileFormat.CSV, accounts = setOf(3, 1), dateStyle = DateStyle.entries.last(), decimalComma = true,
            transfersOnce = true, encoding = FileEncoding.CP1250, fileName = "Bank", withRange = false, withTime = true,
            from = LocalDate.of(2020, 1, 1), to = LocalDate.of(2020, 6, 30),
        )
        val text = FileChoices().withExport(used).encode()
        val again = FileChoices.decode(text)!!.applyTo(ExportForm.initial(LocalDate.of(2027, 2, 1)))
        assertThat(again).isEqualTo(used.copy(from = LocalDate.of(2027, 1, 1), to = LocalDate.of(2027, 12, 31)))
    }

    @Test
    fun `each format keeps its own import choices`() {
        val choices = FileChoices().withImport(FileFormat.CSV, ImportChoice(FileEncoding.CP1250.name, usDates = true))
        val again = FileChoices.decode(choices.encode())!!
        assertThat(again.importFor(FileFormat.CSV).encoding()).isEqualTo(FileEncoding.CP1250)
        assertThat(again.importFor(FileFormat.CSV).usDates).isTrue()
        assertThat(again.importFor(FileFormat.QIF)).isEqualTo(ImportChoice())
    }

    @Test
    fun `unreadable text gives nothing`() {
        assertThat(FileChoices.decode("not json")).isNull()
    }
}
