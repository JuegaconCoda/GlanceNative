// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative.context

import com.glancenative.content.ContentFrame
import com.glancenative.content.ContentLevel
import com.glancenative.content.ExtractedContent
import com.glancenative.content.NoticeOccurrence
import com.glancenative.kit.TimerReason
import com.glancenative.kit.TimerReport
import com.glancenative.rules.FilterLibrary
import com.glancenative.rules.FilterRuleEngine
import com.glancenative.rules.RuleMatch
import kotlin.math.abs

/** One bounded ledger per habitual channel, accessed only under its session monitor. */
internal class ContextLedger(
    private val limit: Int,
    private val fingerprint: (List<String>) -> String,
    /** 19B.1B: the user's rules (read under the session monitor) and a counter of rule matches (ids only). */
    private val rules: () -> FilterLibrary = { FilterLibrary.EMPTY },
    private val matched: (RuleMatch) -> Unit = {},
    private val classify: (ContextRuleInput) -> ContextFinding = ContextRules::classify,
) {
    companion object {
        const val TTL_MS = 120_000L
        private const val REMOVAL_TTL_MS = 15_000L
        private const val SAMPLE_FRESH_MS = 6_000L
        private val restTerminal = setOf(ContextState.REST_ENDED, ContextState.REST_CANCELLED)
    }

    private data class Point(val category: ContextCategory, val state: ContextState, val at: Long,
        val exercise: String?, val maneuver: String?, val restUntil: Long?)
    private data class Evidence(val category: ContextCategory, val at: Long, val restUntil: Long? = null,
        val hasWorkoutSummary: Boolean = false)
    private data class Entry(
        val at: Long, val observation: ContextObservation, val structure: String?, val template: ContextFinding?,
        val lastPoint: Point?, val uncertainSince: Long?, val signals: ContextSignals?,
        val nativeRemainingMs: Long?, val textFreshForMs: Long?, val replayedAgeMs: Long = 0,
        val originalAt: Long = at, val evidence: Evidence? = null, val partial: Boolean = false,
    ) {
        val removed get() = observation.finding.reason == ContextReason.REMOVED
        val expires get() = originalAt + if (removed) REMOVAL_TTL_MS else TTL_MS
        // These fields describe the still-active card. Keep them until it updates or is removed,
        // so discarding a diagnostic receipt cannot put the raw expired countdown back on the HUD.
        val hasWorkoutSummary get() = observation.finding.let {
            it.category == ContextCategory.WORKOUT_REST &&
                (ContextField.EXERCISE in it.fields || ContextField.SET in it.fields)
        }
        val isRestTerminal get() = observation.finding.state in restTerminal
        // 19D.1.2, one rule for every mode: a source that is still active is current content. Whatever presents a HUD template
        // stays until the source removes it, replaces it or the channel stops; silence alone never expires it. The diagnostic
        // receipts (observations) keep their own two-minute bound, and countdowns keep their own freshness rules (display()).
        val activeSource get() = !removed && observation.finding.hudTemplate() != null
        val neededForPresentation get() = hasWorkoutSummary || isRestTerminal || evidence != null && !partial || activeSource ||
            observation.finding.state == ContextState.WORKOUT_ENDED
        val restDeadline get() = lastPoint?.let { it.restUntil ?: it.at + SAMPLE_FRESH_MS }
    }

    private val entries = linkedMapOf<String, Entry>()
    fun forget(alias: String) { entries.remove(alias) }
    fun clear() { entries.clear() }
    fun prune(now: Long) {
        entries.values.removeAll { now < it.at || (now >= it.expires && !it.neededForPresentation) }
    }
    fun nextExpiry(now: Long): Long? {
        prune(now)
        return entries.values.asSequence().filterNot { it.neededForPresentation }.minOfOrNull { it.expires }
    }

    fun remove(occurrence: NoticeOccurrence, revision: Long, now: Long) {
        prune(now)
        val previous = entries[occurrence.alias]?.takeIf { it.observation.occurrence == occurrence } ?: return
        forget(occurrence.alias)
        // Keep only a short-lived technical receipt. Drop the classification, fields and prior state.
        put(Entry(now, ContextObservation(occurrence, revision, previous.observation.source,
            ContextFinding.generic(ContextReason.REMOVED), null), null, null, null, null, null, null, null))
    }

    fun observe(occurrence: NoticeOccurrence, revision: Long, now: Long, content: ExtractedContent,
        advancedAllowed: Boolean, signals: ContextSignals, timer: TimerReport,
        replayedAgeMs: Long = 0, filters: Set<ContextFilter> = emptySet(), count: Boolean = true) {
        prune(now)
        val library = rules()
        val previous = entries[occurrence.alias]?.takeIf { !it.removed && it.observation.occurrence == occurrence }
        val nativeRemaining = timer.remainingMs?.takeIf { it > 0 && timer.reason == TimerReason.STANDARD_COUNTDOWN }
        val sample = ContextSample.from(content, advancedAllowed, signals, nativeRemaining != null, filters,
            library.covers(content.source))
        val structure = sample?.let {
            // Retain a session-salted digest instead of an extra copy of evaluated strings.
            fingerprint(buildList {
                add(it.input.category.orEmpty()); add(it.input.signals.style.name); add(it.input.signals.call.name)
                add(it.input.signals.progress.toString())
                add(filters.sorted().joinToString()); add(library.revision); add(it.input.rulesOnly.toString())
                add(it.input.nativeCountdown.toString()); add(it.input.clocks.sorted().joinToString())
                it.input.lines.forEach { line -> add(line.origin.name); add(line.text) }
            })
        }
        val template = when {
            sample == null -> ContextFinding.generic(ContextReason.PRIVACY)
            previous?.template != null && structure == previous.structure -> previous.template
            library.rules.isEmpty() -> classify(sample.input)
            else -> FilterRuleEngine.resolve(library, sample.input, classify)
        }
        // A rule counts once per notice: again only if the notice now matches a different rule or version.
        template.rule?.let { rule -> if (count && previous?.template?.rule != rule) matched(rule) }
        val priorPoint = previous?.lastPoint?.takeIf { point ->
            now - point.at < TTL_MS && previous.uncertainSince?.let { now - it <= SAMPLE_FRESH_MS } != false
        }
        val finding = sample?.let {
            resolveClock(template, it, nativeRemaining, priorPoint?.takeIf { p -> now - p.at <= SAMPLE_FRESH_MS },
                replayedAgeMs > SAMPLE_FRESH_MS)
        } ?: template
        val exercise = exerciseSignature(finding)
        val current = if (finding.state == ContextState.EXERCISE && priorPoint?.state == ContextState.REST_ACTIVE &&
            now < (priorPoint.restUntil ?: priorPoint.at + SAMPLE_FRESH_MS) &&
            (priorPoint.exercise == null || priorPoint.exercise == exercise) && finding.reason != ContextReason.EXPLICIT_STATE) {
            finding.copy(state = null, reason = ContextReason.INCOMPLETE_TRANSITION)
        } else finding
        val restUntil = current.fields[ContextField.REMAINING_SECONDS]?.takeIf { current.state == ContextState.REST_ACTIVE }?.let {
            if (it.origins == setOf(ContextOrigin.ANDROID_COUNTDOWN)) nativeRemaining?.let { remaining -> now + remaining }
            else it.value.toLongOrNull()?.let { seconds -> now + (seconds * 1000 - replayedAgeMs).coerceAtLeast(0) }
        }
        val point = current.state?.let { state ->
            Point(current.category, state, now, exercise, maneuverSignature(current), restUntil)
        }
        val transition = if (point != null && priorPoint != null && related(priorPoint.category, point.category)) {
            val maneuverChanged = point.state == ContextState.NAVIGATING && priorPoint.state == point.state &&
                priorPoint.maneuver != null && point.maneuver != null && priorPoint.maneuver != point.maneuver
            if (priorPoint.state != point.state || maneuverChanged) ContextTransition(priorPoint.state, point.state, revision, maneuverChanged)
            else previous.observation.lastTransition
        } else {
            previous?.observation?.lastTransition?.takeIf { point == null && priorPoint != null }
        }
        val textual = current.fields[ContextField.REMAINING_SECONDS]?.origins?.any { it != ContextOrigin.ANDROID_COUNTDOWN } == true
        val established = when (current.hudTemplate()) {
            HudTemplate.WORKOUT -> current.state != ContextState.WORKOUT_ENDED && current.reason != ContextReason.INCOMPLETE_TRANSITION
            HudTemplate.NAVIGATION -> current.state == ContextState.NAVIGATING
            HudTemplate.TRANSIT -> true
            HudTemplate.REST -> current.state == ContextState.REST_ACTIVE
            HudTemplate.MESSAGE, HudTemplate.CALL, HudTemplate.MEDIA -> true
            else -> false
        }
        val priorEvidence = previous?.evidence?.takeIf {
            now - it.at < TTL_MS && current.hudTemplate() == null && when (current.reason) {
                ContextReason.NO_EVIDENCE -> true
                ContextReason.MANEUVER_NEEDS_CONTEXT, ContextReason.NAVIGATION_WITHOUT_MANEUVER -> it.category in navigation
                ContextReason.ANDROID_CATEGORY -> current.category == ContextCategory.WORKOUT && it.category in workout
                else -> false
            }
        }
        val evidence = if (established) Evidence(current.category, now - replayedAgeMs, restUntil,
            current.category == ContextCategory.WORKOUT_REST &&
                (ContextField.EXERCISE in current.fields || ContextField.SET in current.fields))
            else priorEvidence
        val lastPoint = when (current.reason) {
            ContextReason.PRIVACY, ContextReason.FILTER_EXCLUDED, ContextReason.CONFLICT,
            ContextReason.LOCATION_SHARING, ContextReason.NAVIGATION_ENDED -> null
            else -> point ?: priorPoint
        }
        put(Entry(now, ContextObservation(occurrence, revision, content.source, current, transition), structure, template,
            lastPoint, if (point == null) previous?.uncertainSince ?: now else null, signals, nativeRemaining,
            (SAMPLE_FRESH_MS - replayedAgeMs).takeIf { textual }, replayedAgeMs, evidence = evidence,
            partial = !established && evidence != null))
    }

    fun reclassify(frame: ContentFrame, now: Long, ageMs: Long, advancedAllowed: Boolean, filters: Set<ContextFilter>) {
        prune(now)
        val previous = entries[frame.alias]?.takeIf { it.observation.occurrence == frame.occurrence } ?: return
        val signals = previous.signals ?: return
        // Changing a preference must not refresh an old turn or inherit an inferred transition.
        forget(frame.alias)
        observe(frame.occurrence, frame.sequence, now, frame.content, advancedAllowed, signals, frame.timer.atAge(ageMs),
            replayedAgeMs = previous.replayedAgeMs + (now - previous.at), filters = filters, count = false)
        entries[frame.alias]?.let { entries[frame.alias] = it.copy(originalAt = previous.originalAt) }
    }

    private fun put(entry: Entry) {
        val alias = entry.observation.occurrence.alias
        entries.remove(alias)
        if (entries.size >= limit) entries.remove(entries.keys.first())
        entries[alias] = entry
    }

    private fun resolveClock(base: ContextFinding, sample: ContextSample, native: Long?, previous: Point?, staleReplay: Boolean): ContextFinding {
        val rest = base.category == ContextCategory.WORKOUT_REST
        val timer = base.category == ContextCategory.TIMER
        if (!rest && !timer) return base
        val published = sample.clocks.filter { it.kind == if (rest) ContextClock.REST else ContextClock.TIMER }
        val clocks = if (staleReplay) emptyList() else published
        val durations = sample.clocks.filter { it.kind == ContextClock.DURATION }
        val evidence = base.evidence + (published + durations).map { it.origin }
        val values = clocks.map { it.seconds }.distinct()
        val total = durations.map { it.seconds }.distinct()
        val text = values.singleOrNull()
        val terminal = base.state in setOf(ContextState.REST_ENDED, ContextState.REST_CANCELLED, ContextState.TIMER_ENDED)
        if (values.size > 1 || total.size > 1 || terminal && ((text ?: 0) > 0 || native != null) ||
            base.state == ContextState.TIMER_PAUSED && native != null ||
            rest && base.state in setOf(ContextState.EXERCISE, ContextState.WORKOUT_ENDED) && ((text ?: 0) > 0 || native != null) ||
            text != null && native != null && abs(text - native / 1000) > 2) {
            return ContextFinding.generic(ContextReason.CONFLICT, ContextConfidence.LOW,
                if (native != null) evidence + ContextOrigin.ANDROID_COUNTDOWN else evidence)
        }
        val active = if (rest) ContextState.REST_ACTIVE else ContextState.TIMER_ACTIVE
        val ended = if (rest) ContextState.REST_ENDED else ContextState.TIMER_ENDED
        val remaining = text ?: native?.let { (it + 999) / 1000 }
        val priorClock = previous?.category == base.category && previous.state in setOf(active, ended)
        val fields = base.fields.toMutableMap()
        if (remaining != null) fields[ContextField.REMAINING_SECONDS] = ContextDatum(remaining.toString(),
            if (text == null) setOf(ContextOrigin.ANDROID_COUNTDOWN) else clocks.map { it.origin }.toSet())
        total.singleOrNull()?.takeIf { it > 0 && (remaining == null || it >= remaining) }?.let {
            fields[ContextField.DURATION_SECONDS] = ContextDatum(it.toString(), durations.map { item -> item.origin }.toSet())
        }
        return when {
            base.state == ContextState.TIMER_PAUSED -> base.copy(evidence = evidence)
            terminal -> base.copy(evidence = evidence, fields = fields)
            remaining == 0L && !priorClock -> base.copy(state = null, confidence = ContextConfidence.MEDIUM,
                reason = ContextReason.ZERO_WITHOUT_HISTORY, evidence = evidence, fields = fields)
            remaining != null -> base.copy(state = if (remaining > 0) active else ended,
                reason = if (text == null) ContextReason.NATIVE_COUNTDOWN else ContextReason.PUBLISHED_COUNTDOWN,
                evidence = if (native != null) evidence + ContextOrigin.ANDROID_COUNTDOWN else evidence, fields = fields)
            staleReplay && published.isNotEmpty() -> base.copy(reason = ContextReason.COUNTDOWN_STALE, evidence = evidence, fields = fields)
            else -> base.copy(evidence = evidence, fields = fields)
        }
    }

    fun observations(now: Long): List<ContextObservation> {
        prune(now)
        return entries.values.toList().asReversed().filter { now < it.expires }.map { display(it, now) }
    }

    fun expiredRestAlert(frame: ContentFrame, now: Long): Boolean {
        val entry = matchingEntry(frame) ?: return false
        return entry.isRestTerminal && !entry.hasWorkoutSummary && frame.content.metadata.ongoing != true &&
            now - entry.at + entry.replayedAgeMs >= SAMPLE_FRESH_MS
    }

    fun finding(frame: ContentFrame, now: Long): ContextFinding? {
        prune(now)
        return matchingEntry(frame)?.let { display(it, now).finding }
    }

    fun restRefreshAt(frame: ContentFrame, now: Long): Long? {
        val entry = matchingEntry(frame) ?: return null
        val finding = entry.observation.finding
        return when {
            finding.reason == ContextReason.INCOMPLETE_TRANSITION -> entry.restDeadline
            finding.state == ContextState.REST_ACTIVE -> entry.lastPoint?.restUntil
            entry.isRestTerminal -> now
            else -> null
        }
    }

    private fun matchingEntry(frame: ContentFrame) = entries[frame.alias]?.takeIf {
        it.observation.occurrence == frame.occurrence && it.observation.revision == frame.sequence
    }

    fun presentation(frame: ContentFrame, now: Long): ContextHud? {
        prune(now)
        val entry = matchingEntry(frame) ?: return null
        var observation = display(entry, now)
        if (entry.partial) {
            val evidence = entry.evidence ?: return null
            if (now - evidence.at >= TTL_MS) return null
            val category = if (evidence.category == ContextCategory.WORKOUT_REST &&
                evidence.restUntil?.let { now >= it } != false) {
                if (evidence.hasWorkoutSummary) ContextCategory.WORKOUT else return null
            } else evidence.category
            observation = observation.copy(finding = neutral(category, ContextReason.CONTEXT_CONTINUITY))
        }
        val ttl = (entry.textFreshForMs ?: entry.nativeRemainingMs)?.minus(now - entry.at)
            ?.coerceAtMost(SAMPLE_FRESH_MS)?.takeIf { it > 0 }
        val native = entry.nativeRemainingMs
        if (ttl != null && native != null && entry.textFreshForMs == null &&
            ContextField.REMAINING_SECONDS in observation.finding.fields) {
            val finding = observation.finding
            val seconds = (native - (now - entry.at) + 999) / 1000
            val clock = finding.fields.getValue(ContextField.REMAINING_SECONDS).copy(value = seconds.toString())
            observation = observation.copy(finding = finding.copy(fields = finding.fields + (ContextField.REMAINING_SECONDS to clock)))
        }
        return selectContextHud(frame, observation, ttl)
    }

    private fun display(entry: Entry, now: Long): ContextObservation {
        val observation = entry.observation
        val finding = observation.finding
        val age = now - entry.at
        if (finding.reason == ContextReason.INCOMPLETE_TRANSITION && entry.restDeadline?.let { now >= it } == true) {
            val accepted = entry.template ?: return observation
            return observation.copy(finding = accepted,
                lastTransition = ContextTransition(entry.lastPoint?.state, accepted.state, observation.revision))
        }
        val isRest = finding.state == ContextState.REST_ACTIVE
        val native = entry.nativeRemainingMs
        val reason = when {
            entry.isRestTerminal && age + entry.replayedAgeMs >= SAMPLE_FRESH_MS -> ContextReason.COUNTDOWN_STALE
            entry.hasWorkoutSummary && (finding.reason == ContextReason.ZERO_WITHOUT_HISTORY ||
                finding.reason == ContextReason.COUNTDOWN_STALE) -> finding.reason
            isRest && entry.lastPoint?.restUntil?.let { now >= it } == true -> ContextReason.REFERENCE_ELAPSED
            isRest || finding.state == ContextState.TIMER_ACTIVE -> when {
                entry.textFreshForMs != null && age > entry.textFreshForMs -> ContextReason.COUNTDOWN_STALE
                entry.textFreshForMs == null && native != null && age >= native -> ContextReason.REFERENCE_ELAPSED
                else -> return observation
            }
            else -> return observation
        }
        if (entry.hasWorkoutSummary && (!isRest || reason == ContextReason.REFERENCE_ELAPSED)) {
            return observation.copy(finding = finding.copy(category = ContextCategory.WORKOUT, state = null,
                reason = reason, fields = finding.fields.filterKeys { it in HudTemplate.WORKOUT.fields }))
        }
        return observation.copy(finding = finding.copy(state = null, reason = reason,
            fields = if (entry.isRestTerminal) emptyMap() else finding.fields - ContextField.REMAINING_SECONDS))
    }

    private fun neutral(category: ContextCategory, reason: ContextReason) =
        ContextFinding(category, null, ContextConfidence.MEDIUM, reason, emptySet())

    private fun related(previous: ContextCategory, current: ContextCategory): Boolean = previous == current ||
        previous in workout && current in workout || previous in navigation && current in navigation

    private val workout = setOf(ContextCategory.WORKOUT, ContextCategory.WORKOUT_REST)
    private val navigation = setOf(ContextCategory.NAVIGATION, ContextCategory.PUBLIC_TRANSPORT)

    private fun exerciseSignature(finding: ContextFinding) = signature(finding, ContextField.EXERCISE, ContextField.SET)
    private fun maneuverSignature(finding: ContextFinding) = signature(finding, ContextField.MANEUVER, ContextField.DIRECTION, ContextField.NEXT_POINT)
    private fun signature(finding: ContextFinding, vararg fields: ContextField): String? {
        val values = fields.map { finding.fields[it]?.value.orEmpty().lowercase() }
        return if (values.all(String::isEmpty)) null else fingerprint(values)
    }
}
