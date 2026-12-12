package app.helsing85.finance.core.data

import androidx.room3.withWriteTransaction
import app.helsing85.finance.core.database.ScheduleEntity
import app.helsing85.finance.core.database.ScheduleSplitEntity
import app.helsing85.finance.core.database.TalarekDatabase
import app.helsing85.finance.core.domain.TransactionViolation
import app.helsing85.finance.core.domain.schedule.Occurrence
import app.helsing85.finance.core.domain.schedule.Recurrence
import app.helsing85.finance.core.domain.schedule.Repeat
import app.helsing85.finance.core.domain.schedule.Schedule
import app.helsing85.finance.core.model.AccountId
import app.helsing85.finance.core.model.CategoryId
import app.helsing85.finance.core.model.ProjectId
import app.helsing85.finance.core.model.ScheduleId
import app.helsing85.finance.core.model.Split
import app.helsing85.finance.core.model.SplitId
import app.helsing85.finance.core.model.Transaction
import app.helsing85.finance.core.model.TransactionId
import app.helsing85.finance.core.model.TransactionStatus
import app.helsing85.finance.core.model.TransferLeg
import java.time.DayOfWeek
import java.time.temporal.WeekFields
import java.util.Locale
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest

sealed interface ScheduleSaveResult {
    data class Saved(val id: ScheduleId) : ScheduleSaveResult

    /** Nothing was written. */
    data class Refused(val violations: Set<TransactionViolation>) : ScheduleSaveResult
}

sealed interface ScheduleStepResult {
    /** The repetition was entered or skipped; [next] is what is left of the schedule. */
    data class Done(val transactionId: TransactionId?, val next: Recurrence.Advanced) : ScheduleStepResult

    /** Nothing was written: the transaction breaks a rule. */
    data class Refused(val violations: Set<TransactionViolation>) : ScheduleStepResult

    /** Nothing was written: the schedule is gone, or no longer has that repetition on that date. */
    data object Stale : ScheduleStepResult
}

/**
 * Scheduled transactions. Entering a repetition writes the transaction and moves the schedule on in one write, so a
 * repetition can never be entered twice. [firstDayOfWeek] decides weekly patterns with days, as the phone's locale did in
 * the old app.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ScheduleRepository(
    private val holder: DatabaseHolder,
    private val shared: SharedFlows = SharedFlows(null),
    private val firstDayOfWeek: () -> DayOfWeek = ::localeWeekStart,
) {
    val weekStart: DayOfWeek get() = firstDayOfWeek()

    /** Every schedule, by the date of its template. */
    /** Shared app-wide, since every account's list and the schedules list wait for them. */
    fun schedules(): Flow<List<Schedule>> = shared.share("schedules") { schedulesOf() }

    private fun schedulesOf(): Flow<List<Schedule>> = holder.database.filterNotNull().flatMapLatest { db ->
        val dao = db.scheduleDao()
        combine(dao.schedules(), dao.scheduleSplits()) { schedules, splits ->
            val byParent = splits.groupBy { it.scheduleId }
            schedules.map { it.toModel(byParent[it.id].orEmpty()) }
        }
    }

    /** Every schedule once, opening the database if needed, as a background task must. */
    suspend fun all(): List<Schedule> = holder.withDatabase { it.allSchedules() }

    suspend fun schedule(id: ScheduleId): Schedule? = holder.withDatabase { it.loadSchedule(id) }

    /** Writes [schedule], all of it or nothing, unless its template breaks a rule. [ScheduleId.NEW] adds one. */
    suspend fun save(schedule: Schedule): ScheduleSaveResult = holder.withDatabase { db ->
        db.withWriteTransaction {
            val violations = db.violationsOf(schedule.template)
            if (violations.isNotEmpty()) return@withWriteTransaction ScheduleSaveResult.Refused(violations)

            val dao = db.scheduleDao()
            val id = if (schedule.id == ScheduleId.NEW) {
                dao.insert(schedule.toEntity(id = 0))
            } else {
                dao.update(schedule.toEntity(id = schedule.id.value))
                dao.deleteSplitsOf(schedule.id.value)
                schedule.id.value
            }
            schedule.template.splits.forEach { dao.insert(it.toEntity(scheduleId = id)) }
            ScheduleSaveResult.Saved(ScheduleId(id))
        }
    }

    suspend fun delete(id: ScheduleId): Unit = holder.withDatabase { db -> db.scheduleDao().delete(id.value) }

    /**
     * Saves [transaction] as [occurrence] of the schedule and moves the schedule on, in one write. [transaction] is
     * usually the template on the repetition's date, as changed in the editor; it must be new.
     */
    suspend fun enter(id: ScheduleId, occurrence: Occurrence, transaction: Transaction): ScheduleStepResult {
        require(transaction.id == TransactionId.NEW) { "An entered repetition must be a new transaction" }
        return step(id, occurrence) { db -> db.writeTransaction(transaction) }
    }

    /** Skips [occurrence]: the schedule moves on as if it had been entered, and no transaction is written. */
    suspend fun skip(id: ScheduleId, occurrence: Occurrence): ScheduleStepResult = step(id, occurrence) { null }

    private suspend fun step(
        id: ScheduleId,
        occurrence: Occurrence,
        write: suspend (TalarekDatabase) -> SaveResult?,
    ): ScheduleStepResult = holder.withDatabase { db ->
        db.withWriteTransaction {
            val schedule = db.loadSchedule(id) ?: return@withWriteTransaction ScheduleStepResult.Stale
            val weekStart = firstDayOfWeek()
            val current = schedule.occurrences(weekStart)
                .takeWhile { it.repetition <= occurrence.repetition }
                .firstOrNull { it.repetition == occurrence.repetition }
            if (current != occurrence) return@withWriteTransaction ScheduleStepResult.Stale

            val transactionId = when (val saved = write(db)) {
                null -> null
                is SaveResult.Saved -> saved.id
                is SaveResult.Refused -> return@withWriteTransaction ScheduleStepResult.Refused(saved.violations)
            }
            val next = schedule.recurrence.consume(schedule.template.date, occurrence.repetition, weekStart)
            val dao = db.scheduleDao()
            when (next) {
                Recurrence.Advanced.Finished -> dao.delete(id.value)
                is Recurrence.Advanced.Moved ->
                    dao.move(id.value, next.date, next.recurrence.endsCode, next.recurrence.skippedCode)
            }
            ScheduleStepResult.Done(transactionId, next)
        }
    }
}

/** The first day of the week in the phone's language and region, as the old app used it for weekly patterns. */
fun localeWeekStart(): DayOfWeek = WeekFields.of(Locale.getDefault()).firstDayOfWeek

internal suspend fun TalarekDatabase.allSchedules(): List<Schedule> {
    val dao = scheduleDao()
    val splits = dao.allScheduleSplits().groupBy { it.scheduleId }
    return dao.allSchedules().map { it.toModel(splits[it.id].orEmpty()) }
}

private suspend fun TalarekDatabase.loadSchedule(id: ScheduleId): Schedule? {
    val dao = scheduleDao()
    val row = dao.schedule(id.value) ?: return null
    return row.toModel(dao.splitsOf(id.value))
}

/** The stored `Ends`: none for a pattern that happens once, as the old app writes it. */
internal val Recurrence.endsCode: String? get() = if (repeat == Repeat.Once) null else ending.code

internal fun ScheduleEntity.toModel(splits: List<ScheduleSplitEntity>) = Schedule(
    id = ScheduleId(id),
    template = Transaction(
        id = TransactionId.NEW,
        date = date,
        accountId = AccountId(accountId),
        categoryId = categoryId?.let(::CategoryId),
        projectId = projectId?.let(::ProjectId),
        payee = payee,
        amountMinor = amountMinor,
        memo = memo,
        status = status,
        splits = splits.map { it.toModel() },
        transfer = targetAccountId?.let { TransferLeg(AccountId(it), targetAmountMinor ?: 0, targetStatus ?: TransactionStatus.UNRECONCILED) },
    ),
    recurrence = Recurrence.fromCodes(pattern, ends, skipped),
    reminderDays = notificationDays?.takeIf { it >= 0 },
)

private fun ScheduleSplitEntity.toModel() = Split(
    id = SplitId(id),
    categoryId = categoryId?.let(::CategoryId),
    projectId = projectId?.let(::ProjectId),
    amountMinor = amountMinor,
    memo = memo,
    transfer = targetAccountId?.let { TransferLeg(AccountId(it), targetAmountMinor ?: 0, targetStatus ?: TransactionStatus.UNRECONCILED) },
)

private fun Schedule.toEntity(id: Long) = ScheduleEntity(
    id = id,
    date = template.date,
    accountId = template.accountId.value,
    categoryId = template.categoryId?.value,
    projectId = template.projectId?.value,
    payee = template.payee,
    amountMinor = template.amountMinor,
    memo = template.memo,
    status = template.status,
    targetAccountId = template.transfer?.targetAccountId?.value,
    targetAmountMinor = template.transfer?.targetAmountMinor,
    targetStatus = template.transfer?.status,
    pattern = recurrence.repeat.code,
    ends = recurrence.endsCode,
    skipped = recurrence.skippedCode,
    notificationDays = reminderDays,
)

private fun Split.toEntity(scheduleId: Long) = ScheduleSplitEntity(
    scheduleId = scheduleId,
    categoryId = categoryId?.value,
    projectId = projectId?.value,
    amountMinor = amountMinor,
    memo = memo,
    targetAccountId = transfer?.targetAccountId?.value,
    targetAmountMinor = transfer?.targetAmountMinor,
    targetStatus = transfer?.status,
)
