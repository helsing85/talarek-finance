package app.helsing85.finance.core.data

import androidx.room3.Room
import app.helsing85.finance.core.database.AccountEntity
import app.helsing85.finance.core.database.CategoryEntity
import app.helsing85.finance.core.database.CurrencyEntity
import app.helsing85.finance.core.database.TalarekDatabase
import app.helsing85.finance.core.database.createFileAndClose
import app.helsing85.finance.core.database.talarekDefaults
import app.helsing85.finance.core.domain.TransactionViolation
import app.helsing85.finance.core.domain.schedule.Ending
import app.helsing85.finance.core.domain.schedule.Occurrence
import app.helsing85.finance.core.domain.schedule.Recurrence
import app.helsing85.finance.core.domain.schedule.Repeat
import app.helsing85.finance.core.domain.schedule.Schedule
import app.helsing85.finance.core.importer.ImportResult
import app.helsing85.finance.core.importer.LegacyImportRequest
import app.helsing85.finance.core.importer.importLegacyDatabase
import app.helsing85.finance.core.model.AccountId
import app.helsing85.finance.core.model.CategoryId
import app.helsing85.finance.core.model.ScheduleId
import app.helsing85.finance.core.model.Split
import app.helsing85.finance.core.model.SplitId
import app.helsing85.finance.core.model.Transaction
import app.helsing85.finance.core.model.TransactionId
import app.helsing85.finance.core.model.TransactionStatus.CLEARED
import app.helsing85.finance.core.model.TransactionStatus.UNRECONCILED
import app.helsing85.finance.core.model.TransferLeg
import com.google.common.truth.Truth.assertThat
import java.io.File
import java.time.DayOfWeek
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ScheduleRepositoryTest {
    @get:Rule val folder = TemporaryFolder()

    private val day = LocalDate.of(2026, 11, 10)
    private lateinit var holder: DatabaseHolder
    private lateinit var schedules: ScheduleRepository
    private lateinit var ledger: LedgerRepository

    private val db get() = holder.database.value!!

    @Before
    fun setUp(): Unit = runBlocking {
        val file = File(folder.root, "test.db")
        holder = DatabaseHolder(Dispatchers.IO) { Room.databaseBuilder<TalarekDatabase>(file.path).talarekDefaults().build() }
        holder.ensureOpen()
        schedules = ScheduleRepository(holder) { DayOfWeek.MONDAY }
        ledger = LedgerRepository(holder)
        db.ledgerDao().upsert(CurrencyEntity("PLN", 2))
        db.ledgerDao().insert(AccountEntity(id = 1, name = "A", type = "Bank", currencyCode = "PLN"))
        db.ledgerDao().insert(AccountEntity(id = 2, name = "B", type = "Bank", currencyCode = "PLN"))
        db.ledgerDao().insert(CategoryEntity(id = 7, name = "Rent", color = 0))
    }

    @After
    fun tearDown() {
        holder.database.value?.close()
    }

    private fun template(date: LocalDate = day, amount: Long = -150_000) =
        Transaction(TransactionId.NEW, date, AccountId(1), CategoryId(7), null, "Landlord", amount, "Monthly", UNRECONCILED)

    private suspend fun saved(schedule: Schedule): Schedule {
        val result = schedules.save(schedule) as ScheduleSaveResult.Saved
        return schedules.schedule(result.id)!!
    }

    @Test
    fun `a schedule with splits and transfers reads back as it was saved`() = runBlocking {
        val template = template().copy(
            categoryId = null,
            amountMinor = -30_000,
            splits = listOf(
                Split(SplitId(0), CategoryId(7), null, -10_000, "rent part", null),
                Split(SplitId(0), null, null, -20_000, "savings", TransferLeg(AccountId(2), 20_000, UNRECONCILED)),
            ),
        )
        val recurrence = Recurrence(Repeat.Weeks(2, setOf(DayOfWeek.MONDAY, DayOfWeek.THURSDAY)), Ending.After(5), listOf(3))
        val stored = saved(Schedule(ScheduleId.NEW, template, recurrence, reminderDays = 2))

        assertThat(stored.recurrence).isEqualTo(recurrence)
        assertThat(stored.reminderDays).isEqualTo(2)
        assertThat(stored.template.splits.map { it.copy(id = SplitId(0)) }).isEqualTo(template.splits)
        assertThat(stored.template.copy(splits = emptyList())).isEqualTo(template.copy(splits = emptyList()))
        assertThat(schedules.schedules().first()).containsExactly(stored)

        val transfer = saved(Schedule(ScheduleId.NEW, template().copy(categoryId = null, transfer = TransferLeg(AccountId(2), 150_000, CLEARED)), Recurrence(Repeat.Once), null))
        assertThat(transfer.template.transfer).isEqualTo(TransferLeg(AccountId(2), 150_000, CLEARED))
        assertThat(db.scheduleDao().schedule(transfer.id.value)!!.ends).isNull()
    }

    @Test
    fun `a schedule breaking a rule is refused`() = runBlocking {
        val broken = template().copy(transfer = TransferLeg(AccountId(2), 150_000, UNRECONCILED))
        val result = schedules.save(Schedule(ScheduleId.NEW, broken, Recurrence(Repeat.Months(1)), null))
        assertThat(result).isEqualTo(ScheduleSaveResult.Refused(setOf(TransactionViolation.TRANSFER_HAS_CATEGORY)))
        assertThat(schedules.schedules().first()).isEmpty()
    }

    @Test
    fun `saving again replaces the schedule and its split lines`() = runBlocking {
        val first = saved(
            Schedule(
                ScheduleId.NEW,
                template().copy(categoryId = null, splits = listOf(Split(SplitId(0), CategoryId(7), null, -150_000, null, null))),
                Recurrence(Repeat.Months(1)),
                null,
            ),
        )
        val changed = saved(first.copy(template = template(amount = -160_000), recurrence = Recurrence(Repeat.Months(2))))
        assertThat(changed.id).isEqualTo(first.id)
        assertThat(changed.template.amountMinor).isEqualTo(-160_000)
        assertThat(changed.template.splits).isEmpty()
        assertThat(changed.recurrence.repeat).isEqualTo(Repeat.Months(2))
        assertThat(db.scheduleDao().splitsOf(first.id.value)).isEmpty()
    }

    @Test
    fun `entering a repetition writes the transaction and moves the schedule on`() = runBlocking {
        val schedule = saved(Schedule(ScheduleId.NEW, template(), Recurrence(Repeat.Months(1), Ending.After(3)), 1))
        val occurrence = schedule.next(DayOfWeek.MONDAY)!!
        assertThat(occurrence).isEqualTo(Occurrence(day, 1))

        val result = schedules.enter(schedule.id, occurrence, schedule.template.copy(amountMinor = -151_000)) as ScheduleStepResult.Done
        val written = ledger.transaction(result.transactionId!!)!!
        assertThat(written.copy(id = TransactionId.NEW)).isEqualTo(schedule.template.copy(amountMinor = -151_000))
        val moved = schedules.schedule(schedule.id)!!
        assertThat(moved.template.date).isEqualTo(day.plusMonths(1))
        assertThat(moved.recurrence.ending).isEqualTo(Ending.After(2))
        assertThat(moved.template.amountMinor).isEqualTo(-150_000)
    }

    @Test
    fun `the same repetition cannot be entered twice`() = runBlocking {
        val schedule = saved(Schedule(ScheduleId.NEW, template(), Recurrence(Repeat.Months(1)), null))
        val occurrence = Occurrence(day, 1)
        assertThat(schedules.enter(schedule.id, occurrence, schedule.template)).isInstanceOf(ScheduleStepResult.Done::class.java)
        assertThat(schedules.enter(schedule.id, occurrence, schedule.template)).isEqualTo(ScheduleStepResult.Stale)
        assertThat(schedules.skip(schedule.id, occurrence)).isEqualTo(ScheduleStepResult.Stale)
        assertThat(ledger.searchRows().first().map { it.txnId }.distinct()).hasSize(1)
        assertThat(schedules.schedule(schedule.id)!!.template.date).isEqualTo(day.plusMonths(1))
    }

    @Test
    fun `a transaction breaking a rule leaves the schedule as it was`() = runBlocking {
        val schedule = saved(Schedule(ScheduleId.NEW, template(), Recurrence(Repeat.Months(1)), null))
        val broken = schedule.template.copy(transfer = TransferLeg(AccountId(2), 150_000, UNRECONCILED))
        val result = schedules.enter(schedule.id, Occurrence(day, 1), broken)
        assertThat(result).isEqualTo(ScheduleStepResult.Refused(setOf(TransactionViolation.TRANSFER_HAS_CATEGORY)))
        assertThat(schedules.schedule(schedule.id)).isEqualTo(schedule)
        assertThat(ledger.searchRows().first()).isEmpty()
    }

    @Test
    fun `skipping a later repetition only marks it skipped`() = runBlocking {
        val schedule = saved(Schedule(ScheduleId.NEW, template(), Recurrence(Repeat.Days(7)), null))
        val third = schedule.occurrences(DayOfWeek.MONDAY).elementAt(2)
        assertThat(schedules.skip(schedule.id, third)).isInstanceOf(ScheduleStepResult.Done::class.java)
        val after = schedules.schedule(schedule.id)!!
        assertThat(after.template.date).isEqualTo(day)
        assertThat(after.recurrence.skipped).containsExactly(3)
        assertThat(after.occurrences(DayOfWeek.MONDAY).take(3).map { it.date }.toList())
            .containsExactly(day, day.plusDays(7), day.plusDays(21)).inOrder()
        assertThat(ledger.searchRows().first()).isEmpty()
    }

    @Test
    fun `a schedule with nothing left is deleted, its split lines too`() = runBlocking {
        val schedule = saved(
            Schedule(
                ScheduleId.NEW,
                template().copy(categoryId = null, splits = listOf(Split(SplitId(0), CategoryId(7), null, -150_000, null, null))),
                Recurrence(Repeat.Once),
                null,
            ),
        )
        val result = schedules.enter(schedule.id, Occurrence(day, 1), schedule.template) as ScheduleStepResult.Done
        assertThat(result.next).isEqualTo(Recurrence.Advanced.Finished)
        assertThat(schedules.schedules().first()).isEmpty()
        assertThat(db.scheduleDao().splitsOf(schedule.id.value)).isEmpty()
        assertThat(ledger.transaction(result.transactionId!!)!!.splits).hasSize(1)
    }

    @Test
    fun `deleting a schedule removes it`() = runBlocking {
        val schedule = saved(Schedule(ScheduleId.NEW, template(), Recurrence(Repeat.Months(1)), null))
        schedules.delete(schedule.id)
        assertThat(schedules.schedules().first()).isEmpty()
    }

    /** Uses the user's real data where the copy exists, and prints only counts. */
    @Test
    fun `every real schedule reads and writes back its stored text unchanged`() = runBlocking<Unit> {
        val real = File("../../fixtures/private/emulator-CashDroidKaC.db")
        assumeTrue("No private fixture here", real.isFile)
        holder.database.value?.close()
        val live = folder.newFile("live.db").also { it.delete() }
        val result = importLegacyDatabase(
            LegacyImportRequest(
                source = real.inputStream(),
                sourceName = real.name,
                hasUnfinishedWrite = false,
                workDir = folder.newFolder("work"),
                liveDatabase = live,
                snapshotDir = folder.newFolder("snapshots"),
                createEmptyDatabase = { Room.databaseBuilder<TalarekDatabase>(it.path).talarekDefaults().build().createFileAndClose() },
            ),
        )
        assertThat(result).isInstanceOf(ImportResult.Imported::class.java)
        holder = DatabaseHolder(Dispatchers.IO) { Room.databaseBuilder<TalarekDatabase>(live.path).talarekDefaults().build() }
        holder.ensureOpen()
        schedules = ScheduleRepository(holder) { DayOfWeek.MONDAY }

        val rows = db.scheduleDao().schedules().first()
        val loaded = schedules.schedules().first()
        assertThat(loaded).hasSize(rows.size)
        assertThat(rows).isNotEmpty()
        loaded.forEach { schedule ->
            val before = db.scheduleDao().schedule(schedule.id.value)!!
            val splitsBefore = db.scheduleDao().splitsOf(schedule.id.value).map { it.copy(id = 0) }
            assertThat(schedules.save(schedule)).isEqualTo(ScheduleSaveResult.Saved(schedule.id))
            val after = db.scheduleDao().schedule(schedule.id.value)!!
            // Compare without printing: a failure message would hold real data.
            assertThat(after == before.copy(pattern = before.pattern.uppercase())).isTrue()
            assertThat(db.scheduleDao().splitsOf(schedule.id.value).map { it.copy(id = 0) } == splitsBefore).isTrue()
            assertThat(schedule.next(DayOfWeek.MONDAY)?.date == before.date).isTrue()
        }
    }
}
