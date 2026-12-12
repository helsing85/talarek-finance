package app.helsing85.finance.core.platform

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.helsing85.finance.core.data.RateDownloadMode
import app.helsing85.finance.core.data.RateDownloader
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex

internal val Context.rateStore by preferencesDataStore(name = "rate_settings")

/** Automatic downloads are off until the user turns them on, so nothing goes online unasked. */
data class RatePreferences(val mode: RateDownloadMode = RateDownloadMode.LATEST, val automatic: Boolean = false)

class RateSettings(private val context: Context) {
    val preferences: Flow<RatePreferences> = context.rateStore.data.map { stored ->
        RatePreferences(
            mode = stored[MODE]?.let { name -> RateDownloadMode.entries.firstOrNull { it.name == name } } ?: RateDownloadMode.LATEST,
            automatic = stored[AUTOMATIC] ?: false,
        )
    }

    suspend fun setMode(mode: RateDownloadMode) {
        context.rateStore.edit { it[MODE] = mode.name }
    }

    suspend fun setAutomatic(on: Boolean) {
        context.rateStore.edit { it[AUTOMATIC] = on }
    }

    /** The last day an automatic download reached every source it needed. */
    suspend fun lastAutomaticDay(): LocalDate? = context.rateStore.data.first()[LAST_AUTOMATIC]?.let(LocalDate::parse)

    suspend fun setLastAutomaticDay(day: LocalDate) {
        context.rateStore.edit { it[LAST_AUTOMATIC] = day.toString() }
    }

    private companion object {
        val MODE = stringPreferencesKey("mode")
        val AUTOMATIC = booleanPreferencesKey("automatic")
        val LAST_AUTOMATIC = stringPreferencesKey("last_automatic_day")
    }
}

/**
 * Downloads rates at the first start of the app each day, when the user has turned that on. A day counts as done only
 * if no source was unreachable, so a failed download is tried again at the next start.
 */
class AutomaticRates(private val settings: RateSettings, private val downloader: RateDownloader) {
    private val running = Mutex()

    suspend fun runIfDue(today: LocalDate) {
        if (!running.tryLock()) return
        try {
            val preferences = settings.preferences.first()
            if (!preferences.automatic || settings.lastAutomaticDay() == today) return
            val result = downloader.download(preferences.mode, today)
            if (result.unavailable == 0) settings.setLastAutomaticDay(today)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Nothing is marked done, so the next start tries again.
        } finally {
            running.unlock()
        }
    }
}
