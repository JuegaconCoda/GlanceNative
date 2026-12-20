// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative

import android.content.Context
import androidx.annotation.StringRes
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Phase 19A.1: pure model of the Settings tab, the app theme preference and the external links. Kept free of Compose
 * so the order, defaults and exact URLs are covered by JVM tests.
 */
internal enum class ThemeMode(val storage: String, @StringRes val label: Int) {
    SYSTEM("system", R.string.theme_system),
    LIGHT("light", R.string.theme_light),
    DARK("dark", R.string.theme_dark);

    companion object {
        /** Unknown or missing values follow the system, which is what every install did before 19A.1. */
        fun parse(raw: String?): ThemeMode = entries.firstOrNull { it.storage == raw } ?: SYSTEM
    }
}

internal object ThemePreference {
    // Internal storage name kept by the 19B rename (an existing install keeps its saved theme).
    private const val FILE = "even_intelligence_ui"
    private const val KEY = "theme_mode"
    private val mode = MutableStateFlow<ThemeMode?>(null)
    val state: StateFlow<ThemeMode?> get() = mode

    /** Read once before the first frame so the chosen theme is used from the start. */
    fun load(context: Context): ThemeMode =
        mode.value ?: ThemeMode.parse(context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(KEY, null)).also { mode.value = it }

    fun set(context: Context, next: ThemeMode) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit { putString(KEY, next.storage) }
        mode.value = next
    }
}

/** Exact external addresses (owner's decision). Opened only when the user taps them; nothing is attached or sent. */
internal object ExternalLinks {
    const val REPORT_PROBLEM = "https://docs.google.com/forms/d/e/1FAIpQLScm2mD9zT83xO_x-bN5mTavqEZsrNEkXUIpwGjGo9g6tmKu7A/viewform?usp=header"
    const val SUPPORT_PROJECT = "https://ko-fi.com/coda31641yt"

    /** Never throws: a phone without a browser (or a blocked intent) returns false so the UI can explain it. */
    fun open(url: String, launch: (String) -> Unit): Boolean = try {
        launch(url); true
    } catch (_: RuntimeException) { false }
}

/**
 * Settings sections in their mandatory order. [page] is false for the direct external link. 19E.1: titles and
 * descriptions are string resources (pilot of the translation; Spanish in values-es is the 0.9.2 text) and LANGUAGE is
 * new, right after Personalización.
 */
internal enum class SettingsSection(@StringRes val title: Int, @StringRes val description: Int, val page: Boolean = true) {
    PERSONALIZATION(R.string.settings_personalization_title, R.string.settings_personalization_description),
    LANGUAGE(R.string.settings_language_title, R.string.settings_language_description),
    NOTIFICATIONS(R.string.settings_notifications_title, R.string.settings_notifications_description),
    DEVICES(R.string.settings_devices_title, R.string.settings_devices_description),
    PRIVACY(R.string.settings_privacy_title, R.string.settings_privacy_description),
    DIAGNOSTICS(R.string.settings_diagnostics_title, R.string.settings_diagnostics_description),
    REPORT(R.string.settings_report_title, R.string.settings_report_description, page = false),
    ABOUT(R.string.settings_about_title, R.string.settings_about_description);

    companion object {
        fun parse(raw: String?): SettingsSection? = entries.firstOrNull { it.name == raw && it.page }
    }
}

/** Back from a Settings sub-page returns to the Settings list; from the list it leaves Settings as before. */
internal fun settingsBack(current: SettingsSection?): SettingsSection? = null.takeIf { current != null }
