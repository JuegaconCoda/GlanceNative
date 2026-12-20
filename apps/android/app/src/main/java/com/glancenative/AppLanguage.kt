// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative

import android.app.LocaleManager
import android.content.Context
import android.content.res.Resources
import android.os.Build
import android.text.format.DateFormat
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.edit
import androidx.core.os.LocaleListCompat
import java.util.Locale

/**
 * Phase 19E.1: the app language chosen in Ajustes -> Idioma. Only Spanish and English exist. «System» follows the
 * phone; any phone language other than Spanish or English falls back to English (owner decision D18 Q2), which is why
 * the unqualified res/values folder is English and Spanish lives in res/values-es.
 */
internal enum class AppLanguage(val storage: String, val tag: String?) {
    SYSTEM("system", null),
    SPANISH("es", "es"),
    ENGLISH("en", "en");

    companion object {
        /** Unknown or missing values follow the system, which is what every install did before 19E.1. */
        fun parse(raw: String?): AppLanguage = entries.firstOrNull { it.storage == raw } ?: SYSTEM

        /** From AppCompat / LocaleManager tags; an empty list means «follow the system». */
        fun fromTags(tags: String?): AppLanguage = when (languageOf(tags?.split(',')?.firstOrNull())) {
            "es" -> SPANISH
            "en" -> ENGLISH
            else -> SYSTEM
        }
    }
}

/** Primary language subtag in lower case ("es-419" -> "es", "en_US" -> "en"), or null for a blank tag. */
internal fun languageOf(tag: String?): String? =
    tag?.trim()?.substringBefore('-')?.substringBefore('_')?.lowercase(Locale.ROOT)?.takeIf { it.isNotEmpty() }

/**
 * The language the app actually shows, as sent to the plugin: "es" or "en". An explicit choice wins. «System» takes the
 * first entry of the phone's language list that is Spanish or English, as Android's resource matching does with a
 * values-es folder and an English default; with neither in the list it is English (Q2).
 */
internal fun effectiveLocale(choice: AppLanguage, systemTags: List<String>): String =
    choice.tag ?: systemTags.firstNotNullOfOrNull { tag -> languageOf(tag)?.takeIf { it == "es" || it == "en" } } ?: "en"

/** Protocol 13 presentation fields (19E.1). Values are closed sets, so the JSON never needs escaping. */
internal data class PresentationEnvironment(val locale: String, val clock: String) {
    init {
        require(locale == "es" || locale == "en") { "locale" }
        require(clock == "12" || clock == "24") { "clock" }
    }
    fun json() = ""","locale":"$locale","clock":"$clock""""

    companion object {
        /** Only used if the app context is gone while a snapshot is projected; Spanish and 24 h, the 0.9.x behaviour. */
        val FALLBACK = PresentationEnvironment("es", "24")
        fun of(locale: String, is24Hour: Boolean) = PresentationEnvironment(locale, if (is24Hour) "24" else "12")
    }
}

internal object LanguagePreference {
    // Same private file as the theme. Below Android 13 this mirror is what the local channel reads (AppCompat keeps
    // its own copy for the activity); from Android 13 the system LocaleManager is the source of truth.
    private const val FILE = "even_intelligence_ui"
    private const val KEY = "app_language"

    fun choice(context: Context): AppLanguage = if (Build.VERSION.SDK_INT >= 33) {
        AppLanguage.fromTags(runCatching { context.getSystemService(LocaleManager::class.java)?.applicationLocales?.toLanguageTags() }.getOrNull())
    } else {
        AppLanguage.parse(context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(KEY, null))
    }

    /** Must run on the main thread: AppCompat recreates the activity (below 13) or Android does (13+). */
    fun set(context: Context, language: AppLanguage) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit { putString(KEY, language.storage) }
        AppCompatDelegate.setApplicationLocales(language.tag?.let(LocaleListCompat::forLanguageTags) ?: LocaleListCompat.getEmptyLocaleList())
    }

    /**
     * The phone's own language list, never the app override. From Android 13 the system resources already carry the
     * per-app locale, so the list comes from LocaleManager; below 13 AppCompat only changes the activity configuration.
     */
    fun systemTags(context: Context): List<String> {
        val tags = if (Build.VERSION.SDK_INT >= 33) {
            runCatching { context.getSystemService(LocaleManager::class.java)?.systemLocales?.toLanguageTags() }.getOrNull()
        } else null
        return (tags ?: Resources.getSystem().configuration.locales.toLanguageTags()).split(',').filter(String::isNotBlank)
    }

    fun environment(context: Context): PresentationEnvironment =
        PresentationEnvironment.of(effectiveLocale(choice(context), systemTags(context)), DateFormat.is24HourFormat(context))
}
