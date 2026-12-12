package app.helsing85.finance.core.platform

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class SettingsTransferTest {
    private val context = RuntimeEnvironment.getApplication()
    private val transfer = SettingsTransfer(context, afterApply = {})

    @Test
    fun `settings travel without secrets and come back over other values`(): Unit = runBlocking {
        context.displayStore.edit {
            it[stringPreferencesKey("theme")] = "DARK"
            it[stringPreferencesKey("account_filter_7")] = "UNRECONCILED"
        }
        context.backupStore.edit {
            it[intPreferencesKey("keep_backups")] = 5
            it[stringPreferencesKey("sealed_password")] = "secret"
            it[stringPreferencesKey("mirror_folder")] = "content://folder"
        }
        context.sftpStore.edit {
            it[stringPreferencesKey("host")] = "nas.local"
            it[stringPreferencesKey("sealed_password")] = "secret"
            it[booleanPreferencesKey("send_manual_backup")] = true
        }
        context.lockStore.edit {
            it[booleanPreferencesKey("on")] = true
            it[booleanPreferencesKey("secure_window")] = true
        }
        val text = transfer.snapshot()
        assertThat(text).doesNotContain("secret")
        assertThat(text).doesNotContain("content://")
        assertThat(text).contains("nas.local")

        // Changed afterwards: a theme, a new filter, retention off; the folder and passwords are this phone's.
        context.displayStore.edit {
            it[stringPreferencesKey("theme")] = "LIGHT"
            it[stringPreferencesKey("account_filter_9")] = "THIS_MONTH"
        }
        context.backupStore.edit { it.remove(intPreferencesKey("keep_backups")) }
        context.lockStore.edit { it[booleanPreferencesKey("on")] = false }

        assertThat(transfer.apply(text)).isEqualTo(LanguageChoice.SYSTEM)
        val display = context.displayStore.data.first()
        assertThat(display[stringPreferencesKey("theme")]).isEqualTo("DARK")
        assertThat(display[stringPreferencesKey("account_filter_7")]).isEqualTo("UNRECONCILED")
        assertThat(display[stringPreferencesKey("account_filter_9")]).isNull()
        val backup = context.backupStore.data.first()
        assertThat(backup[intPreferencesKey("keep_backups")]).isEqualTo(5)
        assertThat(backup[stringPreferencesKey("sealed_password")]).isEqualTo("secret")
        assertThat(backup[stringPreferencesKey("mirror_folder")]).isEqualTo("content://folder")
        assertThat(context.sftpStore.data.first()[booleanPreferencesKey("send_manual_backup")]).isTrue()
        assertThat(context.lockStore.data.first()[booleanPreferencesKey("on")]).isFalse()
    }

    @Test
    fun `text that is not settings changes nothing`(): Unit = runBlocking {
        context.displayStore.edit { it[stringPreferencesKey("theme")] = "DARK" }
        assertThat(transfer.apply("not json")).isNull()
        assertThat(context.displayStore.data.first()[stringPreferencesKey("theme")]).isEqualTo("DARK")
    }
}
