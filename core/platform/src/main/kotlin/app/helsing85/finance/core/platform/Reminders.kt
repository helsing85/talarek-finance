package app.helsing85.finance.core.platform

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.helsing85.finance.core.data.ScheduleRepository
import app.helsing85.finance.core.domain.schedule.dueReminders
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first

@EntryPoint
@InstallIn(SingletonComponent::class)
internal interface RemindersEntryPoint {
    fun schedules(): ScheduleRepository

    fun scheduleSettings(): ScheduleSettings
}

/**
 * The daily reminder of scheduled transactions. Each run posts one notification if any reminder is due, then sets the
 * next run for the reminder time tomorrow. WorkManager may run it a few minutes late, which a daily nudge can bear;
 * an exact alarm would need a permission of its own.
 */
object Reminders {
    const val CHANNEL = "reminders"

    /** The extra on the launch intent that opens the schedules list. */
    const val OPEN_SCHEDULES = "app.helsing85.finance.OPEN_SCHEDULES"

    private const val WORK = "talarek-reminders"
    private const val NOTIFICATION_ID = 2

    /** Sets the next run from the current settings, replacing any set before; with reminders off, cancels it. */
    suspend fun reschedule(context: Context, settings: ScheduleSettings, now: LocalDateTime = LocalDateTime.now()) {
        val reminders = settings.reminders.first()
        val work = WorkManager.getInstance(context)
        if (!reminders.on) {
            work.cancelUniqueWork(WORK)
            return
        }
        work.enqueueUniqueWork(
            WORK,
            ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<ReminderWorker>()
                .setInitialDelay(delayUntil(reminders.time, now).toMillis(), TimeUnit.MILLISECONDS)
                .build(),
        )
    }

    /** How long until [time] next comes round: later today, or tomorrow if it has passed. */
    internal fun delayUntil(time: LocalTime, now: LocalDateTime): Duration {
        var next = now.toLocalDate().atTime(time)
        if (!next.isAfter(now)) next = next.plusDays(1)
        return Duration.between(now, next)
    }

    fun canNotify(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    /** The channel Android lists in the app's notification settings, where the user can change its sound. */
    fun createChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(CHANNEL, context.getString(R.string.reminders_channel), NotificationManager.IMPORTANCE_DEFAULT)
        channel.description = context.getString(R.string.reminders_channel_description)
        manager.createNotificationChannel(channel)
    }

    /** Posts the reminder, or takes it away when nothing is due any more. [payees] are of the due schedules, soonest first. */
    internal fun post(context: Context, payees: List<String>) {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (payees.isEmpty()) {
            manager.cancel(NOTIFICATION_ID)
            return
        }
        if (!canNotify(context)) return
        createChannel(context)
        val open = context.packageManager.getLaunchIntentForPackage(context.packageName)!!
            .putExtra(OPEN_SCHEDULES, true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val tap = PendingIntent.getActivity(context, 0, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notification = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_talarek)
            .setContentTitle(context.resources.getQuantityString(R.plurals.reminders_title, payees.size, payees.size))
            .setContentText(payees.take(3).joinToString(", ") + if (payees.size > 3) ", …" else "")
            .setStyle(Notification.BigTextStyle().bigText(payees.joinToString("\n")))
            .setContentIntent(tap)
            .setAutoCancel(true)
            .build()
        manager.notify(NOTIFICATION_ID, notification)
    }
}

class ReminderWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val entry = EntryPointAccessors.fromApplication(applicationContext, RemindersEntryPoint::class.java)
        val settings = entry.scheduleSettings()
        try {
            if (settings.reminders.first().on) {
                val schedules = entry.schedules()
                val due = dueReminders(schedules.all(), LocalDate.now(), schedules.weekStart)
                val noPayee = applicationContext.getString(R.string.reminders_no_payee)
                Reminders.post(applicationContext, due.map { (schedule, _) -> schedule.template.payee?.takeIf { it.isNotBlank() } ?: noPayee })
            }
        } finally {
            // Tomorrow's run is set even when this one failed, so one bad day does not end the reminders.
            Reminders.reschedule(applicationContext, settings)
        }
        return Result.success()
    }
}
