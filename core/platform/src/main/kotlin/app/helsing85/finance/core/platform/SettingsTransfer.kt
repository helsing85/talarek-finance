package app.helsing85.finance.core.platform

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** One stored value, with its type, so it can be put back under the same kind of key. */
@Serializable
data class StoredValue(
    val b: Boolean? = null,
    val i: Int? = null,
    val l: Long? = null,
    val s: String? = null,
    val ss: List<String>? = null,
)

/** What a backup carries of the settings: the language, and each store's values that may travel. */
@Serializable
data class SettingsFile(
    val format: Int = 1,
    /** A [LanguageChoice] name. */
    val language: String? = null,
    val stores: Map<String, Map<String, StoredValue>> = emptyMap(),
)

/**
 * The settings a backup carries, so that a new phone gets them with the data. Only what may travel: never a password,
 * a key, a folder's permission (which belongs to the phone that gave it), or a record of what was done on this phone.
 * The app lock itself stays off until the user turns it on again, as it needs the phone's own screen lock.
 */
class SettingsTransfer(
    private val context: Context,
    /** After settings were put back: reminders off without permission to notify, then planned again. */
    private val afterApply: suspend () -> Unit = {
        val schedule = ScheduleSettings(context)
        if (!Reminders.canNotify(context)) schedule.setReminders(false)
        Reminders.reschedule(context, schedule)
    },
) {
    private class Store(val name: String, val data: DataStore<Preferences>, val travels: (String) -> Boolean)

    private val stores = listOf(
        // Everything shown: theme, main screens, lists, each account's filter, export names.
        Store("display", context.displayStore) { true },
        Store("schedule", context.scheduleStore) { it in setOf("days_ahead", "show_on_account_lists", "reminders", "reminder_minute") },
        Store("currency", context.currencyStore) { it == "default_currency" },
        Store("rates", context.rateStore) { it in setOf("mode", "automatic") },
        Store("backup", context.backupStore) { it in setOf("auto_backup_days", "auto_backup_every", "keep_backups", "cloud_backup") },
        // Where the server is and what goes there, and the server key trusted; not the password or this phone's key.
        Store("sftp", context.sftpStore) { it in setOf("host", "port", "user", "folder", "method", "trusted_type", "trusted_key") || it.startsWith("send_") },
        Store("lock", context.lockStore) { it in setOf("autolock_minutes", "secure_window") },
    )

    /** The settings as text, for a backup. Blocking, as the backup engine asks from its own background work. */
    fun snapshot(): String = runBlocking {
        val file = SettingsFile(
            language = AppLanguage.current(context).name,
            stores = stores.associate { store ->
                store.name to store.data.data.first().asMap()
                    .filterKeys { store.travels(it.name) }
                    .mapNotNull { (key, value) -> valueOf(value)?.let { key.name to it } }
                    .toMap()
            },
        )
        json.encodeToString(SettingsFile.serializer(), file)
    }

    /**
     * Puts back the settings from [text]: each store's travelling values are replaced by the backup's, so one the backup
     * lacks goes back to its default; the rest of the store stays. Reminders are turned off if this phone does not
     * allow notifications, then planned again. Returns the backup's language for the screen to apply, or null if
     * [text] cannot be read, in which case nothing changes.
     */
    suspend fun apply(text: String): LanguageChoice? {
        val file = runCatching { json.decodeFromString(SettingsFile.serializer(), text) }.getOrNull() ?: return null
        if (file.format > FORMAT) return null
        for (store in stores) {
            val values = file.stores[store.name] ?: continue
            store.data.edit { preferences ->
                preferences.asMap().keys.filter { store.travels(it.name) }.forEach { preferences.remove(it) }
                values.filterKeys(store.travels).forEach { (name, value) -> put(preferences, name, value) }
            }
        }
        afterApply()
        return LanguageChoice.entries.firstOrNull { it.name == file.language } ?: LanguageChoice.SYSTEM
    }

    private fun valueOf(value: Any): StoredValue? = when (value) {
        is Boolean -> StoredValue(b = value)
        is Int -> StoredValue(i = value)
        is Long -> StoredValue(l = value)
        is String -> StoredValue(s = value)
        is Set<*> -> StoredValue(ss = value.filterIsInstance<String>().sorted())
        else -> null
    }

    private fun put(preferences: MutablePreferences, name: String, value: StoredValue) {
        when {
            value.b != null -> preferences[booleanPreferencesKey(name)] = value.b
            value.i != null -> preferences[intPreferencesKey(name)] = value.i
            value.l != null -> preferences[longPreferencesKey(name)] = value.l
            value.s != null -> preferences[stringPreferencesKey(name)] = value.s
            value.ss != null -> preferences[stringSetPreferencesKey(name)] = value.ss.toSet()
        }
    }

    private companion object {
        const val FORMAT = 1
        val json = Json { ignoreUnknownKeys = true }
    }
}
