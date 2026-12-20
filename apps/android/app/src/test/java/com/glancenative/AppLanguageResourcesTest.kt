// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Phase 19E.1: structure of the translated resources (English in values/, Spanish in values-es/, same keys).
 * - values/ is the English fallback and values-es/ the Spanish text, with exactly the same translatable keys.
 * - The Spanish of every text that replaced a 0.9.2 literal is that literal, character for character (case A).
 */
class AppLanguageResourcesTest {
    private val res = File(checkNotNull(System.getProperty("ei.repoRoot"))).resolve("apps/android/app/src/main/res")
    private val entry = Regex("""<string name="([a-z0-9_]+)"( translatable="false")?>([^<]*)</string>""")

    private fun strings(folder: String, translatableOnly: Boolean = true): Map<String, String> =
        res.resolve(folder).listFiles { file -> file.extension == "xml" }.orEmpty().flatMap { file ->
            entry.findAll(file.readText()).filter { !translatableOnly || it.groupValues[2].isEmpty() }
                .map { it.groupValues[1] to it.groupValues[3].replace("\\'", "'") }.toList()
        }.toMap()

    @Test fun englishDefaultAndSpanishHaveTheSameKeys() {
        val english = strings("values"); val spanish = strings("values-es")
        assertTrue(english.isNotEmpty())
        assertEquals(english.keys.sorted(), spanish.keys.sorted())
        assertEquals("only Spanish and English folders exist", listOf("values", "values-es", "values-night"),
            res.listFiles { file -> file.isDirectory && file.name.startsWith("values") }.orEmpty().map { it.name }.sorted())
        assertEquals("unqualifiedResLocale=en", res.resolve("resources.properties").readText().trim())
    }

    @Test fun placeholdersMatchBetweenLanguages() {
        val english = strings("values"); val spanish = strings("values-es")
        val placeholder = Regex("""%\d+\$[sd]""")
        for ((key, text) in english) assertEquals(key, placeholder.findAll(text).map { it.value }.toSet(),
            placeholder.findAll(spanish.getValue(key)).map { it.value }.toSet())
    }

    @Test fun spanishTextsAreThe092Literals() {
        val spanish = strings("values-es")
        val literals = mapOf(
            "listener_name" to "GlanceNative · notificaciones",
            "settings_title" to "Ajustes",
            "settings_subtitle" to "Personalización, notificaciones, dispositivos, privacidad y diagnóstico.",
            "settings_external" to "Externo",
            "settings_personalization_title" to "Personalización",
            "settings_personalization_description" to "Tema, editor del HUD, imagen de tus gafas y batería",
            "settings_personalization_summary" to "Tema: %1\$s · editor del HUD · imagen de tus gafas",
            "settings_notifications_title" to "Notificaciones",
            "settings_notifications_description" to "Pantalla principal de las G2 y duración de los avisos",
            "settings_devices_title" to "Dispositivos y conexión",
            "settings_devices_description" to "Even G2, vínculo y opciones avanzadas del canal",
            "settings_privacy_title" to "Privacidad",
            "settings_privacy_description" to "Niveles L0–L4, permisos y protección de pantalla",
            "settings_diagnostics_title" to "Diagnóstico",
            "settings_diagnostics_description" to "Estado técnico del canal y del acceso de Android",
            "settings_report_title" to "Reportar un problema",
            "settings_report_description" to "Formulario externo y voluntario",
            "settings_about_title" to "Acerca de",
            "settings_about_description" to "Versión, proyecto y apoyo voluntario",
            "settings_report_unavailable" to "No hay ninguna app para abrir el formulario. Dirección: %1\$s",
            "about_version" to "Versión %1\$s (%2\$d)",
            "about_summary" to "Lleva tus notificaciones de Android, filtradas por ti, a las gafas Even G2. Proyecto independiente, sin " +
                "afiliación con Even Realities.",
            "about_open_source" to "Código abierto",
            "about_open_source_body" to "Software libre bajo la Licencia Pública General de GNU, versión 3 solamente (GPL-3.0-only). Código fuente: github.com/JuegaconCoda/GlanceNative",
            "about_third_party" to "Componentes de terceros: AndroidX, Jetpack Compose, Material 3 y Kotlin (Apache 2.0).",
            "about_support_title" to "Apoyar el proyecto",
            "about_support_body" to "GlanceNative es y seguirá siendo gratuita, sin funciones de pago ni publicidad. Si quieres, puedes apoyar " +
                "su desarrollo con una aportación voluntaria.",
            "about_support_button" to "Apoyar el proyecto",
            "about_support_unavailable" to "No hay ninguna app para abrir el enlace. Dirección: %1\$s",
            "context_filter_stop" to "Navegación", "context_filter_notice" to "General",
        )
        for ((key, text) in literals) assertEquals(key, text, spanish[key])
        // Language names are endonyms, identical in every language.
        val fixed = strings("values", translatableOnly = false)
        assertEquals("Español", fixed["language_spanish"]); assertEquals("English", fixed["language_english"])
    }
}
