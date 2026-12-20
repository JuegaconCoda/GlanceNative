// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative.context

import com.glancenative.advanced.AdvancedText
import com.glancenative.advanced.PublicText
import com.glancenative.advanced.TextOrigin
import com.glancenative.advanced.TextRole
import com.glancenative.content.AppContentPolicy
import com.glancenative.content.ContentField
import com.glancenative.content.ContentInput
import com.glancenative.content.ContentLevel
import com.glancenative.content.ContentTimes
import com.glancenative.content.LocalContentSession
import com.glancenative.content.MainDisplayMode
import com.glancenative.content.NoticeOccurrence
import com.glancenative.content.NoticePriority
import com.glancenative.content.NotificationContentExtractor
import com.glancenative.durable.projectDurableSnapshot
import com.glancenative.kit.TimerDiagnostics
import org.junit.Assert.*
import org.junit.Test
import java.security.MessageDigest

/** Synthetic fixtures exercise admission, projection and session lifecycle in both Android variants. */
class ContextClassifierTest {
    private val source = "org.example.synthetic"
    private val secondary = "org.example.other"
    private val full = AppContentPolicy(ContentLevel.ALL_STANDARD_CONTENT, transmit = true, advanced = true)
    private var elapsed = 0L
    private val wall get() = 1_700_000_000_000 + elapsed
    private val session = LocalContentSession(mapOf(source to full, secondary to full), true, { elapsed }, { wall }, habitual = true)
    private var post = 100L
    private fun view(text: String) = PublicText(TextOrigin.RV_COMPACT, TextRole.VISUAL, text)
    private fun input(text: String?, category: String? = null, title: String? = null,
        extra: List<PublicText> = emptyList(), clock: ContentTimes = ContentTimes()) = object : ContentInput {
        override fun contains(field: ContentField) = (field == ContentField.TITLE && title != null) || (field == ContentField.TEXT && text != null)
        override fun read(field: ContentField) = if (field == ContentField.TITLE) title else text
        override fun times() = clock
        override fun category() = category
        override fun advanced() = AdvancedText(extra)
    }
    private fun emit(text: String? = null, category: String? = null, key: String = "one", pkg: String = source,
        title: String? = null, extra: List<PublicText> = emptyList(), signals: ContextSignals = ContextSignals(), clock: ContentTimes = ContentTimes(),
        posted: Long = ++post): ContextObservation {
        session.receive(pkg, false, true, { key }, { input(text, category, title, extra, clock) }, { posted }, readContextSignals = { signals })
        return session.contextDiagnostics().first().observation
    }
    private val workout = "Ejercicio: Ejercicio de prueba\nSerie 2/5 - 10,5 kg x 8-12 reps"
    private fun ContextObservation.field(field: ContextField) = finding.fields[field]?.value

    @Test fun `full workout from visible views retains provenance without copying a message`() {
        val result = emit(category = "workout", extra = listOf(view("Ejercicio de prueba"), view("Serie 2/5 - 10,5 kg x 8-12 reps")))
        assertEquals(ContextCategory.WORKOUT, result.finding.category)
        assertEquals(ContextState.EXERCISE, result.finding.state)
        assertEquals(ContextConfidence.HIGH, result.finding.confidence)
        assertEquals("Ejercicio de prueba", result.field(ContextField.EXERCISE))
        assertEquals("2", result.field(ContextField.SET))
        assertEquals("5", result.field(ContextField.SET_TOTAL))
        assertEquals("10.5", result.field(ContextField.WEIGHT))
        assertEquals("kg", result.field(ContextField.WEIGHT_UNIT))
        assertEquals("8-12", result.field(ContextField.REPETITIONS))
        assertEquals(setOf(ContextOrigin.RV_COMPACT), result.finding.fields.getValue(ContextField.SET).origins)
        assertFalse(result.toString().contains("Ejercicio de prueba"))
    }

    @Test fun `workout with partial evidence leaves its state and missing exercise unknown`() {
        val result = emit("Serie 2 de 5", "workout")
        assertEquals(ContextCategory.WORKOUT, result.finding.category)
        assertEquals(ContextConfidence.MEDIUM, result.finding.confidence)
        assertNull(result.finding.state)
        assertNull(result.field(ContextField.EXERCISE))
    }

    @Test fun `same occurrence transitions exercise rest zero exercise and explicit workout end`() {
        val first = emit(workout, "workout")
        elapsed = 42_000
        val rest = emit("$workout\nDescanso 0:02", "workout")
        assertEquals(first.occurrence, rest.occurrence)
        assertEquals(ContextCategory.WORKOUT_REST, rest.finding.category)
        assertEquals(ContextState.REST_ACTIVE, rest.finding.state)
        assertEquals(ContextState.EXERCISE, rest.lastTransition?.from)
        elapsed += 1_000
        val intermediate = emit("$workout\nDescanso:0:01", "workout")
        assertEquals("1", intermediate.field(ContextField.REMAINING_SECONDS))
        assertEquals(rest.lastTransition, intermediate.lastTransition)
        elapsed += 1_000
        assertEquals(ContextState.REST_ENDED, emit("$workout\nDescanso 0:00", "workout").finding.state)
        elapsed += 1_000
        val returned = emit(workout, "workout")
        assertEquals(ContextState.REST_ENDED, returned.lastTransition?.from)
        assertEquals(ContextState.EXERCISE, returned.lastTransition?.to)
        assertEquals(ContextState.WORKOUT_ENDED, emit("Entrenamiento finalizado", "workout").finding.state)
    }

    @Test fun `blank and partial frames leave old fields out and do not fabricate return from rest`() {
        emit("$workout\nDescanso 0:05", "workout")
        elapsed += 1_000
        val blank = emit()
        assertTrue(blank.finding.fields.isEmpty())
        assertNull(blank.finding.state)
        elapsed += 1_000
        val ambiguous = emit(workout, "workout")
        assertNull(ambiguous.finding.state)
        assertEquals(ContextReason.INCOMPLETE_TRANSITION, ambiguous.finding.reason)
        elapsed += 1_000
        assertEquals(ContextState.REST_ACTIVE, emit("$workout\nDescanso 0:02", "workout").finding.state)
        elapsed += 1_000
        val explicit = emit("$workout\nEjercicio en curso", "workout")
        assertEquals(ContextState.REST_ACTIVE, explicit.lastTransition?.from)
        assertEquals(ContextState.EXERCISE, explicit.finding.state)
    }

    @Test fun `final alert on another key is recognized independently`() {
        val rest = emit("$workout\nDescanso 0:03", "workout")
        val finished = emit(title = "¡Se acabó el tiempo de descanso!", key = "finished")
        assertEquals(ContextCategory.WORKOUT_REST, finished.finding.category)
        assertEquals(ContextState.REST_ENDED, finished.finding.state)
        assertNotEquals(rest.occurrence, finished.occurrence)
        assertNull(finished.lastTransition)
        assertEquals(ContextState.REST_ACTIVE, session.contextDiagnostics().last().observation.finding.state)
    }

    @Test fun `standalone rest end relinquishes the pinned page without a fresh Android revision`() {
        session.setMainMode(MainDisplayMode.PINNED_ONLY)
        session.updatePolicy(source, full.copy(pinned = true))
        val workoutCard = emit("$workout\nDescanso 0:03", "workout")
        elapsed = 3_000
        val end = emit(title = "Descanso terminado", key = "end")
        assertEquals(end.occurrence, session.presentation().primary)
        val revision = session.wireRevision()
        elapsed += 6_000
        assertEquals(workoutCard.occurrence, session.presentation().primary)
        assertEquals(revision, session.wireRevision())
        val snapshot = projectDurableSnapshot(session, "a".repeat(32), revision, false, 10)!!.body
        assertTrue(snapshot.contains("\"pages\":[\"${workoutCard.occurrence.alias}\"]"))
        assertTrue(snapshot.substringAfter("\"contexts\":").contains("\"template\":\"WORKOUT\",\"state\":null"))
        assertFalse(snapshot.substringAfter("\"contexts\":").contains("\"REMAINING_SECONDS\""))
        session.receive(source, true, true, { "one" }, { error("read on removal") }, { ++post })
        assertTrue(session.presentation().pages.isEmpty())
        elapsed += ContextLedger.TTL_MS
        assertTrue(session.presentation().pages.isEmpty())
    }

    @Test fun `fresh navigation supersedes a rest alert and a recovered zero never becomes a new rest`() {
        session.setMainMode(MainDisplayMode.AUTOMATIC)
        session.updatePolicy(source, full.copy(pinned = true,
            contextFilters = setOf(ContextFilter.FITNESS, ContextFilter.NAVIGATION)))
        elapsed = 15_000L
        session.receive(source, false, true, { "one" }, { input("$workout\nDescanso 0:00", "workout") },
            { wall - 10_000 }, reconstructed = true)
        val restored = session.contextHud(session.transmittable().single())
        assertEquals(HudTemplate.WORKOUT, restored?.template)
        assertNull(restored?.state)
        assertEquals(null, restored?.clockTtlMs)

        val end = emit(title = "Descanso terminado", key = "end", posted = wall)
        assertEquals(end.occurrence, session.presentation().primary)
        elapsed += 1_000
        val turn = emit("Gira a la derecha en 120 m", "navigation", posted = wall)
        assertEquals(turn.occurrence, session.presentation().primary)
        assertEquals(listOf(turn.occurrence), session.presentation().pages)
        val hud = session.contextHud(session.transmittable().first { it.occurrence == turn.occurrence })
        assertEquals(HudTemplate.NAVIGATION, hud?.template)
        assertEquals("right", hud?.fields?.get(ContextField.DIRECTION)?.value)
        assertFalse(ContextField.REMAINING_SECONDS in hud!!.fields)
    }

    @Test fun `a current rest phase takes precedence with several filters and leaves no navigation or workout fields on the HUD`() {
        session.updatePolicy(source, full.copy(pinned = true,
            contextFilters = setOf(ContextFilter.NAVIGATION, ContextFilter.FITNESS, ContextFilter.TIMER)))
        val route = "Sigue recto durante 10 km"
        val starting = emit(route, "workout")
        assertEquals(ContextState.NAVIGATING, starting.finding.state)
        val rest = emit("$route\nDescanso en curso\nDescanso 5:00", "workout")
        assertEquals(starting.occurrence, rest.occurrence)
        assertEquals(ContextState.REST_ACTIVE, rest.finding.state)
        val restHud = session.contextHud(session.transmittable().single())!!
        assertEquals(HudTemplate.REST, restHud.template)
        assertEquals(mapOf(ContextField.REMAINING_SECONDS to "300"), restHud.fields.mapValues { it.value.value })
        elapsed += 1_000
        assertEquals(ContextState.REST_ACTIVE, emit("$route\nDescanso 4:59", "workout").finding.state)
        elapsed += 301_000
        val resumed = emit(route, "workout")
        assertEquals(ContextState.NAVIGATING, resumed.finding.state)
        val resumedHud = session.contextHud(session.transmittable().single())!!
        assertEquals(HudTemplate.NAVIGATION, resumedHud.template)
        assertFalse(ContextField.REMAINING_SECONDS in resumedHud.fields)
    }

    @Test fun `same exercise returns immediately after the published rest deadline without a zero revision`() {
        emit("$workout\nDescanso 0:02", "workout")
        elapsed += 1_000
        val early = emit(workout, "workout")
        assertEquals(ContextReason.INCOMPLETE_TRANSITION, early.finding.reason)
        assertEquals(2_000L, session.restRefreshAt(source, "one", elapsed)?.second)
        elapsed += 1_000
        val current = session.contextDiagnostics().single().observation
        assertEquals(early.revision, current.revision)
        assertEquals(ContextState.EXERCISE, current.finding.state)
        assertEquals(ContextState.REST_ACTIVE, current.lastTransition?.from)
        assertNull(current.field(ContextField.REMAINING_SECONDS))
        assertEquals(ContextState.EXERCISE, session.contextHud(session.transmittable().single())?.state)
    }

    @Test fun `navigation can switch to getting off and arrival without stale directions`() {
        session.updatePolicy(source, full.copy(contextFilters = setOf(ContextFilter.NAVIGATION, ContextFilter.TRANSIT)))
        assertEquals(ContextState.BOARDING, emit("Toma el autobús B12 en Parada de prueba").finding.state)
        val stop = emit("Baja en Parada de prueba")
        assertEquals(ContextState.ALIGHTING, stop.finding.state)
        assertEquals(HudTemplate.TRANSIT, session.contextHud(session.transmittable().single())?.template)
        assertNull(stop.field(ContextField.LINE))
        val arrival = emit("Has llegado al destino\nSigue recto durante 10 km")
        assertEquals(ContextState.ARRIVED, arrival.finding.state)
        assertNull(arrival.field(ContextField.DISTANCE))
        assertNull(arrival.field(ContextField.INSTRUCTION))
    }

    @Test fun `a delayed extraction cannot restart a countdown published before the wait`() {
        elapsed = 9_000
        session.receive(source, false, true, { "delayed" }, { input("Descanso 0:05", "workout") },
            { wall - 9_000 }, callbackElapsedMs = 0)
        val frame = session.transmittable().single()
        assertEquals(ContextReason.COUNTDOWN_STALE, session.contextDiagnostics().single().observation.finding.reason)
        assertNull(session.contextHud(frame)?.clockTtlMs)
        assertFalse(ContextField.REMAINING_SECONDS in session.contextHud(frame)!!.fields)
    }

    @Test fun `end of a live rest provides a monotonic refresh deadline and workout clears it`() {
        emit("$workout\nDescanso 0:02", "workout")
        assertEquals(2_000L, session.restRefreshAt(source, "one", elapsed)?.second)
        elapsed = 2_000L
        emit("$workout\nDescanso 0:00", "workout")
        assertEquals(elapsed, session.restRefreshAt(source, "one", elapsed)?.second)
        val ended = session.transmittable().single()
        assertEquals(ContextState.REST_ENDED, session.contextHud(ended)?.state)
        elapsed += 6_000
        val stale = session.contextHud(ended)
        assertEquals(HudTemplate.WORKOUT, stale?.template)
        assertNull(stale?.state)
        assertEquals("2", stale?.fields?.get(ContextField.SET)?.value)
        assertFalse(ContextField.REMAINING_SECONDS in stale!!.fields)
        emit(workout, "workout")
        assertNull(session.restRefreshAt(source, "one", elapsed))
    }

    @Test fun `turns track a new maneuver and ignore distance only changes`() {
        val right = emit("Gira a la derecha en 120 m", "navigation")
        assertEquals("right", right.field(ContextField.DIRECTION))
        assertEquals("120 m", right.field(ContextField.DISTANCE))
        elapsed += 10_000
        assertNull(emit("Gira a la derecha en 30 m", "navigation").lastTransition)
        elapsed += 10_000
        val left = emit("Turn left in 80 m onto Calle de prueba", "navigation")
        assertEquals("left", left.field(ContextField.DIRECTION))
        assertEquals("Calle de prueba", left.field(ContextField.NEXT_POINT))
        assertEquals(true, left.lastTransition?.maneuverChanged)
        val arrived = emit("Has llegado a tu destino", "navigation")
        assertEquals(ContextState.ARRIVED, arrived.lastTransition?.to)
    }

    @Test fun `signed navigation only projects a current revision with a recognized instruction`() {
        val turn = emit("Haz un cambio de sentido en 80 m", "navigation")
        assertEquals("uturn", turn.field(ContextField.MANEUVER))
        val frame = session.transmittable().single()
        assertEquals(HudTemplate.NAVIGATION, session.contextHud(frame)?.template)
        val epoch = "a".repeat(32)
        val before = projectDurableSnapshot(session, epoch, 0, false, 5)!!.body
        assertTrue(before.substringAfter("\"contexts\":").contains("\"DISTANCE\":\"80 m\""))
        assertFalse(projectDurableSnapshot(session, epoch, 0, false, 4)!!.body.contains("\"contexts\""))
        // 19D.1.2: the source notification is still active and simply has not been updated. Whatever the silence, the HUD keeps
        // the last instruction (never a waiting text) and projects it in the signed snapshot.
        for (silence in listOf(30_000L, 120_000L, 600_000L)) {
            elapsed = silence
            val held = session.contextHud(frame)!!
            assertEquals(HudTemplate.NAVIGATION, held.template)
            assertEquals(ContextState.NAVIGATING, held.state)
            assertEquals("80 m", held.fields[ContextField.DISTANCE]?.value)
            assertEquals("uturn", held.fields[ContextField.MANEUVER]?.value)
            assertTrue(projectDurableSnapshot(session, epoch, 0, false, 5)!!.body.substringAfter("\"contexts\":").contains("\"DISTANCE\":\"80 m\""))
        }
        emit("Gira a la izquierda", "navigation")
        assertNull(session.contextHud(frame))
        assertEquals("left", session.contextHud(session.transmittable().single())?.fields?.get(ContextField.DIRECTION)?.value)
        session.updatePolicy(source, full.copy(level = ContentLevel.TITLE_AND_TEXT, advanced = false))
        assertNull(session.contextHud(frame))
        assertTrue(projectDurableSnapshot(session, epoch, 0, false, 5)!!.body.endsWith("\"contexts\":[]}"))
    }

    @Test fun `active workout keeps its template after diagnostic expiry and clears on removal`() {
        emit(workout)
        val frame = session.transmittable().single()
        elapsed = ContextLedger.TTL_MS * 3
        assertTrue(session.contextDiagnostics().isEmpty())
        assertEquals(HudTemplate.WORKOUT, session.contextHud(frame)?.template)
        session.receive(source, true, true, { "one" }, { error("read after removal") }, { ++post })
        assertNull(session.contextHud(frame))
        emit(title = "Actualización")
        assertNull(session.contextHud(session.transmittable().single()))
    }

    @Test fun `partial revisions keep only the layout and expire from the last evidence`() {
        emit("Gira a la derecha en 120 m", "navigation")
        elapsed = 5_000
        emit("150 m", "navigation")
        val partial = session.contextHud(session.transmittable().single())!!
        assertEquals(HudTemplate.NAVIGATION, partial.template)
        assertNull(partial.state)
        assertTrue(partial.fields.isEmpty())
        elapsed = 8_000
        emit("Gira a la izquierda", "navigation")
        assertEquals("left", session.contextHud(session.transmittable().single())?.fields?.get(ContextField.DIRECTION)?.value)
        emit("Has llegado a tu destino", "navigation")
        assertEquals(ContextState.ARRIVED, session.contextHud(session.transmittable().single())?.state)
        emit("Ruta cancelada", "navigation")
        assertNull(session.contextHud(session.transmittable().single()))
        emit(title = "Actualización", category = "navigation")
        assertNull(session.contextHud(session.transmittable().single()))
        emit(workout)
        elapsed += 1
        emit(title = "Actualización")
        assertEquals(HudTemplate.WORKOUT, session.contextHud(session.transmittable().single())?.template)
        elapsed += ContextLedger.TTL_MS - 1
        emit(title = "Otra actualización")
        assertNull(session.contextHud(session.transmittable().single()))
    }

    @Test fun `restored active navigation shows the current text of the still active notification and never recalculates it`() {
        elapsed = 180_000
        session.receive(source, false, true, { "one" },
            { input("Gira a la derecha en 120 m", "navigation") }, { wall - 150_000 }, reconstructed = true)
        val frame = session.transmittable().single()
        val hud = session.contextHud(frame)!!
        assertEquals(HudTemplate.NAVIGATION, hud.template)
        // 19D.1.2: the restored notification is still active, so its own current text is the content (not a waiting text), and
        // nothing is recalculated from the time that passed.
        assertEquals("right", hud.fields[ContextField.DIRECTION]?.value)
        assertEquals("120 m", hud.fields[ContextField.DISTANCE]?.value)
        session.updatePolicy(source, full.copy(level = ContentLevel.NOTICE_ONLY, advanced = false))
        assertNull(session.contextHud(frame))
        emit(title = "Actualización")
        assertNull(session.contextHud(session.transmittable().single()))
    }

    @Test fun `explicit turns accept a preceding or separate distance`() {
        val leading = emit("En 120 m, gire a la derecha por Calle de prueba")
        assertEquals("right", leading.field(ContextField.DIRECTION))
        assertEquals("120 m", leading.field(ContextField.DISTANCE))
        assertEquals("Calle de prueba", leading.field(ContextField.NEXT_POINT))
        val split = emit("300 m\nTurn left onto Test Road")
        assertEquals("left", split.field(ContextField.DIRECTION))
        assertEquals("300 m", split.field(ContextField.DISTANCE))
        assertEquals(HudTemplate.NAVIGATION, session.contextHud(session.transmittable().single())?.template)
        val ambiguous = emit("300 m\n500 m\nTurn left onto Test Road")
        assertEquals(ContextCategory.GENERIC, ambiguous.finding.category)
        assertNull(emit("En 120 m, espera junto a la puerta").field(ContextField.DIRECTION))
    }

    @Test fun `automatic navigation admits explicit maneuvers with a labeled distance`() {
        val paired = emit("Gira a la derecha\nDistancia: 150 m")
        assertEquals(ContextCategory.NAVIGATION, paired.finding.category)
        assertEquals("right", paired.field(ContextField.DIRECTION))
        assertEquals("150 m", paired.field(ContextField.DISTANCE))
        assertEquals("straight", emit("En 40 m, sigue recto").field(ContextField.MANEUVER))
        assertEquals("uturn", emit("En 40 m, da la vuelta").field(ContextField.MANEUVER))
        val withoutManeuver = emit("Distancia: 150 m", "navigation")
        assertEquals(ContextReason.NAVIGATION_WITHOUT_MANEUVER, withoutManeuver.finding.reason)
        assertTrue(session.contextHud(session.transmittable().single())?.fields?.isEmpty() == true)
        session.receive(source, true, true, { "one" }, { error("read after removal") }, { ++post })
        emit("Distancia: 150 m", "navigation")
        assertNull(session.contextHud(session.transmittable().single()))
    }

    @Test fun `navigation filter reclassifies in place without prolonging or replaying a maneuver`() {
        val first = emit("Gira a la derecha")
        val frame = session.transmittable().single()
        assertEquals(ContextReason.MANEUVER_NEEDS_CONTEXT, first.finding.reason)
        assertNull(session.contextHud(frame))
        elapsed = 20_000
        val selected = full.copy(contextFilters = setOf(ContextFilter.NAVIGATION))
        val before = session.wireRevision()
        session.updatePolicy(source, selected)
        assertEquals(frame, session.transmittable().single())
        assertEquals(before + 1, session.wireRevision())
        assertEquals("right", session.contextHud(frame)?.fields?.get(ContextField.DIRECTION)?.value)
        assertEquals(ContextReason.FILTER_MATCH, session.contextDiagnostics().single().observation.finding.reason)
        // 19D.1.2: the notification is still active, so the last instruction stays (it is never replayed as a newer one).
        elapsed = 30_000
        assertEquals("right", session.contextHud(frame)?.fields?.get(ContextField.DIRECTION)?.value)
        session.updatePolicy(source, full)
        session.updatePolicy(source, selected)
        assertEquals("right", session.contextHud(frame)?.fields?.get(ContextField.DIRECTION)?.value)
        assertNull(emit("150 m").field(ContextField.DIRECTION))
        assertNull(emit("Gira a la derecha\nGira a la izquierda").field(ContextField.DIRECTION))
        assertEquals("left", emit("Gira a la izquierda").field(ContextField.DIRECTION))
    }

    @Test fun `filters are per source and preserve privacy and structured message evidence`() {
        session.updatePolicy(source, full.copy(contextFilters = setOf(ContextFilter.NAVIGATION)))
        assertEquals("right", emit("Gira a la derecha").field(ContextField.DIRECTION))
        assertEquals(ContextReason.MANEUVER_NEEDS_CONTEXT, emit("Gira a la derecha", pkg = secondary).finding.reason)
        val message = emit("Gira a la derecha en 150 m", signals = ContextSignals(ContextStyle.MESSAGING))
        assertEquals(ContextReason.FILTER_EXCLUDED, message.finding.reason)
        assertNull(message.field(ContextField.DIRECTION))
        for (level in listOf(ContentLevel.NOTICE_ONLY, ContentLevel.TITLE_ONLY)) {
            session.updatePolicy(source, full.copy(level = level, advanced = false, contextFilters = setOf(ContextFilter.NAVIGATION)))
            assertEquals(ContextReason.PRIVACY, emit("Gira a la derecha").finding.reason)
            assertNull(session.contextHud(session.transmittable().last()))
        }
    }

    @Test fun `destination guides forward and a precise turn supersedes a general instruction`() {
        session.updatePolicy(source, full.copy(contextFilters = setOf(ContextFilter.NAVIGATION)))
        val forward = emit("Dirígete a Punto de prueba")
        assertEquals("walk", forward.field(ContextField.MANEUVER))
        assertNull(forward.field(ContextField.DIRECTION))
        assertEquals("250 m", emit("En 250\u202fm, diríjase hacia Punto de prueba").field(ContextField.DISTANCE))
        val turn = emit("En 150 m, gire ligeramente hacia la derecha por Calle de prueba",
            title = "Dirígete a Punto de prueba", extra = listOf(view("Gira a la derecha"), view("150m")))
        assertEquals("right", turn.field(ContextField.DIRECTION))
        assertEquals("150 m", turn.field(ContextField.DISTANCE))
        assertEquals("left", emit("Continúa hacia la izquierda").field(ContextField.DIRECTION))
        assertEquals(ContextState.ARRIVED, emit("Has llegado a tu destino", title = "Dirígete a Punto de prueba").finding.state)
        assertEquals(ContextCategory.GENERIC, emit("Destino: Punto de prueba").finding.category)
        assertEquals(ContextReason.CONFLICT, emit("Gira a la izquierda\nGira a la derecha").finding.reason)
        assertEquals("walk", emit("Dirígete a Punto de prueba", title = "Camina hacia Punto de prueba.").field(ContextField.MANEUVER))
    }

    @Test fun `L3 reads only authorized text for the selected context and L1 renders only its configured icon`() {
        val nav = setOf(ContextFilter.NAVIGATION)
        session.updatePolicy(source, full.copy(level = ContentLevel.TITLE_AND_TEXT, advanced = false, contextFilters = nav))
        val title = "Dirígete a Punto de prueba"
        session.receive(source, false, true, { "limited" }, { object : ContentInput {
            override fun contains(field: ContentField): Boolean {
                check(ContentLevel.TITLE_AND_TEXT.permits(field))
                return field == ContentField.TITLE
            }
            override fun read(field: ContentField) = title.also { check(field == ContentField.TITLE) }
            override fun times(): ContentTimes = error("L3 must not read clocks")
            override fun category(): String? = error("L3 must not read category")
            override fun advanced(): AdvancedText = error("L3 must not read views")
        } }, readContextSignals = { error("L3 must not read styles") })
        assertEquals(HudTemplate.NAVIGATION, session.contextHud(session.transmittable().single())?.template)
        assertFalse(projectDurableSnapshot(session, "a".repeat(32), 0, false, 5)!!.body.contains("\"template\""))
        assertEquals(ContextCategory.GENERIC, emit("Ejercicio: Prueba", key = "limited").finding.category)

        val fitness = full.copy(level = ContentLevel.NOTICE_ONLY, advanced = false, contextFilters = setOf(ContextFilter.FITNESS))
        session.updatePolicy(source, fitness)
        session.receive(source, false, true, { "limited" }, { object : ContentInput {
            override fun contains(field: ContentField): Boolean = error("L1 field")
            override fun read(field: ContentField): Any? = error("L1 text")
            override fun times(): ContentTimes = error("L1 time")
            override fun category(): String? = error("L1 category")
        } })
        val frame = session.transmittable().single()
        assertEquals("weight", session.configuredIcon(frame))
        assertNull(session.contextHud(frame))
        val revision = session.wireRevision()
        session.updatePolicy(source, fitness.copy(contextFilters = setOf(ContextFilter.BANKING)))
        assertEquals("bank", session.configuredIcon(frame))
        assertEquals(revision + 1, session.wireRevision())
        session.updatePolicy(source, null)
        assertNull(session.configuredIcon(frame))
    }

    @Test fun `manual profiles use explicit signals without inventing a notification state`() {
        session.updatePolicy(source, full.copy(contextFilters = setOf(ContextFilter.FITNESS)))
        assertEquals(ContextCategory.WORKOUT, emit("Serie 2/5").finding.category)
        assertEquals(ContextState.REST_ACTIVE, emit("Descanso: 0:09").finding.state)
        assertEquals(ContextCategory.GENERIC, emit("Ofertas del mes").finding.category)
        session.updatePolicy(source, full.copy(contextFilters = setOf(ContextFilter.PHONE)))
        assertEquals(ContextState.CALL_ONGOING, emit("Llamada en curso: Contacto de prueba").finding.state)
        val missed = emit("Llamada perdida: Contacto de prueba")
        assertEquals(ContextCategory.CALL, missed.finding.category)
        assertEquals(ContextState.CALL_MISSED, missed.finding.state)
        session.updatePolicy(source, full.copy(contextFilters = setOf(ContextFilter.MESSAGES)))
        val message = emit("Texto de prueba")
        assertEquals(ContextCategory.GENERIC, message.finding.category)
        assertNull(message.finding.state)
        assertEquals(ContextCategory.GENERIC, emit().finding.category)
        session.updatePolicy(source, full.copy(contextFilters = setOf(ContextFilter.TIMER)))
        assertEquals("9", emit("Restan: 0:09").field(ContextField.REMAINING_SECONDS))
        session.updatePolicy(source, full.copy(contextFilters = setOf(ContextFilter.MEDIA)))
        assertEquals(ContextCategory.MEDIA, emit("Reproduciendo: Pista de prueba").finding.category)
    }

    @Test fun `a single app can distinguish different notices using multiple filters`() {
        val chosen = setOf(ContextFilter.NAVIGATION, ContextFilter.FITNESS, ContextFilter.PHONE, ContextFilter.MESSAGES)
        session.updatePolicy(source, full.copy(contextFilters = chosen))
        assertEquals(ContextCategory.NAVIGATION, emit("Gira a la derecha").finding.category)
        assertEquals(ContextCategory.WORKOUT, emit("Serie 2/5").finding.category)
        assertEquals(ContextCategory.CALL, emit("Llamada en curso: Contacto de prueba").finding.category)
        assertEquals(ContextCategory.MESSAGE, emit(title = "Nuevo mensaje de Contacto de prueba").finding.category)
        assertEquals(ContextCategory.GENERIC, emit("150 m").finding.category)
        assertEquals(ContextCategory.GENERIC, emit("Información de prueba").finding.category)
        assertEquals(ContextReason.CONFLICT, emit("Gira a la derecha\nSerie 2/5").finding.reason)
        assertEquals(chosen, session.contextDiagnostics().single().filters)
        session.updatePolicy(source, full)
        assertEquals(ContextReason.MANEUVER_NEEDS_CONTEXT, emit("Gira a la derecha").finding.reason)
    }

    @Test fun `contextual countdown is bounded and only an explicit pause changes status`() {
        emit("Temporizador: 0:05\nDuración: 10 s")
        val active = session.transmittable().single()
        assertEquals(6000L, session.contextHud(active)?.clockTtlMs)
        elapsed = 6001
        assertNull(session.contextHud(active)?.clockTtlMs)
        assertNull(session.contextHud(active)?.state)
        emit("Temporizador pausado")
        val paused = session.transmittable().single()
        assertEquals(ContextState.TIMER_PAUSED, session.contextHud(paused)?.state)
        assertNull(session.contextHud(paused)?.clockTtlMs)
        assertNull(session.contextHud(active))
    }

    @Test fun `transit requires actual service evidence while walking still yields navigation`() {
        val walk = emit(extra = listOf(view("Caminar a Parada de prueba"), view("450m")))
        assertEquals(ContextCategory.NAVIGATION, walk.finding.category)
        assertNull(walk.field(ContextField.LINE))
        val boarding = emit("Toma el autobús A-17 en Parada de prueba")
        assertEquals(ContextCategory.PUBLIC_TRANSPORT, boarding.finding.category)
        assertEquals(ContextState.BOARDING, boarding.finding.state)
        assertEquals("A-17", boarding.field(ContextField.LINE))
        assertEquals("Parada de prueba", boarding.field(ContextField.STOP))
        assertEquals("bus", boarding.field(ContextField.TRANSPORT_MODE))
        val alight = emit("Línea: A-17\nBaja en Parada de prueba")
        assertEquals(ContextState.ALIGHTING, alight.lastTransition?.to)
    }

    @Test fun `message and media signals take precedence over instruction shaped payloads`() {
        val message = emit("Gira a la derecha en 120 m", "msg", title = "Ejercicio: un mensaje sintético")
        assertEquals(ContextCategory.MESSAGE, message.finding.category)
        assertTrue(message.finding.fields.isEmpty())
        assertEquals(ContextCategory.MESSAGE, emit("Temporizador: 0:10", signals = ContextSignals(ContextStyle.MESSAGING)).finding.category)
        assertEquals(ContextCategory.MEDIA, emit("Línea: B4\nParada: Sintética", "transport").finding.category)
        assertEquals(ContextCategory.MEDIA, emit(signals = ContextSignals(ContextStyle.MEDIA)).finding.category)
    }

    @Test fun `structured incoming call and ongoing call are distinct from a missed call`() {
        val incoming = emit(signals = ContextSignals(ContextStyle.CALL, ContextCallType.INCOMING))
        assertEquals(ContextState.CALL_INCOMING, incoming.finding.state)
        val ongoing = emit(signals = ContextSignals(ContextStyle.CALL, ContextCallType.ONGOING))
        assertEquals(ContextState.CALL_ONGOING, ongoing.lastTransition?.to)
        assertEquals(ContextCategory.CALL, emit(category = "missed_call").finding.category)
        assertEquals(ContextState.CALL_MISSED, emit(category = "missed_call").finding.state)
    }

    @Test fun `timer publishes remaining and optional duration and only reported zero finishes`() {
        val initial = emit("Temporizador: 0:07\nDuración: 10 s")
        assertEquals(ContextState.TIMER_ACTIVE, initial.finding.state)
        assertEquals("7", initial.field(ContextField.REMAINING_SECONDS))
        assertEquals("10", initial.field(ContextField.DURATION_SECONDS))
        elapsed += 1_000
        assertEquals(ContextState.TIMER_ENDED, emit("Temporizador: 0:00").lastTransition?.to)
        assertEquals(ContextReason.ZERO_WITHOUT_HISTORY, emit("Temporizador: 0:00", key = "different").finding.reason)
        assertEquals(ContextState.TIMER_ENDED, emit("Temporizador finalizado", key = "explicit").finding.state)
    }

    @Test fun `standard countdown ages out without synthesizing completion`() {
        val timer = emit(clock = ContentTimes(true, true, wall + 2_000))
        assertEquals(ContextState.TIMER_ACTIVE, timer.finding.state)
        assertEquals(setOf(ContextOrigin.ANDROID_COUNTDOWN), timer.finding.fields.getValue(ContextField.REMAINING_SECONDS).origins)
        elapsed += 3_000
        val expired = session.contextDiagnostics().single().observation
        assertNull(expired.finding.state)
        assertEquals(ContextReason.REFERENCE_ELAPSED, expired.finding.reason)
        assertNull(expired.lastTransition)
        assertEquals(ContextCategory.GENERIC, emit(clock = ContentTimes(true, false, wall - 2_000), key = "stopwatch").finding.category)
    }

    @Test fun `incompatible fields and families use generic fallback`() {
        val cases = listOf("Serie 6/5 - 10 kg x 8 reps", "Gira a la derecha en 120 m\nTurn left in 120 m",
            "$workout\nTemporizador: 0:02", "Temporizador finalizado\nTemporizador: 0:02", "Temporizador: 0:01\nTemporizador: 0:02")
        for (text in cases) {
            val result = emit(text)
            assertEquals(ContextReason.CONFLICT, result.finding.reason)
            assertEquals(ContextCategory.GENERIC, result.finding.category)
            assertTrue(result.finding.fields.isEmpty())
        }
        assertEquals(ContextReason.CONFLICT, emit(category = "workout", signals = ContextSignals(ContextStyle.MEDIA)).finding.reason)
        assertEquals(ContextReason.CONFLICT, emit("Temporizador: 0:10", clock = ContentTimes(true, true, wall + 4_000)).finding.reason)
    }

    @Test fun `similar words unqualified rest clocks and missing text stay generic`() {
        for (text in listOf(null, "Oferta de entrenamiento finalizado", "La serie 2 está disponible", "Linea: A1", "Descanso 0:10", "0:15", "Gira a la derecha para ver el video", "Timer: 0:80")) {
            val result = emit(text)
            assertEquals(ContextCategory.GENERIC, result.finding.category)
            assertNull(result.finding.state)
        }
    }

    @Test fun `updates at one hertz reuse the rules and parse new clock values`() {
        var evaluations = 0
        val ledger = ContextLedger(8, { parts ->
            MessageDigest.getInstance("SHA-256").digest(parts.joinToString("\u0000").toByteArray()).joinToString(":")
        }) { rules -> evaluations++; ContextRules.classify(rules) }
        val occurrence = NoticeOccurrence("n-001", 1)
        val times = TimerDiagnostics(0)
        val extractor = NotificationContentExtractor()
        for (seconds in 10 downTo 0) {
            val now = (10 - seconds) * 1000L
            val revision = 11L - seconds
            val content = extractor.extract(source, ContentLevel.ALL_STANDARD_CONTENT,
                input("$workout\nDescanso 0:${seconds.toString().padStart(2, '0')}", "workout"))
            val timing = times.receive(occurrence.alias, revision, if (revision == 1L) "created" else "updated", now, wall + now,
                null, null, null, null, null, true, false)
            ledger.observe(occurrence, revision, now, content, false, ContextSignals(), timing)
            val finding = ledger.observations(now).single().finding
            assertEquals(seconds.toString(), finding.fields[ContextField.REMAINING_SECONDS]?.value)
            assertEquals(if (seconds > 0) ContextState.REST_ACTIVE else ContextState.REST_ENDED, finding.state)
        }
        assertEquals(1, evaluations)
    }

    @Test fun `expiry and removal discard normalized fields and recreation starts fresh`() {
        val first = emit("Temporizador: 0:10")
        elapsed = 6_001
        assertEquals(ContextReason.COUNTDOWN_STALE, session.contextDiagnostics().single().observation.finding.reason)
        session.receive(source, true, true, { "one" }, { error("read after removal") }, { ++post })
        val removed = session.contextDiagnostics().single()
        assertEquals(ContextPresentation.REMOVED, removed.presentation)
        assertTrue(removed.observation.finding.fields.isEmpty())
        assertNull(removed.observation.lastTransition)
        val next = emit("Temporizador: 0:00")
        assertNotEquals(first.occurrence, next.occurrence)
        assertEquals(ContextReason.ZERO_WITHOUT_HISTORY, next.finding.reason)
        elapsed += ContextLedger.TTL_MS
        assertNull(session.nextContextExpiry())
        assertTrue(session.contextDiagnostics().isEmpty())
        assertEquals(1, session.transmittable().size)
    }

    @Test fun `priority only update keeps context and each policy downgrade forgets old content`() {
        val original = emit(workout, "workout")
        assertTrue(session.setPin(original.occurrence, true))
        session.updatePolicy(source, full.copy(priority = NoticePriority.SILENT))
        assertEquals(original, session.contextDiagnostics().single().observation)
        assertEquals(ContextPresentation.PINNED, session.contextDiagnostics().single().presentation)
        val other = emit("Temporizador: 0:10", pkg = secondary, key = "one")
        assertNotEquals(original.occurrence, other.occurrence)
        for (level in listOf(ContentLevel.TITLE_AND_TEXT, ContentLevel.TITLE_ONLY, ContentLevel.NOTICE_ONLY)) {
            session.updatePolicy(source, AppContentPolicy(level, true))
            assertEquals(listOf(secondary), session.contextDiagnostics().map { it.observation.source })
            val limited = emit("Mensaje de prueba", "msg", title = "Nuevo mensaje")
            assertEquals(ContextReason.PRIVACY, limited.finding.reason)
            assertTrue(limited.finding.fields.isEmpty())
            assertNull(limited.lastTransition)
        }
        session.updatePolicy(source, null)
        session.receive(source, false, true, { error("L0 key") }, { error("L0 content") })
        assertEquals(listOf(secondary), session.contextDiagnostics().map { it.observation.source })
        session.close()
        assertTrue(session.contextDiagnostics().isEmpty())
    }

    @Test fun `classification never reads style below level 4 nor extends signed snapshots`() {
        session.updatePolicy(source, AppContentPolicy(ContentLevel.NOTICE_ONLY, true))
        session.receive(source, false, true, { "hidden" }, { object : ContentInput {
            override fun contains(field: ContentField) = error("L1 field")
            override fun read(field: ContentField) = error("L1 value")
            override fun times() = error("L1 time")
            override fun category() = error("L1 category")
        } }, readContextSignals = { error("L1 style") })
        assertEquals(ContextCategory.GENERIC, session.contextDiagnostics().single().observation.finding.category)
        emit(category = "workout", extra = listOf(view("Ejercicio de prueba"), view("Serie 2/5 - 10 kg x 8 reps")), pkg = secondary)
        val before = session.wireRevision()
        assertEquals(ContextCategory.WORKOUT, session.contextDiagnostics().first().observation.finding.category)
        assertEquals(before, session.wireRevision())
        for (protocol in 1..3) {
            val body = projectDurableSnapshot(session, "a".repeat(32), 0, false, protocol)?.body.orEmpty()
            assertTrue(body.isNotBlank())
            assertFalse(body.contains("classifierVersion"))
            assertFalse(body.contains("lastTransition"))
            assertFalse(body.contains("WORKOUT_REST"))
        }
    }

    @Test fun `disabling expanded reading and manual redaction invalidate findings immediately`() {
        val first = emit(category = "workout", extra = listOf(view("Ejercicio de prueba"), view("Serie 2/5 - 10 kg x 8 reps")))
        assertNotNull(first.field(ContextField.EXERCISE))
        session.updateAdvancedReading(source, full.copy(advanced = false))
        assertTrue(session.contextDiagnostics().isEmpty())
        val updated = emit(workout, "workout")
        assertNotNull(updated.field(ContextField.EXERCISE))
        session.markRedacted(updated.occurrence.alias, ContentField.TEXT)
        assertTrue(session.contextDiagnostics().isEmpty())
        val redacted = emit(workout, "workout")
        assertNull(redacted.field(ContextField.EXERCISE))
        assertNull(redacted.finding.state)
    }

    @Test fun `same post and copy with a changed public style publishes a new revision exactly once`() {
        val first = emit("Ejercicio: Sintético", posted = 200)
        val wire = session.wireRevision()
        val second = emit("Ejercicio: Sintético", signals = ContextSignals(ContextStyle.MESSAGING), posted = 200)
        assertTrue(second.revision > first.revision)
        assertEquals(ContextCategory.MESSAGE, second.finding.category)
        assertTrue(second.finding.fields.isEmpty())
        assertEquals(wire + 1, session.wireRevision())
        assertEquals(second.revision, emit("Ejercicio: Sintético", signals = ContextSignals(ContextStyle.MESSAGING), posted = 200).revision)
        assertEquals(wire + 1, session.wireRevision())
    }

    @Test fun `reconstructing an old active card never restarts its text countdown`() {
        session.receive(source, false, true, { "restored" }, { input("Temporizador: 0:08") }, { wall - 20_000 }, reconstructed = true)
        val restored = session.contextDiagnostics().single().observation.finding
        assertEquals(ContextCategory.TIMER, restored.category)
        assertEquals(ContextReason.COUNTDOWN_STALE, restored.reason)
        assertNull(restored.state)
        assertTrue(restored.fields.isEmpty())
    }
}
