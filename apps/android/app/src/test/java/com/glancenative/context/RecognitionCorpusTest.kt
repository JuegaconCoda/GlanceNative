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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Phase 19E.3: bilingual recognition corpus (docs/phase19e3-summary.md, "Corpus").
 *
 * Every entry is invented text with the structure of a real notification (fields and public views), never copied from
 * a phone. Each one runs through the whole Android path (session admission, context sample, classifier, projection to
 * the plugin) in a fresh session, and the result is compared, entry by entry, with `recognition-corpus.txt`.
 *
 * The reference was recorded with 0.9.4 before any 19E.3 rule changed. The `es` lines must never change; an `en` or
 * `mix` line may change only on purpose, and the commit says why. The actual output is always written to
 * `build/recognition-corpus-actual.txt`, so a reviewer can diff it against the reference.
 *
 * Where each pattern comes from: [code] the vocabulary already in ContextRules.kt and its tests; [plan] the English
 * forms listed in docs/i18n-plan.md §C.2 (Google Maps, Organic Maps, Citymapper and Hevy in English, not verified
 * with real samples); [edge] the edge cases of the 19E.3 brief (decimal comma and point, no-break space, case, unit
 * glued to the number, long text, two languages in one notification).
 */
class RecognitionCorpusTest {
    private data class Entry(
        val id: String, val pkg: String, val category: String? = null,
        val fields: Map<ContentField, String> = emptyMap(), val views: List<String> = emptyList(),
    )

    private fun e(id: String, pkg: String, category: String?, title: String? = null, text: String? = null,
        subText: String? = null, bigText: String? = null, views: List<String> = emptyList()) =
        Entry(id, pkg, category, buildMap {
            title?.let { put(ContentField.TITLE, it) }; text?.let { put(ContentField.TEXT, it) }
            subText?.let { put(ContentField.SUB_TEXT, it) }; bigText?.let { put(ContentField.BIG_TEXT, it) }
        }, views)

    private val maps = "com.google.android.apps.maps"
    private val organic = "app.organicmaps"
    private val citymapper = "com.citymapper.app.release"
    private val hevy = "com.hevy"
    private val clock = "com.google.android.deskclock"
    private val nbsp = " "

    private val corpus = listOf(
        // ---- Navigation, Spanish [code] -------------------------------------------------------------------------
        e("es.nav.turn-right", maps, "navigation", "Gira a la derecha en 120 m", "Calle Ejemplo"),
        e("es.nav.prefix-left-onto", maps, "navigation", "En 300 m, gira a la izquierda hacia Calle Prueba"),
        e("es.nav.straight-km", maps, "navigation", "Sigue recto durante 2 km"),
        e("es.nav.uturn", maps, "navigation", "Da la vuelta en 50 m"),
        e("es.nav.uturn-sense", maps, "navigation", "Haz un cambio de sentido"),
        e("es.nav.walk-to", maps, "navigation", "Dirígete a Plaza Ficticia"),
        e("es.nav.keep-left", maps, "navigation", "Mantente a la izquierda"),
        e("es.nav.slight-right", maps, "navigation", "Gira ligeramente a la derecha hacia Avenida Uno"),
        e("es.nav.bare-distance-title", maps, "navigation", "450 m", "Gira a la izquierda hacia Calle Dos"),
        e("es.nav.labeled", maps, "navigation", "Distancia: 1,5 km", "Destino: Estación Ficticia"),
        e("es.nav.arrived", maps, "navigation", "Has llegado a tu destino"),
        e("es.nav.ended", maps, "navigation", "Navegación finalizada"),
        e("es.nav.organic", organic, "navigation", "200 m", "Calle Ficticia"),
        e("es.nav.exit", maps, "navigation", "Toma la salida 3"),
        e("es.nav.roundabout", maps, "navigation", "En la rotonda, toma la segunda salida"),
        e("es.nav.merge", maps, "navigation", "Incorpórate a la autovía A-0"),
        // [edge] Spanish
        e("es.edge.decimal-comma", maps, "navigation", "1,2 km", "Gira a la derecha hacia Calle Tres"),
        e("es.edge.decimal-point", maps, "navigation", "Gira a la derecha en 1.5 km"),
        e("es.edge.glued", maps, "navigation", "Gira a la derecha en 500m"),
        e("es.edge.nbsp", maps, "navigation", "Gira a la izquierda en 200${nbsp}m"),
        e("es.edge.upper", maps, "navigation", "GIRA A LA DERECHA EN 80 M"),
        e("es.edge.street-head", maps, "navigation", "200 m", "Calle Head Ficticia"),
        e("es.edge.street-mi", maps, "navigation", "En 300 m, gira a la derecha hacia Calle Mi Ejemplo"),
        e("es.edge.number-mi", maps, "navigation", "Gira a la izquierda hacia Ruta 200 Millas"),
        e("es.edge.long", maps, "navigation", "Gira a la derecha en 90 m", bigText = "Gira a la derecha en 90 m hacia " + "Calle Muy Larga de Ejemplo ".repeat(6)),
        e("es.edge.no-category", maps, null, "Gira a la derecha en 120 m"),
        // ---- Transport, Spanish [code] ---------------------------------------------------------------------------
        e("es.transit.board", citymapper, null, "Toma el autobús 27 en Parada Ficticia"),
        e("es.transit.labeled", citymapper, null, "Línea: L5", "Parada: Plaza Ficticia"),
        e("es.transit.alight", citymapper, null, "Baja en Estación Ejemplo"),
        e("es.transit.mode", citymapper, null, "Transporte: metro", "Línea 3"),
        e("es.transit.metro", citymapper, "navigation", "Toma el metro L1"),
        // ---- Workout (Hevy), Spanish [code] ----------------------------------------------------------------------
        e("es.workout.views", hevy, "workout", views = listOf("Ejercicio de prueba", "Serie 2/5 - 10,5 kg x 8-12 reps")),
        e("es.workout.labeled", hevy, null, "Ejercicio: Press de prueba", "Serie 3 de 4"),
        e("es.workout.weight-reps", hevy, "workout", "Ejercicio: Remo de prueba", "Peso: 20 kg\nRepeticiones: 10"),
        e("es.workout.rest", hevy, "workout", "Descanso 1:30"),
        e("es.workout.rest-ended", hevy, null, "Descanso finalizado"),
        e("es.workout.ended", hevy, null, "Entrenamiento finalizado"),
        e("es.timer.duration", clock, null, "Temporizador 5:00"),
        e("es.timer.remaining", clock, null, "Restan 0:42"),
        e("es.timer.ended", clock, null, "Temporizador finalizado"),
        e("es.call.incoming", "org.example.phone", null, "Llamada entrante"),
        e("es.message.from", "com.whatsapp", null, "Nuevo mensaje de Ana Ejemplo"),

        // ---- Navigation, English [plan] ---------------------------------------------------------------------------
        e("en.nav.case-e", maps, "navigation", "In 500 ft, turn right"),
        e("en.nav.turn-right-ft", maps, "navigation", "Turn right in 500 ft", "Main St"),
        e("en.nav.half-mile", maps, "navigation", "In 0.5 mi, turn left onto Example Ave"),
        e("en.nav.miles-title", maps, "navigation", "1.2 miles", "Turn left onto Example Rd"),
        e("en.nav.yd-title", maps, "navigation", "300 yd", "Turn right"),
        e("en.nav.yards", maps, "navigation", "In 300 yards, turn right"),
        e("en.nav.feet", maps, "navigation", "In 800 feet, turn left"),
        e("en.nav.one-mile", maps, "navigation", "In 1 mile, turn right onto Example Blvd"),
        e("en.nav.metric", maps, "navigation", "Turn left in 200 m", "Example Street"),
        e("en.nav.slight-left", maps, "navigation", "Slight left onto Example St"),
        e("en.nav.slight-right", maps, "navigation", "Slight right"),
        e("en.nav.sharp-left", maps, "navigation", "Sharp left"),
        e("en.nav.sharp-right-onto", maps, "navigation", "In 400 ft, sharp right onto Example Rd"),
        e("en.nav.turn-sharp", maps, "navigation", "Turn sharp left"),
        e("en.nav.turn-slight", maps, "navigation", "Turn slight right onto Example Way"),
        e("en.nav.turn-slightly", maps, "navigation", "Turn slightly left"),
        e("en.nav.keep-left", maps, "navigation", "Keep left"),
        e("en.nav.keep-right-fork", maps, "navigation", "Keep right at the fork"),
        e("en.nav.bear-left", maps, "navigation", "Bear left onto Example Ln"),
        e("en.nav.head-north-on", maps, "navigation", "Head north on Example St"),
        e("en.nav.head-southwest", maps, "navigation", "Head southwest"),
        e("en.nav.head-toward", maps, "navigation", "Head toward Example Ave"),
        e("en.nav.continue-onto", maps, "navigation", "Continue onto Example Blvd"),
        e("en.nav.continue-on", maps, "navigation", "Continue on Example Rd for 2 mi"),
        e("en.nav.straight-mi", maps, "navigation", "Continue straight for 0.3 mi"),
        e("en.nav.uturn", maps, "navigation", "Make a U-turn"),
        e("en.nav.uturn-ft", maps, "navigation", "Make a U-turn in 200 ft"),
        e("en.nav.exit", maps, "navigation", "Take the exit"),
        e("en.nav.exit-number", maps, "navigation", "Take exit 12"),
        e("en.nav.exit-toward", maps, "navigation", "In 1 mi, take exit 12 toward Example City"),
        e("en.nav.exit-right", maps, "navigation", "Take the exit on the right"),
        e("en.nav.roundabout-2nd", maps, "navigation", "At the roundabout, take the 2nd exit"),
        e("en.nav.roundabout-onto", maps, "navigation", "At the roundabout, take the 1st exit onto Example St"),
        e("en.nav.roundabout-third", maps, "navigation", "At the roundabout, take the third exit"),
        e("en.nav.merge-onto", maps, "navigation", "Merge onto I-00 N"),
        e("en.nav.merge", maps, "navigation", "Merge"),
        e("en.nav.arrived-dest", maps, "navigation", "You have arrived at your destination"),
        e("en.nav.arrived", maps, "navigation", "You have arrived"),
        e("en.nav.arrived-short", maps, "navigation", "Arrived"),
        e("en.nav.dest-right", maps, "navigation", "Your destination is on the right"),
        e("en.nav.destination-label", maps, "navigation", "Destination: Example Park"),
        e("en.nav.ended", maps, "navigation", "Navigation ended"),
        e("en.nav.organic", organic, "navigation", "0.2 mi", "Example Street"),
        // [edge] English
        e("en.edge.glued", maps, "navigation", "Turn right in 500ft"),
        e("en.edge.quarter", maps, "navigation", "¼ mi", "Turn left onto Example Ave"),
        e("en.edge.thousands", maps, "navigation", "Turn right in 1,000 ft"),
        e("en.edge.nbsp", maps, "navigation", "In 0.3${nbsp}mi, turn right"),
        e("en.edge.upper", maps, "navigation", "TURN LEFT IN 250 FT"),
        e("en.edge.street-head", maps, "navigation", "500 ft", "Headland Ave"),
        e("en.edge.no-category", maps, null, "Turn right in 500 ft"),
        // 19E.3 negatives (added with 0.9.5, not in the 0.9.4 reference): look-alikes that must not become a distance or a maneuver.
        e("neg.en.minutes", maps, "navigation", "In 5 min, turn right"),
        e("neg.en.mile-marker", maps, "navigation", "Mile 12", "Example Hwy"),
        e("neg.en.head-word", maps, "navigation", "Head of the line"),
        e("neg.en.merge-chat", "com.whatsapp", null, "Merge"),
        e("neg.es.mi-casa", maps, "navigation", "En 5 mi casa, gira a la derecha"),
        e("neg.es.millas-word", maps, "navigation", "Gira a la derecha en 5 millas"),
        e("en.timer.remaining-tail", clock, null, "0:42 remaining"),
        e("neg.en.left-word", clock, null, "3 items left"),
        // ---- Transport, English [plan] -----------------------------------------------------------------------------
        e("en.transit.board", citymapper, null, "Take the bus 27 at Example Stop"),
        e("en.transit.train", citymapper, null, "Board the train 5"),
        e("en.transit.alight", citymapper, null, "Get off at Example Station"),
        e("en.transit.labeled", citymapper, null, "Line: 22", "Stop: Example Square"),
        e("en.transit.mode", citymapper, null, "Transport: subway", "Line 3"),
        e("en.transit.stops", citymapper, null, "Get off in 3 stops"),
        e("en.transit.tube", citymapper, null, "Take the Tube"),
        // ---- Workout (Hevy), English [plan] ------------------------------------------------------------------------
        e("en.workout.views", hevy, "workout", views = listOf("Bench Press (Synthetic)", "Set 2 of 4 - 60 kg x 8 reps")),
        e("en.workout.lbs", hevy, "workout", views = listOf("Squat (Synthetic)", "Set 2/4 - 135 lbs x 10 reps")),
        e("en.workout.labeled", hevy, null, "Current exercise: Example Row", "Set 3 of 4"),
        e("en.workout.weight-reps", hevy, "workout", "Exercise: Example Curl", "Weight: 50 lbs\nReps: 12"),
        e("en.workout.rest", hevy, "workout", "Rest 1:30"),
        e("en.workout.rest-timer", hevy, "workout", "Rest timer 1:00"),
        e("en.workout.rest-finished", hevy, null, "Rest finished"),
        e("en.workout.ended", hevy, null, "Workout finished"),
        e("en.timer.duration", clock, null, "Timer 5:00"),
        e("en.timer.remaining", clock, null, "Time remaining 0:42"),
        e("en.timer.left", clock, null, "2:30 left"),
        e("en.timer.ended", clock, null, "Timer finished"),
        e("en.call.incoming", "org.example.phone", null, "Incoming call"),
        e("en.message.from", "com.whatsapp", null, "New message from Ann Example"),
        // ---- Two languages in one notification [edge] --------------------------------------------------------------
        e("mix.nav.en-instruction-es-street", maps, "navigation", "Turn right in 500 ft", "Calle Ejemplo"),
        e("mix.nav.es-instruction-en-street", maps, "navigation", "Gira a la derecha en 120 m", "Main Street"),
        e("mix.workout.es-set-en-exercise", hevy, "workout", views = listOf("Bench Press (Synthetic)", "Serie 2/4 - 60 kg x 8 reps")),
    )

    private val full = AppContentPolicy(ContentLevel.ALL_STANDARD_CONTENT, transmit = true, advanced = true)

    private fun run(entry: Entry): String {
        var elapsed = 0L
        val session = LocalContentSession(mapOf(entry.pkg to full), true, { elapsed }, { 1_700_000_000_000 + elapsed }, habitual = true)
        val input = object : ContentInput {
            override fun contains(field: ContentField) = field in entry.fields
            override fun read(field: ContentField) = entry.fields[field]
            override fun times() = ContentTimes()
            override fun category() = entry.category
            override fun advanced() = AdvancedText(entry.views.map { PublicText(TextOrigin.RV_COMPACT, TextRole.VISUAL, it) })
        }
        session.receive(entry.pkg, false, true, { "corpus" }, { input }, { 1_700_000_000_000 })
        elapsed = 10
        val finding = session.contextDiagnostics().first().observation.finding
        val hud = session.transmittable().firstOrNull()?.let(session::contextHud)
        val fields = finding.fields.entries.sortedBy { it.key.name }
            .joinToString(",") { (field, datum) -> "${field.name}=${datum.value}@${datum.origins.map { it.name }.sorted().joinToString("+")}" }
        val hudText = hud?.let { h ->
            "${h.template.name} ${h.state?.name ?: "-"} {" + h.fields.entries.sortedBy { it.key.name }.joinToString(",") { "${it.key.name}=${it.value.value}" } + "}"
        } ?: "none"
        return "${entry.id} | ${finding.category.name} ${finding.state?.name ?: "-"} ${finding.confidence.name} ${finding.reason.name}" +
            " [${finding.evidence.map { it.name }.sorted().joinToString("+")}] {$fields} | hud $hudText"
    }

    @Test fun `bilingual corpus matches the recorded reference entry by entry`() {
        assertEquals("corpus ids are unique", corpus.size, corpus.map { it.id }.toSet().size)
        val actual = corpus.map(::run)
        File("build").mkdirs()
        File("build/recognition-corpus-actual.txt").writeText(actual.joinToString("\n", postfix = "\n"))
        val reference = javaClass.getResource("/recognition-corpus.txt")?.readText()?.lines()?.filter { it.isNotBlank() && !it.startsWith("#") }
            ?: error("recognition-corpus.txt is missing; record it from build/recognition-corpus-actual.txt")
        val expected = reference.associateBy { it.substringBefore(" | ") }
        assertEquals("every entry has a reference line", corpus.map { it.id }.toSet(), expected.keys)
        for (line in actual) assertEquals(line.substringBefore(" | "), expected.getValue(line.substringBefore(" | ")), line)
    }

    /** 19E.3: the entries the phase meant to change (English units and maneuvers). Everything else is still 0.9.4. */
    private val changedSince094 = setOf(
        "en.nav.case-e", "en.nav.turn-right-ft", "en.nav.half-mile", "en.nav.miles-title",
        "en.nav.yd-title", "en.nav.yards", "en.nav.feet", "en.nav.one-mile",
        "en.nav.slight-left", "en.nav.slight-right", "en.nav.sharp-left", "en.nav.sharp-right-onto",
        "en.nav.turn-sharp", "en.nav.turn-slight", "en.nav.bear-left", "en.nav.head-north-on",
        "en.nav.head-southwest", "en.nav.continue-onto", "en.nav.continue-on", "en.nav.straight-mi",
        "en.nav.uturn-ft", "en.nav.exit", "en.nav.exit-number", "en.nav.exit-toward",
        "en.nav.exit-right", "en.nav.roundabout-2nd", "en.nav.roundabout-onto", "en.nav.roundabout-third",
        "en.nav.merge-onto", "en.nav.merge", "en.nav.arrived", "en.edge.glued",
        "en.edge.quarter", "en.edge.thousands", "en.edge.nbsp", "en.edge.upper",
        "en.edge.no-category", "mix.nav.en-instruction-es-street", "en.timer.left",
    )

    private val addedIn095 = setOf("neg.en.minutes", "neg.en.mile-marker", "neg.en.head-word", "neg.en.merge-chat", "neg.es.mi-casa", "neg.es.millas-word",
        "en.timer.remaining-tail", "neg.en.left-word")

    @Test fun `every entry outside the intended English changes is exactly the 0_9_4 result, and no Spanish entry changed`() {
        val baseline = javaClass.getResource("/recognition-corpus-094.txt")?.readText()?.lines()
            ?.filter { it.isNotBlank() && !it.startsWith("#") }?.associateBy { it.substringBefore(" | ") }
            ?: error("recognition-corpus-094.txt is missing")
        assertEquals(corpus.map { it.id }.toSet() - addedIn095, baseline.keys)
        assertTrue("no Spanish entry may change", changedSince094.none { it.startsWith("es.") })
        for (line in corpus.map(::run)) {
            val id = line.substringBefore(" | ")
            if (id in addedIn095) continue
            if (id in changedSince094) assertNotEquals("$id was meant to change", baseline.getValue(id), line)
            else assertEquals(id, baseline.getValue(id), line)
        }
    }
}
