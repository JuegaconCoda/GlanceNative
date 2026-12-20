// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative.context

import com.glancenative.context.ContextCategory.*
import org.junit.Assert.*
import org.junit.Test

class ContextCatalogTest {
    private fun classify(title: String? = null, body: String? = null, source: String = "org.example.unknown",
        filters: Set<ContextFilter> = emptySet(), category: String? = null, progress: Boolean = false,
        style: ContextStyle = ContextStyle.NONE): ContextFinding {
        val lines = listOfNotNull(title?.let { ContextLine(ContextOrigin.TITLE, it) },
            body?.let { ContextLine(ContextOrigin.TEXT, it) })
        return ContextRules.classify(ContextRuleInput(category, ContextSignals(style, progress = progress), lines,
            emptySet(), false, filters, source))
    }

    @Test fun `local package hints require independent evidence from the current notice`() {
        assertEquals(ContextReason.CATALOG_MATCH, classify("Nuevo mensaje de Persona de prueba", source = "com.whatsapp").reason)
        assertEquals(MESSAGE, classify("Nuevo mensaje de Persona de prueba", source = "com.whatsapp").category)
        assertEquals(CALL, classify("Incoming voice call: Test", source = "com.whatsapp").category)
        assertEquals(ContextState.CALL_MISSED, classify("Llamada perdida: Prueba", source = "com.whatsapp").state)
        assertEquals(GENERIC, classify("Backup report", source = "com.whatsapp").category)
        assertEquals(GENERIC, classify("New message from Test", source = "com.whatsapp.unverified").category)
        assertEquals(WORKOUT, classify("Serie 2/5", source = "com.hevy").category)
        assertEquals(GENERIC, classify("Serie 2/5").category)
    }

    @Test fun `unknown packages recognize exact bilingual labels using the same rules`() {
        val cases = listOf(
            Triple(CALENDAR, "Evento de calendario: Prueba", "Upcoming calendar event: Test"),
            Triple(REMINDER, "Recordatorio de tarea: Prueba", "Task reminder: Test"),
            Triple(RIDE, "Tu conductor ha llegado", "Your ride is confirmed"),
            Triple(HOME, "AUTOMATIZACIÓN\u00a0EJECUTADA", "Smart home device offline: Test"),
            Triple(PARCEL, "Paquete en reparto", "Order delivered"),
            Triple(WEATHER, "Alerta meteorológica", "Weather warning"),
            Triple(DOWNLOAD, "Descarga completada", "Download complete"),
            Triple(TRANSFER, "Copia de seguridad completada", "File transfer complete"),
            Triple(SECURITY, "Inicio de sesión sospechoso", "Suspicious sign-in"),
            Triple(EMAIL, "Nuevo correo electrónico", "New email"),
            Triple(SPORTS, "Marcador en directo", "Full-time score"),
            Triple(BANKING, "Pago con tarjeta", "Card payment"),
        )
        cases.forEach { (expected, es, en) ->
            assertEquals(es, expected, classify(es).category)
            assertEquals(en, expected, classify(en).category)
        }
        assertEquals(CALENDAR, classify(category = "event").category)
        assertEquals(REMINDER, classify(category = "reminder").category)
        assertEquals(EMAIL, classify(category = "email").category)
        assertEquals(PUBLIC_TRANSPORT, classify("Toma el autobús B12").category)
    }

    @Test fun `manual sets constrain structured and text candidates and leave ties neutral`() {
        val manual = setOf(ContextFilter.MESSAGES, ContextFilter.PHONE, ContextFilter.EMAIL)
        assertEquals(ContextReason.FILTER_EXCLUDED, classify("Alerta meteorológica", filters = manual).reason)
        assertEquals(ContextReason.FILTER_EXCLUDED, classify("Nuevo correo", filters = setOf(ContextFilter.MESSAGES),
            style = ContextStyle.CALL).reason)
        assertEquals(ContextReason.CONFLICT, classify("Nuevo mensaje", "Incoming call: Test", filters = manual).reason)
        assertEquals(MESSAGE, classify("Nuevo mensaje", "Incoming call: Test", filters = setOf(ContextFilter.MESSAGES)).category)
        assertEquals(EMAIL, classify("New email", filters = manual).category)
    }

    @Test fun `percentages and unrelated headings do not imply maneuvers or states`() {
        assertEquals(ContextReason.LOCATION_SHARING, classify("Compartiendo ubicación", "Gira a la derecha en 150 m",
            filters = setOf(ContextFilter.NAVIGATION)).reason)
        assertEquals(ContextReason.LOCATION_SHARING, classify("Gira a la derecha en 150 m", category = "location_sharing").reason)
        assertEquals(GENERIC, classify("Servicio interrumpido", filters = setOf(ContextFilter.TRANSIT)).category)
        assertEquals(GENERIC, classify("Consulta la llamada de ayer", filters = setOf(ContextFilter.PHONE)).category)
        assertEquals(GENERIC, classify("Batería 42%", progress = true).category)
        assertEquals(GENERIC, classify("Descargando: Prueba").category)
        assertEquals(DOWNLOAD, classify("Descargando: Prueba", progress = true).category)
        assertEquals(TRANSFER, classify("Backup in progress", progress = true).category)
    }
}
