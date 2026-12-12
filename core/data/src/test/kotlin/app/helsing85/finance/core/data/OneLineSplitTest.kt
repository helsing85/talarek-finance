package app.helsing85.finance.core.data

import androidx.room3.Room
import app.helsing85.finance.core.database.AccountEntity
import app.helsing85.finance.core.database.CategoryEntity
import app.helsing85.finance.core.database.CurrencyEntity
import app.helsing85.finance.core.database.SplitEntity
import app.helsing85.finance.core.database.TalarekDatabase
import app.helsing85.finance.core.database.TransferEntity
import app.helsing85.finance.core.database.TxnEntity
import app.helsing85.finance.core.database.talarekDefaults
import app.helsing85.finance.core.model.TransactionStatus.CLEARED
import com.google.common.truth.Truth.assertThat
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** A split of one line shows as that line on the account's list and in search; two lines still show as a split. */
class OneLineSplitTest {
    @get:Rule val folder = TemporaryFolder()

    @Test
    fun `a one-line split shows its line's category or transfer`() = runBlocking<Unit> {
        val file = File(folder.root, "test.db")
        val holder = DatabaseHolder(Dispatchers.IO) { Room.databaseBuilder<TalarekDatabase>(file.path).talarekDefaults().build() }
        val day = LocalDate.of(2026, 3, 15)
        holder.withDatabase { db ->
            val dao = db.ledgerDao()
            dao.upsert(CurrencyEntity("PLN", 2))
            dao.insert(AccountEntity(id = 1, name = "A", type = "Bank", currencyCode = "PLN"))
            dao.insert(AccountEntity(id = 2, name = "B", type = "Bank", currencyCode = "PLN"))
            dao.insert(CategoryEntity(id = 1, name = "Food", color = 0x112233))
            dao.insert(CategoryEntity(id = 2, parentId = 1, name = "Snacks", color = 0x445566))
            // One line with a category.
            dao.insert(TxnEntity(id = 1, date = day, accountId = 1, amountMinor = -10, status = CLEARED))
            dao.insert(SplitEntity(id = 11, txnId = 1, categoryId = 2, amountMinor = -10))
            // One line that is a transfer.
            dao.insert(TxnEntity(id = 2, date = day.plusDays(1), accountId = 1, amountMinor = -20, status = CLEARED))
            dao.insert(SplitEntity(id = 21, txnId = 2, amountMinor = -20))
            dao.insert(TransferEntity(txnId = 2, splitId = 21, targetAccountId = 2, targetAmountMinor = 20, status = CLEARED))
            // Two lines.
            dao.insert(TxnEntity(id = 3, date = day.plusDays(2), accountId = 1, amountMinor = -30, status = CLEARED))
            dao.insert(SplitEntity(id = 31, txnId = 3, categoryId = 1, amountMinor = -10))
            dao.insert(SplitEntity(id = 32, txnId = 3, categoryId = 2, amountMinor = -20))
        }
        holder.ensureOpen()
        val repository = LedgerRepository(holder)

        val ledger = repository.ledger(1).first().filter { !it.isIncoming }.associateBy { it.txnId }
        assertThat(listOf(ledger.getValue(1).categoryParentName, ledger.getValue(1).categoryName, ledger.getValue(1).categoryColor))
            .containsExactly("Food", "Snacks", 0x445566).inOrder()
        assertThat(ledger.getValue(1).otherAccountName).isNull()
        assertThat(ledger.getValue(2).otherAccountName).isEqualTo("B")
        assertThat(ledger.getValue(3).categoryName).isNull()
        assertThat(ledger.getValue(3).splitCount).isEqualTo(2)
        // The other account still sees the arriving transfer once.
        assertThat(repository.ledger(2).first().map { it.txnId }).containsExactly(2L)

        val wholes = repository.searchRows().first().filter { it.splitId == 0L }.associateBy { it.txnId }
        assertThat(wholes.getValue(1).oneLineCategoryName).isEqualTo("Food:Snacks")
        assertThat(wholes.getValue(1).oneLineCategoryColor).isEqualTo(0x445566)
        // Display only: the whole row still matches nothing of its line's, and does not arrive anywhere.
        assertThat(wholes.getValue(1).categoryName).isNull()
        assertThat(wholes.getValue(2).oneLineTargetName).isEqualTo("B")
        assertThat(wholes.getValue(2).targetAccountId).isNull()
        assertThat(wholes.getValue(3).oneLineCategoryName).isNull()
        assertThat(wholes.getValue(3).oneLineTargetName).isNull()
        holder.database.value?.close()
    }
}
