package app.helsing85.finance.core.platform

import android.content.Context
import androidx.room3.Room
import app.helsing85.finance.core.backup.BackupEngine
import app.helsing85.finance.core.data.BudgetRepository
import app.helsing85.finance.core.data.CatalogRepository
import app.helsing85.finance.core.data.DatabaseHolder
import app.helsing85.finance.core.data.LedgerRepository
import app.helsing85.finance.core.data.ReportRepository
import app.helsing85.finance.core.data.ScheduleRepository
import app.helsing85.finance.core.data.SharedFlows
import app.helsing85.finance.core.data.SavedReportRepository
import app.helsing85.finance.core.data.RateDownloader
import app.helsing85.finance.core.database.TalarekDatabase
import app.helsing85.finance.core.database.talarekDefaults
import app.helsing85.finance.core.rates.NbpRateSource
import app.helsing85.finance.core.rates.RateSources
import app.helsing85.finance.core.rates.UrlConnectionHttpGet
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers

@Module
@InstallIn(SingletonComponent::class)
object PlatformModule {
    @Provides
    @Singleton
    fun files(@ApplicationContext context: Context) = TalarekFiles(context)

    @Provides
    @Singleton
    fun settings(@ApplicationContext context: Context) = BackupSettings(context)

    @Provides
    @Singleton
    fun holder(@ApplicationContext context: Context, files: TalarekFiles, settings: BackupSettings): DatabaseHolder {
        val engine = BackupEngine(files.database, files.backups, files.work, files.appVersion, backupPassword = settings::backupPassword)
        return DatabaseHolder(Dispatchers.IO) {
            // The rule: a snapshot before every migration.
            engine.snapshotBeforeMigration()
            files.database.parentFile?.mkdirs()
            Room.databaseBuilder<TalarekDatabase>(context, files.database.path).talarekDefaults().build()
        }
    }

    @Provides
    @Singleton
    fun repository(holder: DatabaseHolder, shared: SharedFlows) = LedgerRepository(holder, shared)

    /** The app-wide shared reads; they live as long as the app's process. */
    @Provides
    @Singleton
    fun sharedFlows() = SharedFlows(kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.Default))

    @Provides
    @Singleton
    fun catalog(holder: DatabaseHolder) = CatalogRepository(holder)

    @Provides
    @Singleton
    fun reports(holder: DatabaseHolder, shared: SharedFlows) = ReportRepository(holder, shared)

    @Provides
    @Singleton
    fun schedules(holder: DatabaseHolder, shared: SharedFlows) = ScheduleRepository(holder, shared = shared)

    @Provides
    @Singleton
    fun budgets(holder: DatabaseHolder) = BudgetRepository(holder)

    @Provides
    @Singleton
    fun lockSettings(@ApplicationContext context: Context) = LockSettings(context)

    @Provides
    @Singleton
    fun appLock(settings: LockSettings) = AppLock(settings)

    @Provides
    @Singleton
    fun currencySettings(@ApplicationContext context: Context) = CurrencySettings(context)

    @Provides
    @Singleton
    fun displaySettings(@ApplicationContext context: Context) = DisplaySettings(context)

    @Provides
    @Singleton
    fun scheduleSettings(@ApplicationContext context: Context) = ScheduleSettings(context)

    @Provides
    @Singleton
    fun savedReports(holder: DatabaseHolder) = SavedReportRepository(holder)

    @Provides
    @Singleton
    fun reportExports(@ApplicationContext context: Context, settings: BackupSettings, uploads: SftpUploads) = ReportExports(context, settings, uploads)

    @Provides
    @Singleton
    fun sftpSettings(@ApplicationContext context: Context) = SftpSettings(context)

    @Provides
    @Singleton
    fun sftpUploads(@ApplicationContext context: Context, settings: SftpSettings, files: TalarekFiles) = SftpUploads(context, settings, files)

    /** Asked in this order. Another source is added here. */
    @Provides
    @Singleton
    fun rateSources() = RateSources(listOf(NbpRateSource(UrlConnectionHttpGet())))

    @Provides
    @Singleton
    fun rateDownloader(holder: DatabaseHolder, catalog: CatalogRepository, sources: RateSources) = RateDownloader(holder, catalog, sources)

    @Provides
    @Singleton
    fun rateSettings(@ApplicationContext context: Context) = RateSettings(context)

    @Provides
    @Singleton
    fun automaticRates(settings: RateSettings, downloader: RateDownloader) = AutomaticRates(settings, downloader)

    @Provides
    @Singleton
    fun fileExchange(@ApplicationContext context: Context, files: TalarekFiles, settings: BackupSettings, holder: DatabaseHolder, exports: ReportExports) =
        FileExchange(context, files, settings, holder, exports)

    @Provides
    @Singleton
    fun dataTools(@ApplicationContext context: Context, files: TalarekFiles, settings: BackupSettings, holder: DatabaseHolder, uploads: SftpUploads) =
        DataTools(context, files, settings, holder, uploads)
}
