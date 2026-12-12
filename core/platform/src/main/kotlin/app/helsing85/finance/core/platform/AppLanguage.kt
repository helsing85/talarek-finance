package app.helsing85.finance.core.platform

import android.app.Activity
import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import java.util.Locale

/** The languages Talarek is written in; [SYSTEM] follows the phone, falling back to English. */
enum class LanguageChoice(val tag: String?) {
    SYSTEM(null),
    ENGLISH("en"),
    POLISH("pl"),
}

/**
 * Talarek's own language, apart from the phone's. From Android 13 it is the system's per-app language, which Android
 * keeps and applies itself, and which its settings also show. Before that, Talarek keeps the choice and applies it to
 * every context it creates: the application's, for notifications and widgets, and each activity's.
 */
object AppLanguage {
    private const val PREFERENCES = "language"
    private const val KEY = "tag"

    fun current(context: Context): LanguageChoice {
        val tag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.getSystemService(LocaleManager::class.java).applicationLocales.takeUnless { it.isEmpty }?.get(0)?.language
        } else {
            context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).getString(KEY, null)?.let { Locale.forLanguageTag(it).language }
        }
        return LanguageChoice.entries.firstOrNull { it.tag != null && it.tag == tag } ?: LanguageChoice.SYSTEM
    }

    /**
     * Applies [choice] at once: Android redraws the screens from 13 on, and before that [activity] is recreated. Only
     * the language changes: the phone's country stays, so weeks start, and numbers look, as where the user is.
     */
    fun set(activity: Activity, choice: LanguageChoice) {
        val tag = choice.tag?.let { language -> systemLocale().country.takeIf { it.isNotEmpty() }?.let { "$language-$it" } ?: language }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            activity.getSystemService(LocaleManager::class.java).applicationLocales =
                tag?.let { LocaleList.forLanguageTags(it) } ?: LocaleList.getEmptyLocaleList()
        } else {
            // Committed at once, since the next context is made right away.
            activity.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit().putString(KEY, tag).commit()
            if (choice == LanguageChoice.SYSTEM) Locale.setDefault(systemLocale())
            activity.recreate()
        }
    }

    /**
     * Before Android 13, [base] in the chosen language; from 13, Android does this itself and [base] is returned. Use
     * it in `attachBaseContext` of the application and of every activity.
     */
    fun wrap(base: Context): Context {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return base
        val tag = base.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).getString(KEY, null) ?: return base
        val locale = Locale.forLanguageTag(tag)
        // Dates and amounts are formatted with the default locale, so they follow too.
        Locale.setDefault(locale)
        val configuration = Configuration(base.resources.configuration).apply { setLocale(locale) }
        return base.createConfigurationContext(configuration)
    }

    private fun systemLocale(): Locale = android.content.res.Resources.getSystem().configuration.locales[0]
}
