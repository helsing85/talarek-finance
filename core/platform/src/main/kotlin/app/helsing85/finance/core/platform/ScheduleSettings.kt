package app.helsing85.finance.core.platform

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.time.LocalTime
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

internal val Context.scheduleStore by preferencesDataStore(name = "schedule_settings")

/** Whether account lists show coming repetitions, and how many days ahead. */
data class AccountListSchedules(val show: Boolean = true, val daysAhead: Int = ScheduleSettings.DEFAULT_DAYS_AHEAD)

/** Daily reminders of scheduled transactions: on at first, at 08:00, as in the old app. */
data class ReminderSettings(val on: Boolean = true, val time: LocalTime = LocalTime.of(8, 0))

/** How scheduled transactions show outside the schedules list. */
class ScheduleSettings(private val context: Context) {
    /**
     * Shown at first, 14 days ahead, as in the old app; 0 days shows today's and overdue ones only. An early version
     * stored "none" as 0 days with no show setting; that reads as hidden, with the days back at 14.
     */
    val accountLists: Flow<AccountListSchedules> = context.scheduleStore.data.map { stored ->
        val days = stored[DAYS_AHEAD]
        AccountListSchedules(
            show = stored[SHOW] ?: (days != 0),
            daysAhead = when {
                days == null || (days == 0 && stored[SHOW] == null) -> DEFAULT_DAYS_AHEAD
                else -> days.coerceIn(0, MAX_DAYS_AHEAD)
            },
        )
    }

    val daysAhead: Flow<Int> = accountLists.map { it.daysAhead }

    suspend fun setDaysAhead(days: Int) {
        context.scheduleStore.edit {
            // Keep what the early version's "none" meant, so that 0 days from now on is not read as it.
            if (it[SHOW] == null) it[SHOW] = it[DAYS_AHEAD] != 0
            it[DAYS_AHEAD] = days.coerceIn(0, MAX_DAYS_AHEAD)
        }
    }

    suspend fun setShowOnAccountLists(show: Boolean) {
        context.scheduleStore.edit { it[SHOW] = show }
    }

    val reminders: Flow<ReminderSettings> = context.scheduleStore.data.map { stored ->
        ReminderSettings(
            on = stored[REMINDERS] ?: true,
            time = stored[REMINDER_MINUTE]?.let { LocalTime.of(it / 60, it % 60) } ?: LocalTime.of(8, 0),
        )
    }

    suspend fun setReminders(on: Boolean) {
        context.scheduleStore.edit { it[REMINDERS] = on }
    }

    suspend fun setReminderTime(time: LocalTime) {
        context.scheduleStore.edit { it[REMINDER_MINUTE] = time.hour * 60 + time.minute }
    }

    /** Android 13 and later ask once whether the app may notify; this remembers that Talarek has asked. */
    val askedForNotifications: Flow<Boolean> = context.scheduleStore.data.map { it[ASKED] ?: false }

    suspend fun markAskedForNotifications() {
        context.scheduleStore.edit { it[ASKED] = true }
    }

    companion object {
        const val DEFAULT_DAYS_AHEAD = 14
        const val MAX_DAYS_AHEAD = 365

        private val DAYS_AHEAD = intPreferencesKey("days_ahead")
        private val SHOW = booleanPreferencesKey("show_on_account_lists")
        private val REMINDERS = booleanPreferencesKey("reminders")
        private val REMINDER_MINUTE = intPreferencesKey("reminder_minute")
        private val ASKED = booleanPreferencesKey("asked_for_notifications")
    }
}
