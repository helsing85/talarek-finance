package app.helsing85.finance.feature.transactions

import app.helsing85.finance.core.database.SearchRow
import app.helsing85.finance.core.model.TransactionStatus
import com.google.common.truth.Truth.assertThat
import java.time.LocalDate
import org.junit.Test

class SearchFilterTest {
    private val day = LocalDate.of(2026, 3, 15)
    private fun row(txn: Long, split: Long, payee: String?, memo: String?, category: Long?) =
        SearchRow(txn, split, 1, "Checking", "PLN", 2, day, -100, TransactionStatus.CLEARED, payee, memo, null, null, null, categoryId = category)

    private val hits = hitsOf(
        listOf(
            row(1, 0, "Corner shop", "Weekly", 5),
            row(2, 0, "Corner shop", null, null),
            row(2, 7, "Corner shop", "Weekly", 6),
            row(3, 0, "Corner shop ltd", "Weekly", null),
        ),
    )

    @Test
    fun `a payee shows its whole transactions, exactly`() {
        assertThat(filtered(hits, SearchFilter(payee = "Corner shop")).map { it.key }).containsExactly("1 0", "2 0").inOrder()
    }

    @Test
    fun `a memo shows its lines under one category`() {
        assertThat(filtered(hits, SearchFilter(memo = "Weekly", categoryId = 6)).map { it.key }).containsExactly("2 7")
        assertThat(filtered(hits, SearchFilter(memo = "Weekly", categoryId = null)).map { it.key }).containsExactly("3 0")
    }
}
