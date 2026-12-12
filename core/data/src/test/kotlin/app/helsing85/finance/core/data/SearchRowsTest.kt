package app.helsing85.finance.core.data

import androidx.room3.Room
import app.helsing85.finance.core.database.AccountEntity
import app.helsing85.finance.core.database.CategoryEntity
import app.helsing85.finance.core.database.CurrencyEntity
import app.helsing85.finance.core.database.ProjectEntity
import app.helsing85.finance.core.database.SplitEntity
import app.helsing85.finance.core.database.TalarekDatabase
import app.helsing85.finance.core.database.TransferEntity
import app.helsing85.finance.core.database.TxnEntity
import app.helsing85.finance.core.database.talarekDefaults
import app.helsing85.finance.core.model.TransactionStatus
import com.google.common.truth.Truth.assertThat
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SearchRowsTest {
    @get:Rule val folder = TemporaryFolder()

    @Test
    fun `a split gives a row for the whole and one per line, with its own transfer`() = runBlocking<Unit> {
        val file = File(folder.root, "test.db")
        val holder = DatabaseHolder(Dispatchers.IO) { Room.databaseBuilder<TalarekDatabase>(file.path).talarekDefaults().build() }
        val day = LocalDate.of(2026, 3, 15)
        holder.withDatabase { db ->
            val dao = db.ledgerDao()
            dao.upsert(CurrencyEntity("PLN", 2))
            dao.insert(AccountEntity(id = 1, name = "A", type = "Bank", currencyCode = "PLN"))
            dao.insert(CategoryEntity(id = 1, name = "Food", color = 0))
            dao.insert(CategoryEntity(id = 2, parentId = 1, name = "Snacks", color = 0))
            db.catalogDao().insert(ProjectEntity(id = 1, name = "Home"))
            db.catalogDao().insert(ProjectEntity(id = 2, parentId = 1, name = "Kitchen"))
            dao.insert(TxnEntity(id = 1, date = day, accountId = 1, categoryId = 2, projectId = 2, payee = "P", amountMinor = -5, memo = "M", status = TransactionStatus.CLEARED))
            dao.insert(TxnEntity(id = 2, date = day.plusDays(1), accountId = 1, amountMinor = -30, status = TransactionStatus.VOID))
            dao.insert(SplitEntity(id = 7, txnId = 2, categoryId = 2, amountMinor = -10, memo = "first"))
            dao.insert(SplitEntity(id = 8, txnId = 2, projectId = 2, amountMinor = -20))
            dao.insert(AccountEntity(id = 2, name = "B", type = "Bank", currencyCode = "PLN"))
            dao.insert(TransferEntity(txnId = 2, splitId = 8, targetAccountId = 2, targetAmountMinor = 20, status = TransactionStatus.CLEARED))
        }
        val rows = LedgerRepository(holder).searchRows().let { flow -> holder.ensureOpen(); flow.first() }
        assertThat(rows.map { it.txnId to it.splitId }).containsExactly(2L to 0L, 2L to 7L, 2L to 8L, 1L to 0L).inOrder()
        val whole = rows[0]
        assertThat(whole.splitCount).isEqualTo(2)
        assertThat(whole.amountMinor).isEqualTo(-30)
        assertThat(whole.targetAccountId).isNull()
        val plain = rows[3]
        assertThat(plain.splitCount).isEqualTo(0)
        assertThat(plain.categoryName).isEqualTo("Food:Snacks")
        assertThat(plain.projectName).isEqualTo("Home:Kitchen")
        assertThat(plain.memo).isEqualTo("M")
        assertThat(plain.txnMemo).isNull()
        assertThat(plain.targetAccountId).isNull()
        val (first, second) = rows.subList(1, 3)
        assertThat(first.splitCount).isEqualTo(0)
        assertThat(first.amountMinor).isEqualTo(-10)
        assertThat(first.memo).isEqualTo("first")
        assertThat(first.categoryName).isEqualTo("Food:Snacks")
        assertThat(first.status).isEqualTo(TransactionStatus.VOID)
        assertThat(first.targetAccountId).isNull()
        assertThat(second.projectName).isEqualTo("Home:Kitchen")
        assertThat(second.targetAccountId).isEqualTo(2)
        assertThat(second.targetAccountName).isEqualTo("B")
        assertThat(second.targetAmountMinor).isEqualTo(20)
        assertThat(second.targetStatus).isEqualTo(TransactionStatus.CLEARED)
        holder.database.value?.close()
    }
}
