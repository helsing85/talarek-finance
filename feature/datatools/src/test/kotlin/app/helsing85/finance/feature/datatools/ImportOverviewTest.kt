package app.helsing85.finance.feature.datatools

import app.helsing85.finance.core.domain.interchange.FileAccount
import app.helsing85.finance.core.domain.interchange.FileContents
import app.helsing85.finance.core.domain.interchange.FileLine
import app.helsing85.finance.core.domain.interchange.FileTransaction
import com.google.common.truth.Truth.assertThat
import java.math.BigDecimal
import java.time.LocalDate
import org.junit.Test

class ImportOverviewTest {
    private fun t(account: String?, day: Int, transfer: String? = null, lines: List<FileLine> = emptyList()) =
        FileTransaction(account, LocalDate.of(2026, 3, day), BigDecimal("-1.00"), transferAccount = transfer, lines = lines)

    private val contents = FileContents(
        accounts = listOf(FileAccount("Checking"), FileAccount("Holiday")),
        transactions = listOf(
            t("Checking", 9),
            t("checking ", 2, transfer = "Savings"),
            t("Holiday", 20, lines = listOf(FileLine(BigDecimal("-1.00"), transferAccount = "Trip"))),
        ) + (10..14).map { t("Checking", it) },
    )

    @Test
    fun `every account named once, from definitions, transactions, transfers and split lines`() {
        assertThat(namedAccounts(contents)).containsExactly("Checking", "Holiday", "Savings", "Trip").inOrder()
    }

    @Test
    fun `new accounts are those not here, ignoring case`() {
        assertThat(newAccounts(namedAccounts(contents), listOf("CHECKING", "Savings"))).containsExactly("Holiday", "Trip").inOrder()
    }

    @Test
    fun `the overview counts, spans the dates and shows the first transactions`() {
        val named = namedAccounts(contents)
        val overview = importOverview(contents, named, listOf("Holiday", "Trip"))
        assertThat(overview.count).isEqualTo(8)
        assertThat(overview.first).isEqualTo(LocalDate.of(2026, 3, 2))
        assertThat(overview.last).isEqualTo(LocalDate.of(2026, 3, 20))
        assertThat(overview.known).containsExactly("Checking", "Savings").inOrder()
        assertThat(overview.sample).hasSize(SAMPLE_SIZE)
        assertThat(overview.more).isEqualTo(3)
    }

    @Test
    fun `an empty file has no dates`() {
        val overview = importOverview(FileContents(), emptyList(), emptyList())
        assertThat(overview.first).isNull()
        assertThat(overview.more).isEqualTo(0)
    }
}
