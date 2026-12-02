package com.glancenative

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Phase 19A.1: pure model of the Settings tab, the app theme preference and the external links. Kept free of Compose
 * so the order, defaults and exact URLs are covered by JVM tests.
 */
internal enum class ThemeMode(val storage: String, val label: String) {
    SYSTEM("system", "Seguir configuración del sistema"),
    LIGHT("light", "Claro"),
    DARK("dark", "Oscuro");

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

/** Settings sections in their mandatory order. [page] is false for the direct external link. */
internal enum class SettingsSection(val title: String, val description: String, val page: Boolean = true) {
    PERSONALIZATION("Personalización", "Tema, editor del HUD, imagen de tus gafas y batería"),
    NOTIFICATIONS("Notificaciones", "Pantalla principal de las G2 y duración de los avisos"),
    DEVICES("Dispositivos y conexión", "Even G2, vínculo y opciones avanzadas del canal"),
    PRIVACY("Privacidad", "Niveles L0–L4, permisos y protección de pantalla"),
    DIAGNOSTICS("Diagnóstico", "Estado técnico del canal y del acceso de Android"),
    REPORT("Reportar un problema", "Formulario externo y voluntario", page = false),
    ABOUT("Acerca de", "Versión, proyecto y apoyo voluntario");

    companion object {
        fun parse(raw: String?): SettingsSection? = entries.firstOrNull { it.name == raw && it.page }
    }
}

/** Back from a Settings sub-page returns to the Settings list; from the list it leaves Settings as before. */
internal fun settingsBack(current: SettingsSection?): SettingsSection? = null.takeIf { current != null }
