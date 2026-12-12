package app.helsing85.finance.feature.accounts

import app.helsing85.finance.core.database.MemoRow
import app.helsing85.finance.core.database.PayeeRow
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class EntryListTest {
    private val payees = listOf(PayeeRow("Bakery", 12), PayeeRow("Corner Shop", 31), PayeeRow("Corner shop ltd", 2), PayeeRow("Landlord", 1))

    private fun payeeList() = EntryList(PayeeRow::name, PayeeRow::name, PayeeRow::uses, ::filterPayees) { it.size > 1 }

    private val memos = listOf(
        MemoRow("Bread", 1, "Food", null, 24),
        MemoRow("Bread", null, null, null, 2),
        MemoRow("Rent", 2, "Home", null, 12),
    )

    private fun memoList() = EntryList({ it.key }, MemoRow::name, MemoRow::uses, ::filterMemos) { rows -> rows.map { it.name }.distinct().size > 1 }

    @Test
    fun `choosing starts empty, toggles, and ends`() {
        val list = payeeList()
        assertThat(list.selected.value).isNull()
        list.toggle("Bakery")
        assertThat(list.selected.value).isNull()
        list.start()
        list.toggle("Bakery")
        list.toggle("Landlord")
        list.toggle("Bakery")
        assertThat(list.selected.value).containsExactly("Landlord")
        list.stop()
        assertThat(list.selected.value).isNull()
    }

    @Test
    fun `merging asks with the most used first, and taking it ends the choice`() {
        val list = payeeList()
        list.start()
        list.toggle("Corner shop ltd")
        list.toggle("Corner Shop")
        list.askToMerge(payees)
        assertThat(list.merging.value!!.map { it.name }).containsExactly("Corner Shop", "Corner shop ltd").inOrder()
        assertThat(list.takeMerge()!!.map { it.name }).containsExactly("Corner Shop", "Corner shop ltd").inOrder()
        assertThat(list.merging.value).isNull()
        assertThat(list.selected.value).isNull()
        assertThat(list.takeMerge()).isNull()
    }

    @Test
    fun `one row chosen is no merge, and cancelling keeps the choice`() {
        val list = payeeList()
        list.start()
        list.toggle("Bakery")
        list.askToMerge(payees)
        assertThat(list.merging.value).isNull()
        list.toggle("Landlord")
        list.askToMerge(payees)
        assertThat(list.merging.value).isNotNull()
        list.cancelMerge()
        assertThat(list.merging.value).isNull()
        assertThat(list.selected.value).containsExactly("Bakery", "Landlord")
    }

    @Test
    fun `memos of one text in two categories are no merge, and two texts are`() {
        val list = memoList()
        list.start()
        list.toggle(memos[0].key)
        list.toggle(memos[1].key)
        list.askToMerge(memos)
        assertThat(list.merging.value).isNull()
        list.toggle(memos[2].key)
        list.askToMerge(memos)
        assertThat(list.merging.value!!.map { it.uses }).containsExactly(24, 12, 2).inOrder()
    }

    @Test
    fun `the state filters and orders the rows`() {
        val list = payeeList()
        assertThat(list.state(payees, "corner", null, null, byUse = false, reversed = false).rows.map { it.name })
            .containsExactly("Corner Shop", "Corner shop ltd").inOrder()
        assertThat(list.state(payees, "", null, null, byUse = true, reversed = false).rows.map { it.name })
            .containsExactly("Corner Shop", "Bakery", "Corner shop ltd", "Landlord").inOrder()
        assertThat(list.state(payees, "", null, null, byUse = false, reversed = true).rows.map { it.name })
            .containsExactly("Landlord", "Corner shop ltd", "Corner Shop", "Bakery").inOrder()
        val memoState = memoList().state(memos, "home", setOf("x"), null, byUse = false, reversed = false)
        assertThat(memoState.rows.map { it.name }).containsExactly("Rent")
        assertThat(memoState.selected).containsExactly("x")
        assertThat(memoState.loading).isFalse()
    }
}
