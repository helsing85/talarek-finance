package app.helsing85.finance.core.data

import androidx.room3.Room
import app.helsing85.finance.core.database.AccountEntity
import app.helsing85.finance.core.database.CurrencyEntity
import app.helsing85.finance.core.database.ProjectEntity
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

/** An account's list shows each line's project, in the full list and in the newest lines read first alike. */
class LedgerProjectTest {
    @get:Rule val folder = TemporaryFolder()

    @Test
    fun `lines show the transaction's project, a one-line split's, and a sending line's on the receiving side`() = runBlocking<Unit> {
        val file = File(folder.root, "test.db")
        val holder = DatabaseHolder(Dispatchers.IO) { Room.databaseBuilder<TalarekDatabase>(file.path).talarekDefaults().build() }
        val day = LocalDate.of(2026, 3, 15)
        holder.withDatabase { db ->
            val dao = db.ledgerDao()
            dao.upsert(CurrencyEntity("PLN", 2))
            dao.insert(AccountEntity(id = 1, name = "A", type = "Bank", currencyCode = "PLN"))
            dao.insert(AccountEntity(id = 2, name = "B", type = "Bank", currencyCode = "PLN"))
            db.catalogDao().insert(ProjectEntity(id = 1, name = "House"))
            db.catalogDao().insert(ProjectEntity(id = 2, parentId = 1, name = "Kitchen"))
            // The transaction's own project.
            dao.insert(TxnEntity(id = 1, date = day, accountId = 1, projectId = 1, amountMinor = -10, status = CLEARED))
            // A split of one line, with the project on the line.
            dao.insert(TxnEntity(id = 2, date = day.plusDays(1), accountId = 1, amountMinor = -20, status = CLEARED))
            dao.insert(SplitEntity(id = 21, txnId = 2, projectId = 2, amountMinor = -20))
            // Two lines, one of them a transfer with its own project; the transaction has another.
            dao.insert(TxnEntity(id = 3, date = day.plusDays(2), accountId = 1, projectId = 1, amountMinor = -30, status = CLEARED))
            dao.insert(SplitEntity(id = 31, txnId = 3, amountMinor = -10))
            dao.insert(SplitEntity(id = 32, txnId = 3, projectId = 2, amountMinor = -20))
            dao.insert(TransferEntity(txnId = 3, splitId = 32, targetAccountId = 2, targetAmountMinor = 20, status = CLEARED))
            // No project.
            dao.insert(TxnEntity(id = 4, date = day.plusDays(3), accountId = 1, amountMinor = -40, status = CLEARED))
        }
        holder.ensureOpen()
        val repository = LedgerRepository(holder)

        val own = repository.ledger(1).first().associateBy { it.txnId }
        assertThat(own.getValue(1).let { it.projectParentName to it.projectName }).isEqualTo(null to "House")
        assertThat(own.getValue(2).let { it.projectParentName to it.projectName }).isEqualTo("House" to "Kitchen")
        assertThat(own.getValue(3).let { it.projectParentName to it.projectName }).isEqualTo(null to "House")
        assertThat(own.getValue(4).projectName).isNull()
        val arriving = repository.ledger(2).first().single()
        assertThat(arriving.let { it.projectParentName to it.projectName }).isEqualTo("House" to "Kitchen")

        holder.withDatabase { db ->
            for (account in listOf(1L, 2L)) {
                assertThat(db.overviewDao().ledgerNewest(account, 40)).isEqualTo(repository.ledger(account).first())
            }
        }
    }
}
