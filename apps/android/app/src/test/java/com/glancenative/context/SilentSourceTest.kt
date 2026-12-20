// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative.context

import com.glancenative.content.AppContentPolicy
import com.glancenative.content.ContentField
import com.glancenative.content.ContentInput
import com.glancenative.content.ContentLevel
import com.glancenative.content.ContentTimes
import com.glancenative.content.LocalContentSession
import com.glancenative.advanced.AdvancedText
import com.glancenative.durable.projectDurableSnapshot
import org.junit.Assert.*
import org.junit.Test

/**
 * 19D.1.2 (rule of the owner): when the source notification is still active and simply has not been updated, the HUD keeps
 * what it last showed. Silence is simulated with the injected clock (no real waiting): 30 s, 2 min and 10 min.
 * Synthetic text only.
 */
class SilentSourceTest {
    private val source = "org.example.synthetic"
    private val full = AppContentPolicy(ContentLevel.ALL_STANDARD_CONTENT, transmit = true, advanced = true)
    private var elapsed = 0L
    private val session = LocalContentSession(mapOf(source to full), true, { elapsed }, { 1_700_000_000_000 + elapsed }, habitual = true)
    private var post = 100L
    private val silences = listOf(30_000L, 120_000L, 600_000L)
    private fun input(text: String?, category: String?) = object : ContentInput {
        override fun contains(field: ContentField) = field == ContentField.TEXT && text != null
        override fun read(field: ContentField) = text
        override fun times() = ContentTimes()
        override fun category() = category
        override fun advanced() = AdvancedText(emptyList())
    }
    private fun emit(text: String?, category: String? = null, signals: ContextSignals = ContextSignals(), key: String = "one") {
        session.receive(source, false, true, { key }, { input(text, category) }, { ++post }, readContextSignals = { signals })
    }
    private fun hud(key: String = "one") = session.contextHud(session.transmittable().first())
    private fun remove() = session.receive(source, true, true, { "one" }, { error("read after removal") }, { ++post })
    private fun ContextHud.value(field: ContextField) = fields[field]?.value

    @Test fun `slow navigation keeps its instruction and never falls back to a waiting text`() {
        emit("En 500 m, gira a la izquierda", "navigation")
        val epoch = "a".repeat(32)
        for (silence in silences) {
            elapsed = silence
            val held = hud()!!
            assertEquals(HudTemplate.NAVIGATION, held.template)
            assertEquals(ContextState.NAVIGATING, held.state)
            assertEquals("left", held.value(ContextField.DIRECTION))
            assertEquals("500 m", held.value(ContextField.DISTANCE))
            // The signed projection to the plugin carries the same last instruction (a neutral template has fields {}).
            assertTrue(projectDurableSnapshot(session, epoch, 0, false, 5)!!.body.contains("\"DISTANCE\":\"500 m\""))
        }
    }

    @Test fun `a fresher instruction replaces the held one at once`() {
        emit("En 500 m, gira a la izquierda", "navigation")
        elapsed = 600_000L
        assertEquals("500 m", hud()!!.value(ContextField.DISTANCE))
        emit("En 250 m, gira a la izquierda", "navigation")
        val updated = hud()!!
        assertEquals("250 m", updated.value(ContextField.DISTANCE))
        assertEquals("left", updated.value(ContextField.DIRECTION))
    }

    @Test fun `removal by the source ends the held instruction`() {
        emit("En 500 m, gira a la izquierda", "navigation")
        elapsed = 600_000L
        assertNotNull(hud())
        remove()
        assertNull(session.transmittable().firstOrNull()?.let { session.contextHud(it) })
    }

    @Test fun `an explicit arrival is held and a changed revision with no instruction is not silence`() {
        emit("En 500 m, gira a la izquierda", "navigation")
        elapsed = 5_000L
        emit("Has llegado a tu destino", "navigation")
        for (silence in silences) { elapsed = silence; assertEquals(ContextState.ARRIVED, hud()!!.state) }
        // A new revision that carries no recognizable instruction is the source changing (not silence): only then the neutral layout.
        emit("Calculando ruta", "navigation")
        elapsed += 1_000L
        val neutral = hud()
        assertTrue(neutral == null || neutral.fields.isEmpty())
    }

    @Test fun `transit keeps the boarding instruction while the source is silent`() {
        emit("Toma el autobús A-17 en Parada de prueba")
        for (silence in silences) {
            elapsed = silence
            val held = hud()!!
            assertEquals(HudTemplate.TRANSIT, held.template)
            assertEquals("A-17", held.value(ContextField.LINE))
        }
    }

    @Test fun `text that the source publishes itself is never replaced or suppressed`() {
        // "esperando línea" style text is the source's own text: it carries no service evidence, so the plain card draws it unchanged.
        emit("Esperando línea")
        assertNull(hud())
        elapsed = 600_000L
        assertNull(hud())
    }

    @Test fun `message call and media keep their template during silence`() {
        emit("Nos vemos a las cinco", signals = ContextSignals(ContextStyle.MESSAGING), key = "m")
        emit("Llamada entrante", signals = ContextSignals(ContextStyle.CALL, ContextCallType.INCOMING), key = "c")
        emit("Pista de prueba", signals = ContextSignals(ContextStyle.MEDIA), key = "p")
        val expected = setOf(HudTemplate.MESSAGE, HudTemplate.CALL, HudTemplate.MEDIA)
        for (silence in silences) {
            elapsed = silence
            val templates = session.transmittable().mapNotNull { session.contextHud(it)?.template }.toSet()
            assertEquals(expected, templates)
        }
    }

    @Test fun `a timer past its published count keeps the timer layout without inventing a count`() {
        emit("Temporizador: 0:10")
        for (silence in silences) {
            elapsed = silence
            val held = hud()!!
            assertEquals(HudTemplate.TIMER, held.template)
            assertNull(held.state)
            assertNull(held.value(ContextField.REMAINING_SECONDS))
        }
    }

    @Test fun `an unrecognized notification stays on the plain card at any silence`() {
        emit("Mensaje sin estructura", "promo")
        for (silence in silences) { elapsed = silence; assertNull(hud()) }
    }
}
