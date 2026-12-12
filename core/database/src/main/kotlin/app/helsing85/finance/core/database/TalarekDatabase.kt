package app.helsing85.finance.core.database

import androidx.room3.Database
import androidx.room3.RoomDatabase
import androidx.room3.useReaderConnection
import androidx.room3.ColumnTypeConverters
import androidx.room3.migration.Migration
import androidx.sqlite.execSQL
import androidx.sqlite.driver.bundled.BundledSQLiteDriver

/** Raise this with every schema change, and add a hand-written migration that uses STRICT. */
const val TALAREK_SCHEMA_VERSION = 2

@Database(
    version = TALAREK_SCHEMA_VERSION,
    exportSchema = true,
    entities = [
        CurrencyEntity::class,
        AccountEntity::class,
        AccountGroupEntity::class,
        AccountGroupMemberEntity::class,
        CategoryEntity::class,
        ProjectEntity::class,
        TxnEntity::class,
        SplitEntity::class,
        TransferEntity::class,
        ScheduleEntity::class,
        ScheduleSplitEntity::class,
        ExchangeRateEntity::class,
        BudgetEntity::class,
        BudgetElementEntity::class,
        ReportEntity::class,
        ReportIdElementEntity::class,
        ReportTextElementEntity::class,
        ImportLogEntity::class,
    ],
)
@ColumnTypeConverters(Converters::class)
abstract class TalarekDatabase : RoomDatabase() {
    abstract fun ledgerDao(): LedgerDao

    abstract fun balanceDao(): BalanceDao

    abstract fun overviewDao(): OverviewDao

    abstract fun catalogDao(): CatalogDao

    abstract fun reportDao(): ReportDao

    abstract fun scheduleDao(): ScheduleDao

    abstract fun budgetDao(): BudgetDao

    abstract fun interchangeDao(): InterchangeDao
}

/**
 * Version 2: a saved report's name is unique within its type rather than across all saved reports. Only an index
 * changes, so no table is rebuilt and every table stays STRICT.
 */
internal val MIGRATION_1_2 = Migration(1, 2) { connection ->
    connection.execSQL("DROP INDEX IF EXISTS `index_report_name`")
    connection.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_report_name_type` ON `report` (`name`, `type`)")
}

/** Settings every Talarek database needs, on Android and in JVM tests alike, with every migration. */
fun RoomDatabase.Builder<TalarekDatabase>.talarekDefaults(): RoomDatabase.Builder<TalarekDatabase> =
    setDriver(FullSyncDriver(BundledSQLiteDriver()))
        .setJournalMode(RoomDatabase.JournalMode.WRITE_AHEAD_LOGGING)
        .addCallback(StrictTables)
        .addMigrations(MIGRATION_1_2)

/** Creates the file with the full schema if it does not exist yet, then closes the database. */
suspend fun TalarekDatabase.createFileAndClose() {
    try {
        useReaderConnection { connection ->
            connection.usePrepared("SELECT 1") { it.step() }
        }
    } finally {
        close()
    }
}
