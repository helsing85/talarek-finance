package app.helsing85.finance.core.database

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.Query
import androidx.room3.Update
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow

@Dao
interface ScheduleDao {
    @Query("SELECT * FROM schedule ORDER BY date, id")
    fun schedules(): Flow<List<ScheduleEntity>>

    @Query("SELECT * FROM schedule_split ORDER BY schedule_id, id")
    fun scheduleSplits(): Flow<List<ScheduleSplitEntity>>

    @Query("SELECT * FROM schedule ORDER BY date, id")
    suspend fun allSchedules(): List<ScheduleEntity>

    @Query("SELECT * FROM schedule_split ORDER BY schedule_id, id")
    suspend fun allScheduleSplits(): List<ScheduleSplitEntity>

    @Query("SELECT * FROM schedule WHERE id = :id")
    suspend fun schedule(id: Long): ScheduleEntity?

    @Query("SELECT * FROM schedule_split WHERE schedule_id = :scheduleId ORDER BY id")
    suspend fun splitsOf(scheduleId: Long): List<ScheduleSplitEntity>

    @Insert
    suspend fun insert(schedule: ScheduleEntity): Long

    @Insert
    suspend fun insert(split: ScheduleSplitEntity): Long

    @Update
    suspend fun update(schedule: ScheduleEntity)

    @Query("UPDATE schedule SET date = :date, ends = :ends, skipped = :skipped WHERE id = :id")
    suspend fun move(id: Long, date: LocalDate, ends: String?, skipped: String?)

    /** Its split lines go with it, by cascade. */
    @Query("DELETE FROM schedule WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM schedule_split WHERE schedule_id = :scheduleId")
    suspend fun deleteSplitsOf(scheduleId: Long)
}
