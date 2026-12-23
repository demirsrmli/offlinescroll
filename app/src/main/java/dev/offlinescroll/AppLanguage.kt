package dev.offlinescroll

import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList

internal object AppLanguage {
    private fun preferences(context: Context) =
        context.getSharedPreferences("app_language", Context.MODE_PRIVATE)

    fun needsConfirmation(context: Context): Boolean =
        !preferences(context).contains("language") && frameworkTag(context) == null

    private fun frameworkTag(context: Context): String? =
        if (Build.VERSION.SDK_INT >= 33) context.getSystemService(LocaleManager::class.java)
            .applicationLocales.get(0)?.language else null

    fun suggested(context: Context): String {
        frameworkTag(context)?.let { return supported(it) }
        val stored = preferences(context).getString("language", null)
        return supported(stored ?: context.resources.configuration.locales.get(0)?.language)
    }

    private fun supported(language: String?) = if (language == "tr") "tr" else "en"

    fun attach(context: Context): Context {
        if (Build.VERSION.SDK_INT >= 33) return context
        val tag = suggested(context)
        if (context.resources.configuration.locales.get(0)?.language == tag) return context
        val configuration = Configuration(context.resources.configuration).apply {
            setLocales(LocaleList.forLanguageTags(tag))
        }
        return context.createConfigurationContext(configuration)
    }

    /** The framework handles actual configuration changes on Android 13 and later. */
    fun select(activity: MainActivity, tag: String) {
        val language = supported(tag)
        val current = activity.resources.configuration.locales.get(0)?.language
        preferences(activity).edit().putString("language", language).apply()
        if (Build.VERSION.SDK_INT >= 33) {
            val manager = activity.getSystemService(LocaleManager::class.java)
            val locales = LocaleList.forLanguageTags(language)
            if (manager.applicationLocales != locales) manager.applicationLocales = locales
        } else if (current != language) activity.recreate()
    }

    fun clear(activity: MainActivity) {
        preferences(activity).edit().clear().apply()
        if (Build.VERSION.SDK_INT >= 33) {
            activity.getSystemService(LocaleManager::class.java).applicationLocales = LocaleList.getEmptyLocaleList()
        } else if (suggested(activity.applicationContext) != activity.resources.configuration.locales.get(0)?.language) {
            activity.recreate()
        }
    }
}
