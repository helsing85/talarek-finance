package app.helsing85.finance.core.database

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.Query
import androidx.room3.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface BudgetDao {
    @Query("SELECT * FROM budget ORDER BY name COLLATE NOCASE, id")
    fun budgets(): Flow<List<BudgetEntity>>

    @Query("SELECT * FROM budget_element ORDER BY budget_id, id")
    fun elements(): Flow<List<BudgetElementEntity>>

    @Query("SELECT * FROM budget ORDER BY name COLLATE NOCASE, id")
    suspend fun allBudgets(): List<BudgetEntity>

    @Query("SELECT * FROM budget_element ORDER BY budget_id, id")
    suspend fun allElements(): List<BudgetElementEntity>

    @Query("SELECT * FROM budget WHERE id = :id")
    suspend fun budget(id: Long): BudgetEntity?

    @Query("SELECT * FROM budget_element WHERE budget_id = :budgetId ORDER BY id")
    suspend fun elementsOf(budgetId: Long): List<BudgetElementEntity>

    @Insert
    suspend fun insert(budget: BudgetEntity): Long

    @Update
    suspend fun update(budget: BudgetEntity)

    @Insert
    suspend fun insertElements(elements: List<BudgetElementEntity>)

    @Query("DELETE FROM budget_element WHERE budget_id = :budgetId")
    suspend fun deleteElementsOf(budgetId: Long)

    /** Its elements go with it, by cascade. */
    @Query("DELETE FROM budget WHERE id = :id")
    suspend fun delete(id: Long)
}
