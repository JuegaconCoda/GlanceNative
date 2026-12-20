// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative.context

import com.glancenative.advanced.TextOrigin
import com.glancenative.advanced.TextRole
import com.glancenative.content.ContentLevel
import com.glancenative.content.ContentTimeParser
import com.glancenative.content.ExtractedContent
import com.glancenative.content.FieldAccess

internal data class ContextLine(val origin: ContextOrigin, val text: String) {
    override fun toString() = "ContextLine($origin)"
}

internal enum class ContextClock { REST, TIMER, DURATION }
internal data class ContextClockSample(val kind: ContextClock, val seconds: Long, val origin: ContextOrigin)
internal data class ContextRuleInput(
    val category: String?, val signals: ContextSignals, val lines: List<ContextLine>,
    val clocks: Set<ContextClock>, val nativeCountdown: Boolean,
    val filters: Set<ContextFilter> = emptySet(),
    val source: String = "",
    /** 19B.1B: L3 sample built only because a user rule covers the app; built-in classification is not run on it. */
    val rulesOnly: Boolean = false,
)

/** Second projection. At L3 only the already authorized title/text and selected filters are available. */
internal class ContextSample private constructor(val input: ContextRuleInput, val clocks: List<ContextClockSample>) {
    companion object {
        private const val MAX_LINES = 24
        private const val MAX_LINE = 192
        private val unsafe = Regex("[\\p{Cc}\\p{Cf}]")
        private val durationLine = Regex("^(descanso|rest(?: timer)?|temporizador|timer|duraci[oó]n|duration)(?:\\s*:\\s*|\\s+)(\\d.{0,49})$", RegexOption.IGNORE_CASE)
        private val remainingLine = Regex("^(?:restan|tiempo restante|time remaining)(?:\\s*:\\s*|\\s+)(\\d.{0,49})$", RegexOption.IGNORE_CASE)
        // 19E.3, English only: the time first ("2:30 left", "0:42 remaining"). Spanish puts it last and is unchanged.
        private val remainingTail = Regex("^(\\d.{0,40}?)\\s+(?:remaining|left)$", RegexOption.IGNORE_CASE)
        private val categories = setOf("msg", "email", "call", "missed_call", "voicemail", "transport", "navigation",
            "workout", "stopwatch", "event", "reminder", "progress", "location_sharing")

        fun from(content: ExtractedContent, advancedAllowed: Boolean, signals: ContextSignals, nativeCountdown: Boolean,
            filters: Set<ContextFilter>, rulesCover: Boolean = false): ContextSample? {
            val full = content.level == ContentLevel.ALL_STANDARD_CONTENT
            // L0-L2 are never inspected. L3 needs a filter choice or an active user rule for this app.
            if (!full && (content.level != ContentLevel.TITLE_AND_TEXT || filters.isEmpty() && !rulesCover)) return null
            val rulesOnly = !full && filters.isEmpty()
            val category = content.category?.takeIf { full && it in categories }
            val publishedMessage = full && advancedAllowed && content.advanced.texts.any {
                it.role == TextRole.MESSAGE && it.origin == TextOrigin.MESSAGING_LATEST
            }
            val selectedSignals = if (publishedMessage && signals.style == ContextStyle.NONE)
                signals.copy(style = ContextStyle.MESSAGING) else if (full) signals else ContextSignals()
            // Message, call and media payloads cannot masquerade as an instruction or workout.
            if (selectedSignals.style != ContextStyle.NONE || category in setOf("msg", "email", "call", "missed_call", "voicemail",
                    "transport", "event", "reminder", "location_sharing")) {
                return ContextSample(ContextRuleInput(category, selectedSignals, emptyList(), emptySet(), false, filters, content.source, rulesOnly), emptyList())
            }
            val lines = ArrayList<ContextLine>()
            val clocks = ArrayList<ContextClockSample>()
            val timerHint = ContextFilter.TIMER in filters || filters.isEmpty() && ContextFilter.TIMER in ContextCatalog.hints(content.source)
            fun add(origin: ContextOrigin, raw: String) {
                if (raw.length > MAX_LINE || lines.size + clocks.size >= MAX_LINES) return
                val text = raw.replace(unsafe, " ").trim()
                if (text.isEmpty()) return
                if (timerHint) {
                    val seconds = (remainingLine.matchEntire(text) ?: remainingTail.matchEntire(text))?.groupValues?.get(1)
                        ?.let(ContentTimeParser::seconds)
                    if (seconds != null) {
                        clocks.add(ContextClockSample(ContextClock.TIMER, seconds, origin))
                        return
                    }
                }
                val match = durationLine.matchEntire(text)
                val seconds = match?.let { ContentTimeParser.seconds(it.groupValues[2]) }
                if (match != null && seconds != null) {
                    val kind = when (match.groupValues[1].lowercase()) {
                        "descanso", "rest", "rest timer" -> ContextClock.REST
                        "temporizador", "timer" -> ContextClock.TIMER
                        else -> ContextClock.DURATION
                    }
                    clocks.add(ContextClockSample(kind, seconds, origin))
                } else {
                    lines.add(ContextLine(origin, text))
                }
            }
            content.fields.forEach { (field, value) ->
                if (content.level.permits(field) && value.access == FieldAccess.ACCESSIBLE && !value.truncated) {
                    val origin = ContextOrigin.valueOf(field.name)
                    value.values.forEach { text -> text.lineSequence().take(MAX_LINES).forEach { add(origin, it) } }
                }
            }
            if (full && advancedAllowed) content.advanced.texts.filter { it.role == TextRole.VISUAL }.forEach {
                val origin = when (it.origin) {
                    TextOrigin.RV_COMPACT -> ContextOrigin.RV_COMPACT
                    TextOrigin.RV_EXPANDED -> ContextOrigin.RV_EXPANDED
                    TextOrigin.BUILDER_COMPACT -> ContextOrigin.BUILDER_COMPACT
                    TextOrigin.BUILDER_EXPANDED -> ContextOrigin.BUILDER_EXPANDED
                    else -> null
                }
                if (origin != null) add(origin, it.text)
            }
            return ContextSample(ContextRuleInput(category, selectedSignals, lines, clocks.map { it.kind }.toSet(),
                nativeCountdown, filters, content.source, rulesOnly), clocks)
        }
    }
}
