package app.helsing85.finance.core.platform

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.helsing85.finance.core.model.CurrencyCode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

internal val Context.currencyStore by preferencesDataStore(name = "currency_settings")

/**
 * The currency totals and new reports use. Nothing chosen means the one most accounts use; see `defaultCurrency` in
 * core:domain, which also falls back when no account uses the chosen one any more.
 */
class CurrencySettings(private val context: Context) {
    val chosen: Flow<CurrencyCode?> = context.currencyStore.data.map { stored ->
        stored[DEFAULT]?.let { runCatching { CurrencyCode(it) }.getOrNull() }
    }

    suspend fun choose(code: CurrencyCode) {
        context.currencyStore.edit { it[DEFAULT] = code.value }
    }

    private companion object {
        val DEFAULT = stringPreferencesKey("default_currency")
    }
}
