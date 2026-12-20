// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative.context

import com.glancenative.advanced.AdvancedText
import com.glancenative.content.AppContentPolicy
import com.glancenative.content.ContentField
import com.glancenative.content.ContentInput
import com.glancenative.content.ContentLevel
import com.glancenative.content.ContentTimes
import com.glancenative.content.LocalContentSession
import com.glancenative.durable.projectDurableSnapshot
import org.junit.Assert.*
import org.junit.Test

/**
 * 19D.1.3, «retener no es congelar la privacidad». A card held by the 19D.1.2 silence rule (source still active, no update)
 * is re-evaluated at once with the current configuration: level, authorization, pause, filters. Also the identity cap with
 * held cards, and Hevy-style rest and workout during long silences. Time is the injected clock; text is synthetic.
 */
class RetainedContentTest {
    private val chat = "org.example.chat"
    private val other = "org.example.other"
    private val hevy = "com.hevy"
    private fun policy(level: ContentLevel, filters: Set<ContextFilter> = emptySet()) =
        AppContentPolicy(level, transmit = true, advanced = level == ContentLevel.ALL_STANDARD_CONTENT, contextFilters = filters)
    private var elapsed = 0L
    private val session = LocalContentSession(
        mapOf(chat to policy(ContentLevel.TITLE_AND_TEXT), other to policy(ContentLevel.ALL_STANDARD_CONTENT),
            hevy to policy(ContentLevel.ALL_STANDARD_CONTENT)),
        true, { elapsed }, { 1_700_000_000_000 + elapsed }, habitual = true)
    private var post = 100L
    private val silences = listOf(120_000L, 600_000L, 1_800_000L)
    private val secret = "Texto privado de prueba"

    private fun input(text: String?, title: String?, category: String?) = object : ContentInput {
        override fun contains(field: ContentField) = field == ContentField.TEXT && text != null || field == ContentField.TITLE && title != null
        override fun read(field: ContentField) = if (field == ContentField.TITLE) title else text
        override fun times() = ContentTimes()
        override fun category() = category
        override fun advanced() = AdvancedText(emptyList())
    }
    private fun emit(source: String, text: String?, title: String? = null, category: String? = null, key: String = "one",
        signals: ContextSignals = ContextSignals(), reconstructed: Boolean = false) =
        session.receive(source, false, true, { key }, { input(text, title, category) }, { ++post },
            reconstructed = reconstructed, readContextSignals = { signals })
    private fun frames(source: String) = session.transmittable().filter { it.content.source == source }
    private fun hud(source: String) = frames(source).singleOrNull()?.let(session::contextHud)
    private fun body(protocol: Int = 12) = projectDurableSnapshot(session, "a".repeat(32), 0, false, protocol)?.body.orEmpty()

    /** A WhatsApp-like message held at L3 through a long silence (plain card: L3 reads no MessagingStyle). */
    private fun heldMessage() {
        emit(chat, secret, title = "Contacto de prueba", category = "msg")
        elapsed = 600_000L
        assertEquals(ContentLevel.TITLE_AND_TEXT, frames(chat).single().content.level)
        assertTrue(body().contains(secret))
    }

    @Test fun `case A a held L3 card lowered to L1 shows only L1 at once on the wire`() {
        heldMessage()
        val before = session.wireRevision()
        session.updatePolicy(chat, policy(ContentLevel.NOTICE_ONLY))
        // The single re-evaluation point drops every frame, context entry and page of the source and moves the wire revision.
        assertTrue(session.wireRevision() > before)
        // Isolate the invalidation from the level filter of transmittable(): the ledger and presentation forgot the card too.
        assertTrue(session.contextDiagnostics().none { it.observation.source == chat })
        assertNull(session.presentation().primary)
        assertTrue(frames(chat).isEmpty())
        assertFalse(body().contains(secret))
        assertFalse(body().contains("Contacto de prueba"))
        // The runtime then re-reads the still active notification at the new level (refreshActive, reconstructed).
        emit(chat, secret, title = "Contacto de prueba", category = "msg", reconstructed = true)
        val card = frames(chat).single()
        assertEquals(ContentLevel.NOTICE_ONLY, card.content.level)
        assertNull(session.contextHud(card))
        val wire = body()
        assertFalse(wire.contains(secret))
        assertFalse(wire.contains("Contacto de prueba"))
        assertTrue(wire.contains("\"level\":1"))
        // No bubble re-opens for a re-read: it is the same notice, not a new one.
        assertNull(session.presentation().bubble)
    }

    @Test fun `case B a held L1 card lowered to L0 is withdrawn`() {
        session.updatePolicy(chat, policy(ContentLevel.NOTICE_ONLY))
        emit(chat, secret, category = "msg")
        elapsed = 600_000L
        assertEquals(1, frames(chat).size)
        // L0 is never transmitted: AppPolicies stores transmit = false and the runtime passes no policy (null).
        session.updatePolicy(chat, null)
        assertTrue(frames(chat).isEmpty())
        assertFalse(body().contains(chat))
        // Withdrawn means not read again: no key, no content.
        session.receive(chat, false, true, { error("L0 key") }, { error("L0 content") })
        assertTrue(frames(chat).isEmpty())
    }

    @Test fun `case C a held card of an app that stops being authorized is withdrawn`() {
        heldMessage()
        session.updatePolicy(chat, null)
        assertTrue(frames(chat).isEmpty())
        assertTrue(session.contextDiagnostics().none { it.observation.source == chat })
        assertFalse(body().contains(secret))
    }

    @Test fun `case D pausing erases the held card`() {
        heldMessage()
        session.close("STOPPED")
        assertTrue(session.transmittable().isEmpty())
        assertTrue(session.contextDiagnostics().isEmpty())
        assertNull(projectDurableSnapshot(session, "a".repeat(32), 0, false, 12)?.body?.takeIf { it.contains(secret) })
    }

    @Test fun `case E raising the level never promotes what was read at the lower level`() {
        session.updatePolicy(chat, policy(ContentLevel.NOTICE_ONLY))
        emit(chat, secret, title = "Contacto de prueba", category = "msg")
        elapsed = 600_000L
        val lowFrame = frames(chat).single()
        session.updatePolicy(chat, policy(ContentLevel.TITLE_AND_TEXT))
        // The L1 frame is discarded, not upgraded: until Android hands the notice again there is nothing of it to show.
        assertTrue(frames(chat).isEmpty())
        assertNull(session.contextHud(lowFrame))
        assertFalse(body().contains(secret))
        // Only a fresh read at the new level (the runtime's re-read of the active notification, or the next update) shows L3.
        emit(chat, secret, title = "Contacto de prueba", category = "msg", reconstructed = true)
        assertEquals(ContentLevel.TITLE_AND_TEXT, frames(chat).single().content.level)
        assertTrue(body().contains(secret))
    }

    @Test fun `case F a filter that now excludes the held context withdraws its template`() {
        emit(other, "En 500 m, gira a la izquierda", category = "navigation")
        elapsed = 600_000L
        assertEquals(HudTemplate.NAVIGATION, hud(other)?.template)
        session.updatePolicy(other, policy(ContentLevel.ALL_STANDARD_CONTENT, setOf(ContextFilter.MESSAGES)))
        // The held instruction is gone at once; the notice keeps only its plain authorized card.
        assertNull(hud(other))
        assertFalse(body().contains("\"template\":\"NAVIGATION\""))
        assertTrue(frames(other).single().content.level == ContentLevel.ALL_STANDARD_CONTENT)
        // Allowing the context again does not revive the old instruction (like case E): the next update of the source does.
        session.updatePolicy(other, policy(ContentLevel.ALL_STANDARD_CONTENT, setOf(ContextFilter.NAVIGATION)))
        assertNull(hud(other))
        session.rulesChanged()
        assertNull(hud(other))
        emit(other, "En 300 m, gira a la izquierda", category = "navigation")
        assertEquals("300 m", hud(other)?.fields?.get(ContextField.DISTANCE)?.value)
    }

    @Test fun `case G the identity cap still evicts held cards following the current policy`() {
        val cap = LocalContentSession.MAX_IDENTITIES
        repeat(cap) { emit(other, "En ${it + 1}00 m, gira a la izquierda", category = "navigation", key = "k$it"); elapsed += 1_000L }
        elapsed = 1_800_000L
        assertEquals(cap, frames(other).size)
        val shown = session.presentation()
        // Policy: the oldest notice that is not on display (pages, primary) is evicted, held or not.
        val protected = shown.pages + listOfNotNull(shown.primary)
        assertTrue(protected.isNotEmpty())
        val oldest = frames(other).filter { it.occurrence !in protected }.minBy { it.receivedMs }
        emit(other, "En 50 m, gira a la derecha", category = "navigation", key = "new")
        val now = frames(other)
        assertEquals(cap, now.size)
        assertTrue(now.none { it.occurrence == oldest.occurrence })
        assertTrue(protected.all { kept -> now.any { it.occurrence == kept } })
        assertTrue(now.any { session.contextHud(it)?.fields?.get(ContextField.DISTANCE)?.value == "50 m" })
        assertTrue(session.contextDiagnostics().size <= cap)
    }

    @Test fun `case H a pinned held card is not evicted by the cap`() {
        val cap = LocalContentSession.MAX_IDENTITIES
        emit(other, "En 900 m, gira a la izquierda", category = "navigation", key = "pinned")
        val pinned = frames(other).single().occurrence
        assertTrue(session.setPin(pinned, true))
        repeat(cap - 1) { elapsed += 1_000L; emit(other, "En ${it + 1}00 m, gira a la derecha", category = "navigation", key = "k$it") }
        elapsed += 600_000L
        repeat(3) { emit(other, "En 50 m, sigue recto", category = "navigation", key = "late$it") }
        assertTrue(frames(other).any { it.occurrence == pinned })
        assertEquals(pinned, session.presentation().pin)
        assertEquals("900 m", session.contextHud(frames(other).first { it.occurrence == pinned })?.fields?.get(ContextField.DISTANCE)?.value)
    }

    private val workout = "Ejercicio: Ejercicio de prueba\nSerie 2/5 - 10,5 kg x 8-12 reps"

    @Test fun `case I Hevy rest silent for 2 10 and 30 minutes keeps the validated static state and invents nothing`() {
        emit(hevy, "$workout\nDescanso 1:30", category = "workout")
        val live = hud(hevy)!!
        assertEquals(HudTemplate.REST, live.template)
        assertEquals("90", live.fields[ContextField.REMAINING_SECONDS]?.value)
        assertNotNull(live.clockTtlMs)
        for (silence in silences) {
            elapsed = silence
            val held = hud(hevy)!!
            // The rest reference has passed: no count, no clock for the plugin's 1 Hz timer, no invented end or waiting text.
            assertNull(held.fields[ContextField.REMAINING_SECONDS])
            assertNull(held.clockTtlMs)
            assertNotEquals(ContextState.REST_ENDED, held.state)
            assertEquals(HudTemplate.WORKOUT, held.template)
            assertEquals("Ejercicio de prueba", held.fields[ContextField.EXERCISE]?.value)
            assertEquals("2", held.fields[ContextField.SET]?.value)
            val wire = body()
            assertFalse(wire.contains("REMAINING_SECONDS"))
            assertFalse(wire.contains("Esperando"))
        }
    }

    @Test fun `case J Hevy set in progress silent for 2 10 and 30 minutes is unchanged`() {
        emit(hevy, workout, category = "workout")
        val live = hud(hevy)!!
        assertEquals(HudTemplate.WORKOUT, live.template)
        for (silence in silences) {
            elapsed = silence
            assertEquals(live, hud(hevy))
            assertFalse(body().contains("Esperando"))
        }
    }

    @Test fun `case O slow navigation keeps its instruction across 2 10 and 30 minutes`() {
        emit(other, "En 500 m, gira a la izquierda", category = "navigation")
        for (silence in silences) {
            elapsed = silence
            val held = hud(other)!!
            assertEquals(ContextState.NAVIGATING, held.state)
            assertEquals("500 m", held.fields[ContextField.DISTANCE]?.value)
            assertTrue(body().contains("\"DISTANCE\":\"500 m\""))
        }
    }

    @Test fun `case P the source's own waiting for a line text is still shown`() {
        emit(other, "Esperando línea", title = "Ruta de prueba")
        for (silence in listOf(0L) + silences) {
            elapsed = silence
            assertNull(hud(other))
            assertTrue(body().contains("Esperando línea"))
        }
    }
}
