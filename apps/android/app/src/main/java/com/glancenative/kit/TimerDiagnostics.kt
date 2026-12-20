// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative.kit

import kotlin.math.abs

internal enum class TimerState { UNKNOWN, EXERCISE, REST_CANDIDATE, REST_ACTIVE, REST_FINISHED, WORKOUT_FINISHED }
internal enum class TimerReason { INSUFFICIENT, PERIODIC, IRREGULAR, STANDARD_COUNTDOWN, REFERENCE_REACHED, COUNTDOWN_DISABLED, COUNT_UP, REMOVED, CLOCK_CHANGED, NO_REFERENCE, PAST_REFERENCE_UNOBSERVED, STALE, AWAITING_EVENT }
internal enum class TimerMarker { REST_START, NATURAL_END, MANUAL_STOP, DURATION_CHANGE, NEXT_EXERCISE }
internal data class ManualTimerMark(val marker: TimerMarker, val receivedMs: Long, val version: Long)

internal data class TimerTrace(
    val id: String, val version: Long, val receivedMs: Long, val deltaMs: Long?, val kind: String,
    val changed: Boolean, val duplicate: Boolean, val referenceOffsetMs: Long?,
    val chronometer: Boolean?, val countdown: Boolean?,
) {
    fun wire() = """{"id":"$id","version":$version,"receivedMs":$receivedMs,"deltaMs":$deltaMs,"kind":"$kind","changed":$changed,"duplicate":$duplicate,"referenceOffsetMs":$referenceOffsetMs,"chronometer":$chronometer,"countdown":$countdown}"""
}

internal data class TimerReport(
    val state: TimerState, val reason: TimerReason, val confidence: String,
    val samples: Int, val intervals: Int, val deltaMs: Long?, val medianMs: Long?, val variationMs: Long?,
    val referenceOffsetMs: Long?, val referenceChanged: Boolean, val changed: Boolean,
    val flags: Int?, val timeoutAfterMs: Long?, val remainingMs: Long?,
    val chronometer: Boolean?, val countdown: Boolean?,
) {
    fun wire() = """{"state":"$state","reason":"$reason","confidence":"$confidence","samples":$samples,"intervals":$intervals,"deltaMs":$deltaMs,"medianMs":$medianMs,"variationMs":$variationMs,"referenceOffsetMs":$referenceOffsetMs,"referenceChanged":$referenceChanged,"changed":$changed,"flags":$flags,"timeoutAfterMs":$timeoutAfterMs,"remainingMs":$remainingMs,"chronometer":$chronometer,"countdown":$countdown}"""
    fun atAge(ageMs: Long): TimerReport {
        val remaining = remainingMs?.let { (it - ageMs.coerceAtLeast(0)).coerceAtLeast(0) }
        return when {
            state == TimerState.REST_CANDIDATE && reason == TimerReason.STANDARD_COUNTDOWN && remaining == 0L -> copy(state = TimerState.UNKNOWN, reason = TimerReason.AWAITING_EVENT, confidence = "NONE", remainingMs = 0)
            state == TimerState.REST_CANDIDATE && reason == TimerReason.PERIODIC && ageMs > 3_500 -> copy(state = TimerState.UNKNOWN, reason = TimerReason.STALE, confidence = "NONE")
            else -> copy(remainingMs = remaining)
        }
    }
}

/** Pure, bounded diagnostics. Epoch references stay in RAM; no key, package or notification text. */
internal class TimerDiagnostics(private val startedMs: Long, private val maxVersion: Long = 100) {
    companion object { const val MAX_TIMER_MS = 86_400_000L; const val CLOCK_TOLERANCE_MS = 1_000L }
    private data class Track(
        var wall: Long = 0, var elapsed: Long = -1, var reference: Long? = null,
        var invalidReference: Long? = null, var invalidClock: Boolean = false,
        var activeReference: Long? = null,
        var removed: Boolean = false,
        var samples: Int = 0, var lastEffective: Long? = null, var periodic: Boolean = false,
        var irregular: Int = 0, val intervals: ArrayDeque<Long> = ArrayDeque(),
        var report: TimerReport? = null,
    )
    private val tracks = linkedMapOf<String, Track>()
    private val history = ArrayDeque<TimerTrace>()
    private val marks = ArrayDeque<ManualTimerMark>()
    var latest: TimerReport? = null
        private set
    fun traces() = history.toList()
    fun markers() = marks.toList()
    fun reportsAt(elapsed: Long): Map<String, TimerReport> = tracks.mapNotNull { (id, track) ->
        track.report?.let { id to it.atAge((elapsed - track.elapsed).coerceAtLeast(0)) }
    }.toMap()
    fun mark(marker: TimerMarker, elapsed: Long, version: Long) {
        if (marks.size == 16) marks.removeFirst()
        marks.addLast(ManualTimerMark(marker, (elapsed - startedMs).coerceIn(0, 300_000), version))
        // Manual ground truth is kept separately; it NEVER trains or confirms the classifier.
    }
    private fun median(values: List<Long>): Long? {
        if (values.isEmpty()) return null
        val sorted = values.sorted(); val n = sorted.size
        return if (n % 2 == 1) sorted[n / 2] else sorted[n / 2 - 1] + (sorted[n / 2] - sorted[n / 2 - 1]) / 2
    }

    fun receive(id: String, version: Long, kind: String, elapsed: Long, wall: Long,
                reference: Long?, chrono: Boolean?, countdown: Boolean?, flags: Int?, timeout: Long?,
                changed: Boolean, duplicate: Boolean): TimerReport {
        require(Regex("^n-00[1-8]$").matches(id) && version in 0..maxVersion && kind in setOf("created", "updated", "removed"))
        val t = tracks.getOrPut(id) { check(tracks.size < 8); Track() }
        if (t.removed && kind == "created") { t.periodic = false; t.intervals.clear(); t.lastEffective = null; t.activeReference = null; t.irregular = 0 }
        val priorElapsed = t.elapsed
        val delta = if (priorElapsed >= 0 && elapsed >= priorElapsed) elapsed - priorElapsed else null
        val clockJump = priorElapsed >= 0 && (elapsed < priorElapsed || abs((wall - t.wall) - (elapsed - priorElapsed)) > CLOCK_TOLERANCE_MS)
        if (clockJump) { t.invalidReference = reference; t.invalidClock = true; t.activeReference = null; t.periodic = false; t.intervals.clear() }
        if (t.invalidClock && reference != t.invalidReference) t.invalidClock = false
        val referenceChanged = priorElapsed >= 0 && reference != t.reference
        val offset = reference?.takeIf { it > 0 && wall > 0 }?.let { it - wall }?.takeIf { it in -MAX_TIMER_MS..MAX_TIMER_MS }
        t.samples = (t.samples + 1).coerceAtMost(1_000)
        if (!duplicate && kind != "removed") {
            val effectiveDelta = t.lastEffective?.let { elapsed - it }
            if (effectiveDelta != null && effectiveDelta > 0 && effectiveDelta <= 300_000 && !clockJump) {
                if (t.intervals.size == 32) t.intervals.removeFirst()
                t.intervals.addLast(effectiveDelta)
                if (effectiveDelta in 700..1_400) t.irregular = 0 else t.irregular++
                val recent = t.intervals.takeLast(3)
                if (recent.size == 3 && recent.all { it in 700..1_400 }) t.periodic = true
                if (t.irregular >= 2) t.periodic = false
            }
            t.lastEffective = elapsed
        }
        val explicit = chrono == true && countdown == true && offset != null && !t.invalidClock
        if (t.activeReference != null && !explicit) { t.periodic = false; t.intervals.clear() }
        val med = median(t.intervals.toList())
        val variation = med?.let { center -> median(t.intervals.map { abs(it - center) }) }
        val (state, reason) = when {
            kind == "removed" -> TimerState.UNKNOWN to TimerReason.REMOVED
            t.invalidClock -> TimerState.UNKNOWN to TimerReason.CLOCK_CHANGED
            explicit && offset!! > 0 -> TimerState.REST_CANDIDATE to TimerReason.STANDARD_COUNTDOWN
            explicit && t.activeReference == reference -> TimerState.UNKNOWN to TimerReason.REFERENCE_REACHED
            explicit -> TimerState.UNKNOWN to TimerReason.PAST_REFERENCE_UNOBSERVED
            chrono == true && countdown == false -> TimerState.UNKNOWN to TimerReason.COUNT_UP
            chrono == true && countdown == true -> TimerState.UNKNOWN to TimerReason.NO_REFERENCE
            t.periodic -> TimerState.REST_CANDIDATE to TimerReason.PERIODIC
            chrono == false -> TimerState.UNKNOWN to TimerReason.COUNTDOWN_DISABLED
            t.irregular >= 2 -> TimerState.UNKNOWN to TimerReason.IRREGULAR
            else -> TimerState.UNKNOWN to TimerReason.INSUFFICIENT
        }
        if (reason == TimerReason.STANDARD_COUNTDOWN) t.activeReference = reference
        if (!explicit || kind == "removed") t.activeReference = null
        val report = TimerReport(state, reason, if (reason == TimerReason.STANDARD_COUNTDOWN) "MEDIUM" else if (state == TimerState.REST_CANDIDATE) "LOW" else "NONE",
            t.samples, t.intervals.size, delta, med, variation, offset, referenceChanged, changed,
            flags?.takeIf { it >= 0 }, timeout?.takeIf { it in 0..MAX_TIMER_MS },
            if (explicit && kind != "removed") offset!!.coerceAtLeast(0) else null, chrono, countdown)
        if (history.size == 64) history.removeFirst()
        history.addLast(TimerTrace(id, version, (elapsed - startedMs).coerceIn(0, 300_000), delta, kind, changed, duplicate, offset, chrono, countdown))
        t.elapsed = elapsed; t.wall = wall; t.reference = reference
        t.removed = kind == "removed"
        t.report = report
        latest = report
        return report
    }
    fun forget(id: String) {
        val removed = tracks.remove(id)
        history.removeAll { it.id == id }
        if (removed?.report === latest) latest = null
    }
    fun clear() { tracks.clear(); history.clear(); marks.clear(); latest = null }
}
