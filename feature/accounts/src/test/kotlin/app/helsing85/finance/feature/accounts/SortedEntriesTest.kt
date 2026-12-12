package app.helsing85.finance.feature.accounts

import app.helsing85.finance.core.database.PayeeRow
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class SortedEntriesTest {
    // In name order, as the lists hand them over.
    private val rows = listOf(PayeeRow("Apple", 3), PayeeRow("Bakery", 3), PayeeRow("corner", 9))

    private fun names(byUse: Boolean, reversed: Boolean) =
        sortedEntries(rows, byUse, reversed, PayeeRow::name, PayeeRow::uses).map { it.name }

    @Test
    fun `by use puts the most used first, then goes by name`() {
        assertThat(names(byUse = true, reversed = false)).containsExactly("corner", "Apple", "Bakery").inOrder()
        assertThat(names(byUse = false, reversed = false)).containsExactly("Apple", "Bakery", "corner").inOrder()
    }

    @Test
    fun `reversed goes Z to A, or the least used first with equal uses still A to Z`() {
        assertThat(names(byUse = false, reversed = true)).containsExactly("corner", "Bakery", "Apple").inOrder()
        assertThat(names(byUse = true, reversed = true)).containsExactly("Apple", "Bakery", "corner").inOrder()
    }
}
