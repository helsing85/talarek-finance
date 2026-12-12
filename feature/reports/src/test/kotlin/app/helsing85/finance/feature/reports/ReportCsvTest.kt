package app.helsing85.finance.feature.reports

import app.helsing85.finance.core.domain.report.ReportType
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class ReportCsvTest {
    private fun csv(spec: ReportSpec) = reportCsv(SampleReports.state(spec)) { label ->
        when (label) {
            is Label.Text -> label.text
            else -> label.toString()
        }
    }!!.split("\r\n").filter { it.isNotEmpty() }

    @Test
    fun `a summary has a name, a percent and a plain value per group`() {
        val lines = csv(ReportSpec.of(ReportType.BY_CATEGORY))
        assertThat(lines.first()).isEqualTo("Name,Percent,Value")
        assertThat(lines[1]).isEqualTo("Salary,67.15,8450.00")
    }

    @Test
    fun `the transactions list keeps the old app's columns, quoting where needed`() {
        val lines = csv(ReportSpec.of(ReportType.TRANSACTIONS))
        assertThat(lines.first()).isEqualTo("Account,Date,Payee,Category,Project,Amount,Status,Memo")
        assertThat(lines[1]).isEqualTo("Checking,2026-03-01,Employer,Salary,,8450.00,Cleared,")
        assertThat(lines).contains("Checking,2026-03-10,Landlord,Home,Renovation,-2500.00,Cleared,")
        assertThat(lines).contains("Checking,2026-03-15,,Transfers: Savings,,-1000.00,Cleared,")
    }

    @Test
    fun `monthly and cash flow export their values`() {
        assertThat(csv(ReportSpec.of(ReportType.MONTHLY).copy(period = "C2026-01-01:2026-02-28")))
            .containsExactly("Month,Value", "2026-01,3737.63", "2026-02,3812.53").inOrder()
        val flow = csv(ReportSpec.of(ReportType.CASH_FLOW).copy(period = "C2026-03-01:2026-03-02", accounts = listOf(SampleReports.CHECKING)))
        assertThat(flow.first()).isEqualTo("Date,Balance")
        assertThat(flow[1]).startsWith("2026-02-28,")
        assertThat(flow).hasSize(3)
    }

    @Test
    fun `file names hold the dates and nothing a file system refuses`() {
        val state = SampleReports.state(ReportSpec.of(ReportType.BY_PAYEE))
        assertThat(reportFileName("Food: a/b", state)).isEqualTo("Food_ a_b 2026-03-01_2026-03-31.csv")
    }
}
