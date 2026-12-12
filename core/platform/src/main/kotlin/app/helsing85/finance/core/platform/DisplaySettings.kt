package app.helsing85.finance.core.platform

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.coroutines.flow.map

internal val Context.displayStore by preferencesDataStore(name = "display_settings")

enum class ThemeChoice { SYSTEM, LIGHT, DARK }

/**
 * A tab of the accounts list with the account groups it shows, by id. The old app stored group names because its
 * restore renumbered groups; Talarek's imports keep ids or replace everything, so ids hold.
 */
@Serializable
data class MainScreen(val name: String, val groupIds: List<Long> = emptyList())

/** How the app looks. It follows the system's dark theme until the user chooses otherwise. */
class DisplaySettings(private val context: Context) {
    val theme: Flow<ThemeChoice> = context.displayStore.data.map { stored ->
        stored[THEME]?.let { name -> ThemeChoice.entries.firstOrNull { it.name == name } } ?: ThemeChoice.SYSTEM
    }

    /** Whether the accounts list shows closed accounts, in a section of their own. Shown until hidden. */
    val showClosed: Flow<Boolean> = context.displayStore.data.map { it[SHOW_CLOSED] ?: true }

    suspend fun setShowClosed(show: Boolean) {
        context.displayStore.edit { it[SHOW_CLOSED] = show }
    }

    /** The accounts list's tabs; with fewer than two there are none. */
    val mainScreens: Flow<List<MainScreen>> = context.displayStore.data.map { stored ->
        stored[MAIN_SCREENS]?.let { runCatching { Json.decodeFromString<List<MainScreen>>(it) }.getOrNull() }.orEmpty()
    }

    suspend fun setMainScreens(screens: List<MainScreen>) {
        context.displayStore.edit { it[MAIN_SCREENS] = Json.encodeToString(screens) }
    }

    /** The tab last shown, kept between starts. */
    val mainScreenTab: Flow<Int> = context.displayStore.data.map { it[MAIN_SCREEN_TAB] ?: 0 }

    suspend fun setMainScreenTab(index: Int) {
        context.displayStore.edit { it[MAIN_SCREEN_TAB] = index }
    }

    /** Back on the accounts list leaves Talarek only when pressed twice within 2 seconds. Off until turned on. */
    val doubleBackToExit: Flow<Boolean> = context.displayStore.data.map { it[DOUBLE_BACK] ?: false }

    suspend fun setDoubleBackToExit(on: Boolean) {
        context.displayStore.edit { it[DOUBLE_BACK] = on }
    }

    /** The editor's account picker lists accounts under their groups. Off until turned on. */
    val accountsByGroup: Flow<Boolean> = context.displayStore.data.map { it[ACCOUNTS_BY_GROUP] ?: false }

    suspend fun setAccountsByGroup(on: Boolean) {
        context.displayStore.edit { it[ACCOUNTS_BY_GROUP] = on }
    }

    /** The filter an account's list was last left on, by its name; null until one was chosen. */
    fun accountFilter(accountId: Long): Flow<String?> = context.displayStore.data.map { it[accountFilterKey(accountId)] }

    suspend fun setAccountFilter(accountId: Long, filter: String) {
        context.displayStore.edit { it[accountFilterKey(accountId)] = filter }
    }

    /** Whether the payee and memo lists put the most used first, rather than going by name. */
    val entriesByUse: Flow<Boolean> = context.displayStore.data.map { it[ENTRIES_BY_USE] ?: false }

    suspend fun setEntriesByUse(on: Boolean) {
        context.displayStore.edit { it[ENTRIES_BY_USE] = on }
    }

    /** Payees and memos in the other direction: Z to A, or the least used first. */
    val entriesReversed: Flow<Boolean> = context.displayStore.data.map { it[ENTRIES_REVERSED] ?: false }

    suspend fun setEntriesReversed(on: Boolean) {
        context.displayStore.edit { it[ENTRIES_REVERSED] = on }
    }

    /** A deleted account's filter goes with it. */
    suspend fun forgetAccountFilter(accountId: Long) {
        context.displayStore.edit { it.remove(accountFilterKey(accountId)) }
    }

    /** Whether a report export's file name gets the report's dates (on at first) and the moment of export (off). */
    val reportExportNaming: Flow<Pair<Boolean, Boolean>> = context.displayStore.data.map { (it[EXPORT_RANGE] ?: true) to (it[EXPORT_TIME] ?: false) }

    /**
     * The report types whose saved reports are folded away on the reports list, by their codes. The folded ones are
     * kept rather than the open ones, so that every type starts open, also one that gets its first saved report.
     */
    val collapsedReportTypes: Flow<Set<String>> = context.displayStore.data.map { stored ->
        stored[COLLAPSED_REPORT_TYPES]?.split(',')?.filter { it.isNotEmpty() }?.toSet().orEmpty()
    }

    suspend fun setReportTypeCollapsed(code: String, collapsed: Boolean) {
        context.displayStore.edit { stored ->
            val now = stored[COLLAPSED_REPORT_TYPES]?.split(',')?.filter { it.isNotEmpty() }?.toSet().orEmpty()
            stored[COLLAPSED_REPORT_TYPES] = (if (collapsed) now + code else now - code).sorted().joinToString(",")
        }
    }

    /** The QIF and CSV choices last used, export and import, as text the Export files screen writes; null at first. */
    val fileChoices: Flow<String?> = context.displayStore.data.map { it[FILE_CHOICES] }

    suspend fun setFileChoices(text: String) {
        context.displayStore.edit { it[FILE_CHOICES] = text }
    }

    suspend fun setReportExportNaming(withRange: Boolean, withTime: Boolean) {
        context.displayStore.edit {
            it[EXPORT_RANGE] = withRange
            it[EXPORT_TIME] = withTime
        }
    }

    suspend fun setTheme(choice: ThemeChoice) {
        context.displayStore.edit { it[THEME] = choice.name }
    }

    private companion object {
        val THEME = stringPreferencesKey("theme")
        val SHOW_CLOSED = booleanPreferencesKey("show_closed_accounts")
        val MAIN_SCREENS = stringPreferencesKey("main_screens")
        fun accountFilterKey(accountId: Long) = stringPreferencesKey("account_filter_$accountId")
        val EXPORT_RANGE = booleanPreferencesKey("report_export_range")
        val EXPORT_TIME = booleanPreferencesKey("report_export_time")
        val FILE_CHOICES = stringPreferencesKey("file_choices")
        val COLLAPSED_REPORT_TYPES = stringPreferencesKey("collapsed_report_types")
        val ENTRIES_BY_USE = booleanPreferencesKey("entries_by_use")
        val ENTRIES_REVERSED = booleanPreferencesKey("entries_reversed")
        val DOUBLE_BACK = booleanPreferencesKey("double_back_to_exit")
        val ACCOUNTS_BY_GROUP = booleanPreferencesKey("accounts_by_group")
        val MAIN_SCREEN_TAB = androidx.datastore.preferences.core.intPreferencesKey("main_screen_tab")
    }
}
