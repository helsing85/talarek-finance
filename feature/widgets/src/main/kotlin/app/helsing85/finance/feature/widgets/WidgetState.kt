package app.helsing85.finance.feature.widgets

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.glance.GlanceId
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.state.getAppWidgetState
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.state.PreferencesGlanceStateDefinition
import app.helsing85.finance.core.data.DatabaseHolder
import app.helsing85.finance.core.data.LedgerRepository
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent

/** A balance widget's choice: the accounts it shows. */
data class BalanceSetup(val accountIds: Set<Long>)

/** A new-transaction widget's choice. A null [color] follows the account's default. */
data class QuickAddSetup(val accountId: Long?, val color: Int?, val showName: Boolean)

/** Each widget's choice lives in its own Glance state, which Glance deletes with the widget. */
internal object WidgetKeys {
    val ACCOUNTS = stringSetPreferencesKey("accounts")
    val ACCOUNT = longPreferencesKey("account")
    val COLOR = intPreferencesKey("color")
    val SHOW_NAME = booleanPreferencesKey("show_name")

    fun balance(preferences: Preferences) =
        BalanceSetup(preferences[ACCOUNTS].orEmpty().mapNotNull(String::toLongOrNull).toSet())

    fun quickAdd(preferences: Preferences) =
        QuickAddSetup(preferences[ACCOUNT], preferences[COLOR], preferences[SHOW_NAME] ?: true)
}

internal object WidgetStore {
    fun glanceId(context: Context, appWidgetId: Int): GlanceId = GlanceAppWidgetManager(context).getGlanceIdBy(appWidgetId)

    suspend fun balance(context: Context, appWidgetId: Int): BalanceSetup =
        WidgetKeys.balance(getAppWidgetState(context, PreferencesGlanceStateDefinition, glanceId(context, appWidgetId)))

    suspend fun quickAdd(context: Context, appWidgetId: Int): QuickAddSetup =
        WidgetKeys.quickAdd(getAppWidgetState(context, PreferencesGlanceStateDefinition, glanceId(context, appWidgetId)))

    suspend fun save(context: Context, appWidgetId: Int, setup: BalanceSetup) {
        val id = glanceId(context, appWidgetId)
        updateAppWidgetState(context, id) { it[WidgetKeys.ACCOUNTS] = setup.accountIds.map(Long::toString).toSet() }
        BalanceWidget().update(context, id)
    }

    suspend fun save(context: Context, appWidgetId: Int, setup: QuickAddSetup) {
        val id = glanceId(context, appWidgetId)
        updateAppWidgetState(context, id) { preferences ->
            setup.accountId?.let { preferences[WidgetKeys.ACCOUNT] = it } ?: preferences.remove(WidgetKeys.ACCOUNT)
            setup.color?.let { preferences[WidgetKeys.COLOR] = it } ?: preferences.remove(WidgetKeys.COLOR)
            preferences[WidgetKeys.SHOW_NAME] = setup.showName
        }
        QuickAddWidget().update(context, id)
    }
}

@EntryPoint
@InstallIn(SingletonComponent::class)
internal interface WidgetEntryPoint {
    fun holder(): DatabaseHolder

    fun repository(): LedgerRepository
}

internal fun Context.widgetEntry(): WidgetEntryPoint =
    EntryPointAccessors.fromApplication(applicationContext, WidgetEntryPoint::class.java)
