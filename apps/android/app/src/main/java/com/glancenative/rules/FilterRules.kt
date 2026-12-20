// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative.rules

import com.glancenative.context.ContextCategory
import com.glancenative.context.ContextConfidence
import com.glancenative.context.ContextDatum
import com.glancenative.context.ContextField
import com.glancenative.context.ContextFilter
import com.glancenative.context.ContextFinding
import com.glancenative.context.ContextLine
import com.glancenative.context.ContextOrigin
import com.glancenative.context.ContextReason
import com.glancenative.context.ContextRuleInput
import com.glancenative.context.ContextSignals
import com.glancenative.content.ContentLevel
import com.glancenative.context.allows
import com.glancenative.context.hudTemplate
import java.net.URLDecoder
import java.net.URLEncoder
import java.text.Normalizer
import java.util.Locale
import java.util.UUID
import com.glancenative.R
import androidx.annotation.StringRes

/**
 * 19B.1B: user rules and custom filters. Pure Kotlin (no Android types) so matching, priorities, privacy and storage are
 * covered by JVM tests and by the "Probar regla" screen, which calls exactly this engine.
 *
 * A rule never adds data to a notice: it only chooses the category (or custom filter). The fields shown on the G2 are the
 * ones the built-in extractors find in the same authorised text, or none.
 */
internal enum class MatchMode(val label: String, val specificity: Int) {
    CONTAINS("Contiene el texto", 1), EXACT("Coincidencia exacta", 3), ANY("Contiene alguna", 1), ALL("Contiene todas", 2)
}

/** Kinds of public transport the built-in extractor already knows; a rule may say which one (icon only). */
internal enum class TransitMode(@StringRes val label: Int, val wire: String) {
    BUS(R.string.transit_bus, "bus"), TRAIN(R.string.transit_train, "train"), METRO(R.string.transit_metro, "subway"), TRAM(R.string.transit_tram, "tram")
}

/** Built-in categories a rule can point to: the real classifier categories, plus Notificaciones (the fallback). */
internal val ruleTargets: List<ContextCategory> = listOf(
    ContextCategory.PUBLIC_TRANSPORT, ContextCategory.NAVIGATION, ContextCategory.WORKOUT, ContextCategory.WORKOUT_REST,
    ContextCategory.TIMER, ContextCategory.MESSAGE, ContextCategory.CALL, ContextCategory.MEDIA, ContextCategory.RIDE,
    ContextCategory.PARCEL, ContextCategory.CALENDAR, ContextCategory.REMINDER, ContextCategory.EMAIL, ContextCategory.BANKING,
    ContextCategory.HOME, ContextCategory.WEATHER, ContextCategory.DOWNLOAD, ContextCategory.TRANSFER, ContextCategory.SECURITY,
    ContextCategory.SPORTS, ContextCategory.GENERIC,
)
@StringRes internal fun ContextCategory.ruleLabel(): Int = when (this) {
    ContextCategory.GENERIC -> R.string.rule_target_generic; ContextCategory.PUBLIC_TRANSPORT -> R.string.rule_target_public_transport; ContextCategory.WORKOUT_REST -> R.string.rule_target_workout_rest
    ContextCategory.MESSAGE -> R.string.rule_target_message; ContextCategory.CALL -> R.string.rule_target_call; else -> label
}

/** Where a rule sends a notice: a built-in category (optionally a transport kind) or one of the user's filters. */
internal data class RuleTarget(val category: ContextCategory? = null, val transit: TransitMode? = null, val custom: String? = null) {
    init {
        require((category == null) != (custom == null)) { "exactly one target" }
        require(transit == null || category == ContextCategory.PUBLIC_TRANSPORT)
        require(category == null || category in ruleTargets)
    }
}

internal data class FilterRule(
    val id: String, val name: String, val terms: List<String>, val mode: MatchMode, val target: RuleTarget,
    /** Real Android package names; empty means every app whose privacy level lets GlanceNative read the text. */
    val apps: Set<String> = emptySet(), val enabled: Boolean = true, val version: Int = 1,
    val created: Long = 0, val updated: Long = 0,
) {
    val normalized: List<String> by lazy { terms.map(::normalizeText).filter { it.isNotEmpty() } }
}

internal data class CustomFilter(
    /** Glyph shared with the built-in filters (pixel art editable in the HUD editor). The G2 shows it on the
     *  Notificaciones card, which follows General → Original unless Notificaciones has its own template. */
    val id: String, val name: String, val icon: String = "notice",
    val enabled: Boolean = true, val created: Long = 0, val updated: Long = 0,
)

internal data class RuleMatch(val ruleId: String, val ruleVersion: Int, val target: RuleTarget)

internal data class FilterLibrary(val rules: List<FilterRule> = emptyList(), val filters: List<CustomFilter> = emptyList()) {
    fun validate(icons: Set<String> = filterIcons) {
        require(rules.size <= MAX_RULES && filters.size <= MAX_FILTERS)
        require(rules.map { it.id }.toSet().size == rules.size && filters.map { it.id }.toSet().size == filters.size)
        require(rules.all { validId(it.id) && validName(it.name, true) && it.terms.size in 1..MAX_TERMS &&
            it.terms.all { term -> term.length in 1..MAX_TERM && term.none(Char::isISOControl) && normalizeText(term).isNotEmpty() } &&
            (it.mode != MatchMode.CONTAINS && it.mode != MatchMode.EXACT || it.terms.size == 1) &&
            it.apps.size <= MAX_APPS && it.apps.all(::validPackage) && it.version >= 1 })
        require(filters.all { validId(it.id) && validName(it.name, false) && it.icon in icons })
    }

    /** A rule whose custom filter was deleted stays stored but cannot match: it is shown as incompatible. */
    fun incompatible(rule: FilterRule) = rule.target.custom != null && filters.none { it.id == rule.target.custom }
    fun filter(id: String?) = filters.find { it.id == id }
    fun active(rule: FilterRule) = rule.enabled && !incompatible(rule) && (rule.target.custom == null || filter(rule.target.custom)?.enabled == true)
    /** True when at least one active rule may look at notices of [source] (used to build the L3 sample). */
    fun covers(source: String) = rules.any { active(it) && (it.apps.isEmpty() || source in it.apps) }
    /** Changes with any rule or filter edit; part of the classification cache key. */
    val revision: String by lazy { (rules.map { "${it.id}:${it.version}:${it.enabled}" } + filters.map { "${it.id}:${it.enabled}" }).sorted().joinToString(";") }

    companion object {
        val EMPTY = FilterLibrary()
        val filterIcons: Set<String> = ContextFilter.entries.map { it.icon }.toSet()
        const val MAX_RULES = 64; const val MAX_FILTERS = 16; const val MAX_TERMS = 8; const val MAX_TERM = 60; const val MAX_APPS = 8
        fun newId() = UUID.randomUUID().toString()
        private fun validId(id: String) = runCatching { UUID.fromString(id).toString() == id }.getOrDefault(false)
        fun validName(name: String, optional: Boolean) = (optional && name.isEmpty()) ||
            name.isNotBlank() && name.length <= 40 && name == name.trim() && name.none(Char::isISOControl)
        fun validPackage(value: String) = value.length in 3..200 && Regex("^[A-Za-z][A-Za-z0-9_]*(?:\\.[A-Za-z][A-Za-z0-9_]*)+$").matches(value)
    }
}

private val marks = Regex("\\p{M}+")
private val spacing = Regex("[\\s\\p{Z}]+")
/** Case, spacing, Unicode form and accents do not matter; letters, digits and punctuation do. No translation. */
internal fun normalizeText(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFKD)
    .replace(marks, "").replace(spacing, " ").trim().lowercase(Locale.ROOT)

internal object FilterRuleEngine {
    /** Lines a rule can read: only what the sample holds, i.e. what the app's privacy level already authorises. */
    private fun texts(lines: List<ContextLine>) = lines.map { it.origin to normalizeText(it.text) }

    /** Lines that satisfy [rule], or empty. Bounded: at most 24 lines × 8 terms of 60 characters, plain substring search. */
    fun matches(rule: FilterRule, lines: List<ContextLine>): Set<ContextOrigin> {
        val all = texts(lines)
        val terms = rule.normalized
        if (terms.isEmpty()) return emptySet()
        return when (rule.mode) {
            MatchMode.EXACT -> all.filter { it.second == terms[0] }.map { it.first }.toSet()
            MatchMode.CONTAINS, MatchMode.ANY -> all.filter { (_, text) -> terms.any { text.contains(it) } }.map { it.first }.toSet()
            MatchMode.ALL -> {
                val joined = all.joinToString("\n") { it.second }
                if (terms.all { joined.contains(it) }) all.filter { (_, text) -> terms.any { text.contains(it) } }.map { it.first }.toSet() else emptySet()
            }
        }
    }

    data class Candidate(val rule: FilterRule, val origins: Set<ContextOrigin>, val appScoped: Boolean)

    /** Deterministic order: app-scoped first, then more specific mode, longer terms, older rule, id. */
    private val order = compareByDescending<Candidate> { it.appScoped }.thenByDescending { it.rule.mode.specificity }
        .thenByDescending { c -> c.rule.normalized.sumOf { it.length } }.thenBy { it.rule.created }.thenBy { it.rule.id }

    /** Every active rule that matches, best first (the "Probar regla" screen also lists the losers as conflicts). */
    fun candidates(library: FilterLibrary, input: ContextRuleInput): List<Candidate> = library.rules.asSequence()
        .filter { library.active(it) && (it.apps.isEmpty() || input.source in it.apps) }
        .mapNotNull { rule -> matches(rule, input.lines).takeIf { it.isNotEmpty() }?.let { Candidate(rule, it, rule.apps.isNotEmpty()) } }
        .filter { c -> c.appScoped || allowed(c.rule.target, input.filters) }
        .sortedWith(order).toList()

    /** General rules respect the app's own filter selection; a rule written for that app is an explicit choice. */
    private fun allowed(target: RuleTarget, filters: Set<ContextFilter>) =
        if (target.custom != null) filters.isEmpty() else filters.allows(target.category!!)

    private fun confident(finding: ContextFinding) =
        finding.category != ContextCategory.GENERIC && finding.reason != ContextReason.CONFLICT &&
            (finding.confidence == ContextConfidence.HIGH || finding.confidence == ContextConfidence.MEDIUM)

    /** Specialised = a confident built-in result with its own G2 template (Transporte with line/stop, Navegación...). */
    private fun specialised(finding: ContextFinding) = confident(finding) && finding.hudTemplate() != null

    /**
     * Priority (documented in phase19b1b-summary.md):
     *  1. a rule for this app;  2. a specialised built-in classifier;  3. a rule for every app;  4. the generic built-in
     *  result (heading categories such as Paquetería, or Notificaciones). Privacy is upstream: the input only has
     *  authorised text, or no sample exists at all.
     */
    fun resolve(library: FilterLibrary, input: ContextRuleInput, builtIn: (ContextRuleInput) -> ContextFinding): ContextFinding {
        val base = if (input.rulesOnly) ContextFinding.generic(ContextReason.NO_EVIDENCE) else builtIn(input)
        val found = candidates(library, input)
        val best = found.firstOrNull() ?: return base
        if (!best.appScoped && specialised(base)) return base
        return apply(best, input, builtIn)
    }

    private fun apply(candidate: Candidate, input: ContextRuleInput, builtIn: (ContextRuleInput) -> ContextFinding): ContextFinding {
        val rule = candidate.rule
        val match = RuleMatch(rule.id, rule.version, rule.target)
        val evidence = candidate.origins
        val category = rule.target.category
            ?: return ContextFinding(ContextCategory.CUSTOM, null, ContextConfidence.MEDIUM, ContextReason.USER_RULE, evidence, rule = match)
        if (category == ContextCategory.GENERIC) return ContextFinding.generic(ContextReason.USER_RULE, ContextConfidence.MEDIUM, evidence).copy(rule = match)
        // Reuse the built-in extractor as if the user had chosen this filter for the app: it may find real fields
        // (line, stop, exercise...). Anything it does not find is simply absent; the rule adds none.
        val filter = category.filter()
        val refined = if (filter != null) builtIn(input.copy(filters = setOf(filter), rulesOnly = false)) else null
        val related = refined != null && (refined.category == category ||
            category == ContextCategory.WORKOUT && refined.category == ContextCategory.WORKOUT_REST ||
            category == ContextCategory.WORKOUT_REST && refined.category == ContextCategory.WORKOUT)
        if (related && confident(refined!!)) {
            // The user said which vehicle it is; only fills the mode when the notice itself did not say.
            val mode = rule.target.transit?.takeIf { ContextField.TRANSPORT_MODE !in refined.fields }
                ?.let { ContextField.TRANSPORT_MODE to ContextDatum(it.wire, evidence) }
            return refined.copy(reason = ContextReason.USER_RULE, rule = match, evidence = refined.evidence + evidence,
                fields = if (mode != null) refined.fields + mode else refined.fields)
        }
        return ContextFinding(category, null, ContextConfidence.MEDIUM, ContextReason.USER_RULE, evidence, rule = match)
    }
}

/** Result of "Probar regla". [blocked] explains why no rule may read this app's text. */
internal data class RuleTrial(
    @StringRes val blocked: Int? = null, val finding: ContextFinding? = null,
    val candidates: List<FilterRuleEngine.Candidate> = emptyList(), val applied: FilterRuleEngine.Candidate? = null,
) {
    /** Rules that also matched but lost: shown as conflicts the user can review. */
    val conflicts get() = candidates.filter { it != applied && it.rule.target != applied?.rule?.target }
}

internal object RuleTrials {
    /**
     * Runs the same admission rule as [com.glancenative.context.ContextSample] (L3 or L4 only; L3 reads title and text)
     * and the same [FilterRuleEngine.resolve] as the notification path, on text the user typed. Nothing is stored.
     * Android categories, styles and visible views are not simulated; with them a real L4 notice can be more specific.
     */
    fun run(library: FilterLibrary, title: String, text: String, source: String, level: ContentLevel,
        filters: Set<ContextFilter>, builtIn: (ContextRuleInput) -> ContextFinding): RuleTrial {
        if (level < ContentLevel.TITLE_AND_TEXT) return RuleTrial(blocked = when (level) {
            ContentLevel.DISABLED -> R.string.trial_blocked_off
            ContentLevel.NOTICE_ONLY -> R.string.trial_blocked_notice
            else -> R.string.trial_blocked_title
        })
        val full = level == ContentLevel.ALL_STANDARD_CONTENT
        if (!full && filters.isEmpty() && !library.covers(source)) return RuleTrial(blocked =
            R.string.trial_blocked_uncovered)
        val lines = buildList {
            title.lineSequence().map(String::trim).filter(String::isNotEmpty).take(4).forEach { add(ContextLine(ContextOrigin.TITLE, it.take(192))) }
            text.lineSequence().map(String::trim).filter(String::isNotEmpty).take(12).forEach { add(ContextLine(ContextOrigin.TEXT, it.take(192))) }
        }
        val input = ContextRuleInput(null, ContextSignals(), lines, emptySet(), false, filters, source, rulesOnly = !full && filters.isEmpty())
        val candidates = FilterRuleEngine.candidates(library, input)
        val finding = FilterRuleEngine.resolve(library, input, builtIn)
        val applied = finding.rule?.let { match -> candidates.find { it.rule.id == match.ruleId } }
        return RuleTrial(finding = finding, candidates = candidates, applied = applied)
    }
}

// ---- Local evaluation (13): counts only, never text ----

internal enum class RuleStatus(@StringRes val label: Int) {
    NEW(R.string.rule_status_new), OBSERVING(R.string.rule_status_observing), VALIDATED(R.string.rule_status_validated), NEEDS_ADJUSTMENT(R.string.rule_status_needs_adjustment), DISABLED(R.string.rule_status_disabled),
    INCOMPATIBLE(R.string.rule_status_incompatible)
}

/** Per rule: version, number of matched notices, coarse day of the last match, and the user's answers. No content. */
internal data class RuleStats(
    val ruleId: String, val version: Int, val matches: Int = 0, val lastDay: Long = 0,
    val validatedVersion: Int = 0, val adjustVersion: Int = 0, val snoozeUntil: Long = 0,
)

internal object RuleReview {
    const val MIN_MATCHES = 5
    const val MIN_AGE_MS = 48 * 3_600_000L
    const val SNOOZE_MS = 72 * 3_600_000L
    const val MAX_COUNT = 9_999

    fun status(library: FilterLibrary, rule: FilterRule, stats: RuleStats?): RuleStatus {
        val current = stats?.takeIf { it.version == rule.version }
        return when {
            library.incompatible(rule) -> RuleStatus.INCOMPATIBLE
            !rule.enabled -> RuleStatus.DISABLED
            current?.validatedVersion == rule.version -> RuleStatus.VALIDATED
            current?.adjustVersion == rule.version -> RuleStatus.NEEDS_ADJUSTMENT
            (current?.matches ?: 0) == 0 -> RuleStatus.NEW
            else -> RuleStatus.OBSERVING
        }
    }

    /** One discreet question when the app opens; never while the glasses are in use, never twice for the same version. */
    fun due(library: FilterLibrary, stats: Map<String, RuleStats>, now: Long): FilterRule? = library.rules
        .filter { rule ->
            val s = stats[rule.id]?.takeIf { it.version == rule.version } ?: return@filter false
            library.active(rule) && s.matches >= MIN_MATCHES && now - rule.updated >= MIN_AGE_MS &&
                s.validatedVersion != rule.version && s.adjustVersion != rule.version && now >= s.snoozeUntil
        }.minByOrNull { it.updated }

    fun record(stats: RuleStats?, rule: RuleMatch, day: Long): RuleStats {
        val base = stats?.takeIf { it.version == rule.ruleVersion } ?: RuleStats(rule.ruleId, rule.ruleVersion)
        return base.copy(matches = (base.matches + 1).coerceAtMost(MAX_COUNT), lastDay = day)
    }
    fun confirm(stats: RuleStats) = stats.copy(validatedVersion = stats.version)
    fun needsAdjustment(stats: RuleStats) = stats.copy(adjustVersion = stats.version)
    fun later(stats: RuleStats, now: Long) = stats.copy(snoozeUntil = now + SNOOZE_MS)
    /** 19C: the user's answer is reversible; counts stay (they hold no text), the question may come back later. */
    fun resetAnswer(stats: RuleStats) = stats.copy(validatedVersion = 0, adjustVersion = 0, snoozeUntil = 0)
    /** Statistics of deleted rules are dropped; a new rule version starts from zero. */
    fun retain(library: FilterLibrary, stats: Map<String, RuleStats>) =
        stats.filter { (id, s) -> library.rules.any { it.id == id && it.version == s.version } }
}

// ---- Storage format (line based, URL-encoded strings), shared by the store and the tests ----

internal object FilterCodec {
    private const val HEADER = "GN-FILTERS-1"
    private const val STATS = "GN-RULE-STATS-1"
    private fun e(value: String) = URLEncoder.encode(value, "UTF-8")
    private fun d(value: String) = URLDecoder.decode(value, "UTF-8")
    private fun list(values: Collection<String>) = values.joinToString(",") { e(it) }.ifEmpty { "-" }
    private fun unlist(value: String) = if (value == "-") emptyList() else value.split(',').map(::d)

    fun encode(library: FilterLibrary): String = buildString {
        appendLine(HEADER)
        library.filters.forEach { appendLine(listOf("F", it.id, e(it.name), it.icon, if (it.enabled) "1" else "0", it.created, it.updated).joinToString("|")) }
        library.rules.forEach { r ->
            appendLine(listOf("R", r.id, e(r.name), r.mode.name, r.target.category?.name ?: "-", r.target.transit?.name ?: "-",
                r.target.custom ?: "-", list(r.apps.sorted()), if (r.enabled) "1" else "0", r.version, r.created, r.updated, list(r.terms)).joinToString("|"))
        }
    }

    fun decode(text: String): FilterLibrary {
        val lines = text.split('\n').filter { it.isNotEmpty() }
        require(lines.firstOrNull() == HEADER && lines.size <= 1 + FilterLibrary.MAX_RULES + FilterLibrary.MAX_FILTERS)
        val filters = mutableListOf<CustomFilter>(); val rules = mutableListOf<FilterRule>()
        for (line in lines.drop(1)) {
            val p = line.split('|')
            when (p[0]) {
                "F" -> { require(p.size == 7); filters += CustomFilter(p[1], d(p[2]), p[3], p[4] == "1", p[5].toLong(), p[6].toLong()) }
                "R" -> {
                    require(p.size == 13)
                    val target = RuleTarget(p[4].takeUnless { it == "-" }?.let(ContextCategory::valueOf),
                        p[5].takeUnless { it == "-" }?.let(TransitMode::valueOf), p[6].takeUnless { it == "-" })
                    rules += FilterRule(p[1], d(p[2]), unlist(p[12]), MatchMode.valueOf(p[3]), target, unlist(p[7]).toSet(),
                        p[8] == "1", p[9].toInt(), p[10].toLong(), p[11].toLong())
                }
                else -> throw IllegalArgumentException("unknown line")
            }
        }
        return FilterLibrary(rules, filters)
    }

    fun encodeStats(stats: Collection<RuleStats>): String = buildString {
        appendLine(STATS)
        stats.sortedBy { it.ruleId }.forEach {
            appendLine(listOf(it.ruleId, it.version, it.matches, it.lastDay, it.validatedVersion, it.adjustVersion, it.snoozeUntil).joinToString("|"))
        }
    }

    fun decodeStats(text: String): Map<String, RuleStats> {
        val lines = text.split('\n').filter { it.isNotEmpty() }
        require(lines.firstOrNull() == STATS && lines.size <= 1 + FilterLibrary.MAX_RULES)
        return lines.drop(1).map { line ->
            val p = line.split('|'); require(p.size == 7)
            RuleStats(p[0], p[1].toInt(), p[2].toInt().coerceIn(0, RuleReview.MAX_COUNT), p[3].toLong(), p[4].toInt(), p[5].toInt(), p[6].toLong())
        }.associateBy { it.ruleId }
    }
}
