package app.helsing85.finance.feature.accounts

import app.helsing85.finance.core.data.CatalogItem
import app.helsing85.finance.core.database.ExchangeRateEntity
import app.helsing85.finance.core.database.PayeeRow
import app.helsing85.finance.core.model.Currency
import app.helsing85.finance.core.model.CurrencyCode
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class CatalogLogicTest {
    private val pln = Currency(CurrencyCode("PLN"), 2)

    @Test
    fun `children follow their parents, and an orphan still shows`() {
        val rows = inTreeOrder(
            listOf(
                CatalogItem(1, null, "b"),
                CatalogItem(2, 1, "Z"),
                CatalogItem(3, 1, "a"),
                CatalogItem(4, null, "A"),
                CatalogItem(5, 99, "Orphan"),
            ),
        )
        assertThat(rows.map { it.name }).containsExactly("A", "b", "a", "Z", "Orphan").inOrder()
    }

    @Test
    fun `children show only under an open parent, and an orphan always shows`() {
        val rows = listOf(CatalogRow(1, "Top"), CatalogRow(2, "Child", parentId = 1), CatalogRow(3, "Other"), CatalogRow(4, "Orphan", parentId = 99))
        assertThat(visibleRows(rows, emptyList()).map { it.id }).containsExactly(1L, 3L, 4L).inOrder()
        assertThat(visibleRows(rows, listOf(1L)).map { it.id }).containsExactly(1L, 2L, 3L, 4L).inOrder()
    }

    @Test
    fun `an opening amount may be empty, negative or positive, and is never guessed`() {
        assertThat(parseOpening("", pln)).isEqualTo(0)
        assertThat(parseOpening("12,50", pln)).isEqualTo(1250)
        assertThat(parseOpening(" -12.50", pln)).isEqualTo(-1250)
        assertThat(parseOpening("−12.50", pln)).isEqualTo(-1250)
        assertThat(parseOpening("-", pln)).isNull()
        assertThat(parseOpening("--5", pln)).isNull()
        assertThat(parseOpening("1,234", pln)).isNull()
    }

    @Test
    fun `payees filter as searches do and sort by name ignoring case`() {
        val payees = listOf(PayeeRow("Żabka", 3), PayeeRow("bakery", 1), PayeeRow("Apteka Łódź", 2))
        assertThat(filterPayees(payees, "").map { it.name }).containsExactly("Apteka Łódź", "bakery", "Żabka").inOrder()
        assertThat(filterPayees(payees, " LODZ ").map { it.name }).containsExactly("Apteka Łódź")
        assertThat(filterPayees(payees, "zab").map { it.name }).containsExactly("Żabka")
    }

    @Test
    fun `rates group by stored direction, pairs in code order and rates newest first`() {
        fun rate(id: Long, day: Int, from: String, to: String, rate: String) =
            ExchangeRateEntity(id, java.time.LocalDate.of(2026, 1, day), from, to, java.math.BigDecimal(rate))
        val grouped = groupRates(listOf(rate(1, 1, "USD", "PLN", "3.9"), rate(2, 3, "EUR", "PLN", "4.3"), rate(3, 2, "EUR", "PLN", "4.2500"), rate(4, 2, "PLN", "EUR", "0.23")))
        assertThat(grouped.keys).containsExactly(RatePair("EUR", "PLN"), RatePair("PLN", "EUR"), RatePair("USD", "PLN")).inOrder()
        assertThat(grouped.getValue(RatePair("EUR", "PLN")).map { it.rate }).containsExactly("4.3", "4.2500").inOrder()
    }

    @Test
    fun `used currencies come first, once each`() {
        assertThat(currencyOrder(listOf("CHF", "EUR", "PLN", "USD"), listOf("PLN", "EUR", "PLN"))).containsExactly("PLN", "EUR", "CHF", "USD").inOrder()
    }

    @Test
    fun `select all marks the tab's rates, or unmarks them when all are marked`() {
        assertThat(toggleAll(setOf(9L), listOf(1L, 2L))).containsExactly(9L, 1L, 2L)
        assertThat(toggleAll(setOf(1L, 9L), listOf(1L, 2L))).containsExactly(9L, 1L, 2L)
        assertThat(toggleAll(setOf(1L, 2L, 9L), listOf(1L, 2L))).containsExactly(9L)
    }
}
