// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative.content

import com.glancenative.kit.TimerReason
import com.glancenative.kit.TimerReport
import kotlin.math.abs

internal data class Sourced<T>(val value: T, val fields: Set<ContentField>, val evidence: String) {
    override fun toString() = "Sourced(value withheld, fields=$fields, evidence=$evidence)"
}
internal data class ExerciseData(
    val exercise: Sourced<String>? = null, val nextExercise: Sourced<String>? = null,
    val setIndex: Sourced<Int>? = null, val setTotal: Sourced<Int>? = null,
    val repetitions: Sourced<Int>? = null, val weight: Sourced<String>? = null,
    val weightUnit: Sourced<String>? = null, val reportedSeconds: Sourced<Long>? = null,
) { override fun toString() = "ExerciseData(values withheld)" }
internal enum class ContentState { UNKNOWN, EXERCISE_REPORTED, NEXT_EXERCISE_REPORTED, TIMER_CANDIDATE, REST_END_REPORTED, CANCELLATION_REPORTED, WORKOUT_END_REPORTED }
internal enum class ContentContext { GENERIC, MESSAGE, TIMER, FITNESS, NAVIGATION, REMINDER, MEDIA, UNKNOWN }
internal data class ContentInterpretation(val state: ContentState, val reason: String, val confidence: String, val data: ExerciseData = ExerciseData(), val context: ContentContext = ContentContext.UNKNOWN) {
    override fun toString() = "ContentInterpretation($state, $reason, $confidence, values withheld)"
}
internal interface NotificationContentAdapter {
    val sourcePackage: String
    fun interpret(content: ExtractedContent, timer: TimerReport, previousSeconds: Long?): ContentInterpretation
}

/** Reusable duration parser. An unlabeled clock is NOT interpreted as remaining rest time. */
internal object ContentTimeParser {
    private val clockPattern = Regex("^(\\d{1,3}):(\\d{2})(?::(\\d{2}))?$")
    private val unitPattern = Regex("^(?:(\\d{1,2})\\s*(?:h|hours?|horas?)\\s*)?(?:(\\d{1,3})\\s*(?:minutos?|mins?|m)\\s*)?(?:(\\d{1,5})\\s*(?:segundos?|seconds?|secs?|segs?|s)\\s*)?$")

    fun seconds(raw: String): Long? {
        val text = raw.trim().lowercase().replace('\u00a0', ' ')
        val clock = clockPattern.matchEntire(text)
        if (clock != null) {
            val a = clock.groupValues[1].toLong(); val b = clock.groupValues[2].toLong()
            val c = clock.groupValues[3].toLongOrNull()
            if (b > 59 || (c != null && c > 59)) return null
            return (if (c == null) a * 60 + b else a * 3600 + b * 60 + c).takeIf { it in 0..86_400 }
        }
        val units = unitPattern.matchEntire(text) ?: return null
        if (units.groupValues.drop(1).all(String::isEmpty)) return null
        val h = units.groupValues[1].toLongOrNull() ?: 0
        val m = units.groupValues[2].toLongOrNull() ?: 0
        val s = units.groupValues[3].toLongOrNull() ?: 0
        if ((h > 0 && m > 59) || ((h > 0 || m > 0) && s > 59)) return null
        return (h * 3600 + m * 60 + s).takeIf { it in 0..86_400 }
    }
}

/** Package-independent, explicitly labeled grammars. No adapters are registered by default. */
internal class UniversalContentInterpreter(private val adapters: List<NotificationContentAdapter> = emptyList()) {
    fun interpret(content: ExtractedContent, timer: TimerReport, previousSeconds: Long?): ContentInterpretation {
        val generic = interpretSignals(content, timer, previousSeconds)
        val text = content.fields.values.filter { it.access == FieldAccess.ACCESSIBLE && !it.truncated }
            .flatMap { it.values }.joinToString("\n")
        val context = when {
            generic.reason in setOf("CONFLICTING_CONTENT", "TEXT_STANDARD_TIME_CONFLICT", "CLOCK_CHANGED") -> ContentContext.UNKNOWN
            timer.remainingMs != null || generic.data.reportedSeconds != null -> ContentContext.TIMER
            content.category in setOf("msg", "email") -> ContentContext.MESSAGE
            content.category == "navigation" -> ContentContext.NAVIGATION
            content.category in setOf("reminder", "event") -> ContentContext.REMINDER
            content.category == "transport" -> ContentContext.MEDIA
            content.category == "workout" || generic.data.exercise != null || generic.data.setIndex != null -> ContentContext.FITNESS
            Regex("(?im)^\\s*(?:gira|turn)\\s+(?:a la )?(?:izquierda|derecha|left|right)\\b.{0,100}\\b\\d{1,4}\\s*(?:m|km)\\b").containsMatchIn(text) -> ContentContext.NAVIGATION
            Regex("(?im)^\\s*(?:mensaje|message)\\s*:").containsMatchIn(text) -> ContentContext.MESSAGE
            Regex("(?im)^\\s*(?:recordatorio|reminder)\\s*:").containsMatchIn(text) -> ContentContext.REMINDER
            text.isNotBlank() -> ContentContext.GENERIC
            else -> ContentContext.UNKNOWN
        }
        // An adapter can consume only this already minimized input, never an Android object.
        return adapters.singleOrNull { it.sourcePackage == content.source }?.interpret(content, timer, previousSeconds)
            ?: generic.copy(context = context)
    }
    private fun interpretSignals(content: ExtractedContent, timer: TimerReport, previousSeconds: Long?): ContentInterpretation {
        val found = mutableMapOf<String, MutableList<Sourced<String>>>()
        val states = mutableSetOf<ContentState>()
        fun add(name: String, value: String, field: ContentField, evidence: String = "EXPLICIT_LABEL") {
            found.getOrPut(name) { mutableListOf() }.add(Sourced(value, setOf(field), evidence))
        }
        for ((field, value) in content.fields) {
            if (value.access != FieldAccess.ACCESSIBLE || value.truncated) continue
            for (line in value.values.flatMap { it.lineSequence().take(64).toList() }) {
                Regex("^\\s*(?:ejercicio actual|current exercise|ejercicio|exercise)\\s*:\\s*(.{1,160})\\s*$", RegexOption.IGNORE_CASE).matchEntire(line)?.let { add("exercise", it.groupValues[1].trim(), field) }
                Regex("^\\s*(?:siguiente ejercicio|next exercise)\\s*:\\s*(.{1,160})\\s*$", RegexOption.IGNORE_CASE).matchEntire(line)?.let { add("next", it.groupValues[1].trim(), field) }
                Regex("^\\s*(?:serie|set)\\s*[:#]?\\s*(\\d{1,3})(?:\\s*(?:/|de|of)\\s*(\\d{1,3}))?\\s*$", RegexOption.IGNORE_CASE).matchEntire(line)?.let {
                    add("set", it.groupValues[1], field)
                    if (it.groupValues[2].isNotEmpty()) add("total", it.groupValues[2], field)
                }
                Regex("^\\s*(?:repeticiones|repetitions|reps)\\s*:?\\s*(\\d{1,3})\\s*$", RegexOption.IGNORE_CASE).matchEntire(line)?.let { add("reps", it.groupValues[1], field) }
                Regex("^\\s*(?:peso|weight)\\s*:?\\s*(\\d{1,4}(?:[.,]\\d{1,3})?)\\s*(kg|lbs?)\\s*$", RegexOption.IGNORE_CASE).matchEntire(line)?.let {
                    add("weight", it.groupValues[1].replace(',', '.'), field); add("unit", it.groupValues[2].lowercase(), field)
                }
                Regex("^\\s*(tiempo restante|remaining|restante|rest(?: timer)?|descanso|timer|temporizador)\\s*:?\\s*(.{1,80})\\s*$", RegexOption.IGNORE_CASE).matchEntire(line)?.let {
                    ContentTimeParser.seconds(it.groupValues[2])?.let { seconds ->
                        val evidence = if (it.groupValues[1].lowercase().contains("restante") || it.groupValues[1].equals("remaining", true)) "REMAINING_REPORTED" else "REST_TIME_CANDIDATE"
                        add("seconds", seconds.toString(), field, evidence)
                    }
                }
                val normalized = line.trim().lowercase().trimEnd('.', '!')
                when (normalized) {
                    "descanso finalizado", "descanso terminado", "descanso completado", "rest finished", "rest complete", "rest completed", "rest ended" -> states.add(ContentState.REST_END_REPORTED)
                    "descanso cancelado", "rest cancelled", "rest canceled" -> states.add(ContentState.CANCELLATION_REPORTED)
                    "entrenamiento finalizado", "workout finished", "workout completed" -> states.add(ContentState.WORKOUT_END_REPORTED)
                }
            }
        }
        fun one(name: String): Sourced<String>? {
            val values = found[name].orEmpty()
            if (values.map { it.value }.distinct().size != 1) return null
            return Sourced(values.first().value, values.flatMap { it.fields }.toSet(),
                if (values.any { it.evidence == "REMAINING_REPORTED" }) "REMAINING_REPORTED" else values.first().evidence)
        }
        fun number(name: String) = one(name)?.let { s -> s.value.toIntOrNull()?.takeIf { it in 1..999 }?.let { Sourced(it, s.fields, s.evidence) } }
        val data = ExerciseData(one("exercise"), one("next"), number("set"), number("total"), number("reps"),
            one("weight"), one("unit"), one("seconds")?.let { Sourced(it.value.toLong(), it.fields, it.evidence) })
        val conflicting = found.values.any { values -> values.map { it.value }.distinct().size > 1 } || states.size > 1 ||
            (data.setIndex != null && data.setTotal != null && data.setIndex.value > data.setTotal.value)
        if (conflicting || (states.isNotEmpty() && (data.reportedSeconds?.value ?: 0) > 0)) return ContentInterpretation(ContentState.UNKNOWN, "CONFLICTING_CONTENT", "NONE", data)
        if (timer.reason == TimerReason.CLOCK_CHANGED) return ContentInterpretation(ContentState.UNKNOWN, "CLOCK_CHANGED", "NONE", data)
        val standard = timer.remainingMs?.div(1000)
        if (standard != null && data.reportedSeconds != null && abs(standard - data.reportedSeconds.value) > 2) return ContentInterpretation(ContentState.UNKNOWN, "TEXT_STANDARD_TIME_CONFLICT", "NONE", data)
        states.singleOrNull()?.let { return ContentInterpretation(it, "EXPLICIT_TEXT_REPORTED_NOT_CAUSE_PROOF", "MEDIUM", data) }
        val seconds = data.reportedSeconds
        if (seconds != null) {
            val reason = when {
                seconds.evidence == "REMAINING_REPORTED" -> "EXPLICIT_REMAINING_TEXT"
                previousSeconds != null && seconds.value < previousSeconds -> "TEXT_TIME_DECLINING"
                else -> "REST_LABEL_TIME_AMBIGUOUS"
            }
            return ContentInterpretation(ContentState.TIMER_CANDIDATE, reason, if (reason == "REST_LABEL_TIME_AMBIGUOUS") "LOW" else "MEDIUM", data)
        }
        if (standard != null) return ContentInterpretation(ContentState.TIMER_CANDIDATE, "STANDARD_COUNTDOWN", "MEDIUM", data)
        if (timer.reason == TimerReason.PERIODIC) return ContentInterpretation(ContentState.TIMER_CANDIDATE, "CADENCE_ONLY", "LOW", data)
        if (data.nextExercise != null) return ContentInterpretation(ContentState.NEXT_EXERCISE_REPORTED, "EXPLICIT_NEXT_LABEL", "MEDIUM", data)
        if (data.exercise != null) return ContentInterpretation(ContentState.EXERCISE_REPORTED, "EXPLICIT_EXERCISE_LABEL", "MEDIUM", data)
        return ContentInterpretation(ContentState.UNKNOWN, "NO_UNAMBIGUOUS_CONTENT", "NONE", data)
    }
}
