package app.helsing85.finance

import android.app.Application
import android.content.Context
import app.helsing85.finance.core.platform.AppLanguage
import app.helsing85.finance.core.platform.AutoBackupWorker
import dagger.hilt.android.HiltAndroidApp

@HiltAndroidApp
class TalarekApplication : Application() {
    // Notifications and widgets speak the chosen language too.
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(AppLanguage.wrap(base))
    }

    override fun onCreate() {
        super.onCreate()
        AutoBackupWorker.schedule(this)
    }
}
