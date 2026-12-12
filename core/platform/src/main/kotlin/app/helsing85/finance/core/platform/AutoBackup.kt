package app.helsing85.finance.core.platform

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.helsing85.finance.core.backup.BackupException
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import java.util.concurrent.TimeUnit

@EntryPoint
@InstallIn(SingletonComponent::class)
internal interface AutoBackupEntryPoint {
    fun dataTools(): DataTools
}

/** Backs up once a day if the data has changed, then copies to the user's folder if one is chosen. */
class AutoBackupWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val tools = EntryPointAccessors.fromApplication(applicationContext, AutoBackupEntryPoint::class.java).dataTools()
        // A few tries soon after, then the user hears of it and the next day's run tries again.
        val lastTry = runAttemptCount >= RETRIES
        return try {
            tools.backUpIfChanged()
            val mirrored = tools.mirror()
            when {
                mirrored == null || mirrored.failed.isEmpty() -> Result.success()
                lastTry -> Result.success().also { notifyProblem(applicationContext, applicationContext.getString(R.string.auto_backup_copy_failed)) }
                else -> Result.retry()
            }
        } catch (error: BackupException) {
            if (lastTry) Result.success().also { notifyProblem(applicationContext, applicationContext.getString(R.string.auto_backup_failed)) } else Result.retry()
        }
    }

    companion object {
        private const val NAME = "talarek-auto-backup"
        private const val RETRIES = 2
        private const val CHANNEL = "auto_backup_problems"

        /** One notification, replaced by the next problem; a tap opens Talarek. */
        internal fun notifyProblem(context: Context, text: String) {
            if (!Reminders.canNotify(context)) return
            val manager = context.getSystemService(android.app.NotificationManager::class.java)
            manager.createNotificationChannel(
                android.app.NotificationChannel(CHANNEL, context.getString(R.string.auto_backup_channel), android.app.NotificationManager.IMPORTANCE_DEFAULT),
            )
            val open = context.packageManager.getLaunchIntentForPackage(context.packageName)!!
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            val notification = android.app.Notification.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_talarek)
                .setContentTitle(context.getString(R.string.auto_backup_problem_title))
                .setContentText(text)
                .setStyle(android.app.Notification.BigTextStyle().bigText(text))
                .setContentIntent(android.app.PendingIntent.getActivity(context, 2, open, android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT))
                .setAutoCancel(true)
                .build()
            manager.notify("auto-backup", 0, notification)
        }

        fun schedule(context: Context) {
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<AutoBackupWorker>(1, TimeUnit.DAYS).build(),
            )
        }
    }
}
