package app.helsing85.finance.feature.transactions

import app.helsing85.finance.core.database.SearchRow
import app.helsing85.finance.core.model.TransactionStatus
import com.google.common.truth.Truth.assertThat
import java.time.LocalDate
import org.junit.Test

class SearchTest {
    private fun row(
        id: Long,
        split: Long = 0,
        payee: String? = null,
        memo: String? = null,
        txnMemo: String? = null,
        category: String? = null,
        project: String? = null,
        amount: Long = -100,
        lines: Int = 0,
    ) = SearchRow(id, split, 1, "Checking", "PLN", 2, LocalDate.of(2026, 3, 15), amount, TransactionStatus.CLEARED, payee, memo, txnMemo, category, project, lines)

    private val rows = listOf(
        row(1, payee = "Sklep Łódź", memo = "Zakupy"),
        row(2, payee = "Corner shop", category = "Food:Snacks"),
        row(3, memo = "Weekly", project = "Home:Kitchen"),
        row(4, payee = "Mixed", memo = "Trip", lines = 2),
        row(4, 1, payee = "Mixed", memo = "lunch", txnMemo = "Trip", category = "Food:Meals"),
        row(4, 2, payee = "Mixed", memo = "second line trip", txnMemo = "Trip", category = "Fun"),
    )

    private fun found(query: String) = matches(hitsOf(rows), query).map { it.key }

    @Test
    fun `finds payee, memo, category and project without regard to case or diacritics`() {
        assertThat(found("lodz")).containsExactly("1 0")
        assertThat(found("ŁÓDŹ")).containsExactly("1 0")
        assertThat(found("ZAKUPY")).containsExactly("1 0")
        assertThat(found("snacks")).containsExactly("2 0")
        assertThat(found("kitchen")).containsExactly("3 0")
    }

    @Test
    fun `a payee finds the whole split, and what is inside a line finds that line`() {
        assertThat(found("mixed")).containsExactly("4 0")
        assertThat(found("lunch")).containsExactly("4 1")
        assertThat(found("fun")).containsExactly("4 2")
        assertThat(found("mixed lunch")).containsExactly("4 1")
        assertThat(found("mixed second")).containsExactly("4 2")
        // The transaction's memo finds the whole, and a line only where the line has it too.
        assertThat(found("trip")).containsExactly("4 0", "4 2").inOrder()
        assertThat(matches(hitsOf(rows), "mixed").single().kind).isEqualTo(LineKind.Split(2))
        val line = matches(hitsOf(rows), "lunch").single()
        assertThat(line.splitLine).isTrue()
        assertThat(line.payee).isEqualTo("Mixed")
        assertThat(line.memo).isEqualTo("lunch")
        assertThat(line.kind).isEqualTo(LineKind.Category("Food: Meals"))
    }

    @Test
    fun `a parent and child can be named together`() {
        assertThat(found("Food:Snacks")).containsExactly("2 0")
        assertThat(found("food: meals")).containsExactly("4 1")
        assertThat(found("food")).containsExactly("2 0", "4 1")
    }

    @Test
    fun `every word must match, in any order, and a percent sign means itself`() {
        assertThat(found("shop corner")).containsExactly("2 0")
        assertThat(found("corner zakupy")).isEmpty()
        assertThat(found("%")).isEmpty()
    }

    @Test
    fun `an account's search has its own rows and the lines that arrive there, as that account sees them`() {
        val all = listOf(
            row(1, payee = "Own"),
            row(2, payee = "Split", amount = -800, lines = 2),
            row(2, 1, payee = "Split", amount = -300, category = "Food"),
            row(2, 2, payee = "Split", amount = -500).copy(
                targetAccountId = 2, targetAccountName = "Savings", targetCurrencyCode = "EUR", targetExponent = 2,
                targetAmountMinor = 120, targetStatus = TransactionStatus.RECONCILED,
            ),
            row(3, payee = "Elsewhere").copy(accountId = 3, accountName = "Travel"),
        )
        val savings = hitsOf(all, accountId = 2)
        assertThat(savings.map { it.key }).containsExactly("2 2")
        with(savings.single()) {
            assertThat(amountMinor).isEqualTo(120)
            assertThat(currencyCode).isEqualTo("EUR")
            assertThat(status).isEqualTo(TransactionStatus.RECONCILED)
            assertThat(kind).isEqualTo(LineKind.TransferFrom("Checking"))
            assertThat(ownerAccountId).isEqualTo(1)
        }
        // There the line stands on its own, so its payee finds it.
        assertThat(matches(savings, "split").map { it.key }).containsExactly("2 2")
        val checking = hitsOf(all, accountId = 1)
        assertThat(checking.map { it.key }).containsExactly("1 0", "2 0", "2 1", "2 2").inOrder()
        assertThat(matches(checking, "split").map { it.key }).containsExactly("2 0")
        assertThat(checking.last().kind).isEqualTo(LineKind.TransferTo("Savings"))
        assertThat(checking.last().amountMinor).isEqualTo(-500)
        assertThat(hitsOf(all)).hasSize(5)
    }

    @Test
    fun `an empty search finds nothing rather than everything`() {
        assertThat(found("")).isEmpty()
        assertThat(found("   ")).isEmpty()
    }

    @Test
    fun `a split of one line shows as that line, but only the line matches its category`() {
        val one = listOf(
            row(5, payee = "Single", lines = 1).copy(oneLineCategoryName = "Food:Snacks", oneLineCategoryColor = 0x445566),
            row(5, 1, payee = "Single", category = "Food:Snacks"),
            row(6, payee = "Moving", lines = 1).copy(oneLineTargetName = "Savings"),
            row(7, payee = "Blank", lines = 1),
        )
        val hits = hitsOf(one).associateBy { it.key }
        assertThat(hits.getValue("5 0").kind).isEqualTo(LineKind.Category("Food: Snacks", 0x445566))
        assertThat(hits.getValue("6 0").kind).isEqualTo(LineKind.TransferTo("Savings"))
        assertThat(hits.getValue("7 0").kind).isEqualTo(LineKind.Uncategorized)
        assertThat(matches(hitsOf(one), "snacks").map { it.key }).containsExactly("5 1")
    }
}
