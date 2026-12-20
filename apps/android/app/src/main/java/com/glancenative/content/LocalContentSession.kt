// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative.content

import com.glancenative.advanced.TextOrigin
import com.glancenative.context.ContextCategory
import com.glancenative.context.ContextDiagnostic
import com.glancenative.context.ContextHud
import com.glancenative.context.ContextInputStatus
import com.glancenative.context.ContextFilter
import com.glancenative.context.ContextLedger
import com.glancenative.context.ContextConfidence
import com.glancenative.context.ContextPresentation
import com.glancenative.context.ContextReason
import com.glancenative.context.ContextSignals
import com.glancenative.kit.TimerDiagnostics
import com.glancenative.kit.TimerMarker
import com.glancenative.kit.TimerReport
import com.glancenative.kit.ManualTimerMark
import com.glancenative.rules.FilterLibrary
import com.glancenative.rules.RuleMatch
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID
import java.util.Locale

internal data class AppContentPolicy(val level: ContentLevel = ContentLevel.DISABLED, val transmit: Boolean = false,
    val advanced: Boolean = false, val priority: NoticePriority = NoticePriority.NORMAL, val pinned: Boolean = false,
    val contextFilters: Set<ContextFilter> = emptySet()) {
    fun differsOnlyInPresentation(previous: AppContentPolicy?) =
        previous != null && previous.copy(priority = priority, pinned = pinned) == this

    fun differsOnlyInRecognition(previous: AppContentPolicy?) =
        previous != null && previous.contextFilters != contextFilters && previous.copy(contextFilters = contextFilters) == this
}
internal enum class SourcePinResult { CHANGED, CHOOSE_NOTICE, NO_ACTIVE_NOTICE, UNAVAILABLE }
internal const val MAX_CONTENT_PACKAGE_LENGTH = 223
private val installedPackageName = Regex("^[A-Za-z][A-Za-z0-9_]*(?:\\.[A-Za-z][A-Za-z0-9_]*)+$")
internal fun validLegacyContentPackage(pkg: String) = pkg.length <= 180 && installedPackageName.matches(pkg)
internal fun validContentPackage(pkg: String) = pkg == "android" ||
    pkg.length <= MAX_CONTENT_PACKAGE_LENGTH && installedPackageName.matches(pkg)
internal data class ContentFrame(
    val alias: String, val sequence: Long, val kind: String, val receivedMs: Long,
    val changed: Set<ContentField>, val content: ExtractedContent,
    val timer: TimerReport, val interpretation: ContentInterpretation,
    val appAlias: String = "app-1", val channelAlias: String? = null, val wireVersion: Long = 0, val postedAgeMs: Long? = null,
    val occurrence: NoticeOccurrence = NoticeOccurrence(alias, sequence),
    val group: String? = null,
    val groupSummary: Boolean = false,
    val labelOwner: AppLabelOwner? = null,
    val callbackMs: Long? = null,
    val classifiedMs: Long? = null,
) {
    val habitualJson: String by lazy { ContentProjection.frame(this, habitual = true) }
    override fun toString() = "ContentFrame(v=$sequence, $kind, content withheld)"
}

/** RAM only. The transport wrapper receives a filtered projection, never Android objects. */
internal class LocalContentSession(
    policies: Map<String, AppContentPolicy>, approved: Boolean,
    private val elapsedMs: () -> Long, private val wallMs: () -> Long,
    private val habitual: Boolean = false,
    private var mainMode: MainDisplayMode? = null,
    /** 19B.1B: user rules; a session without them classifies exactly as before. */
    private val rules: () -> FilterLibrary = { FilterLibrary.EMPTY },
    ruleMatched: (RuleMatch) -> Unit = {},
) {
    constructor(selectedPackage: String, approved: Boolean, level: ContentLevel, elapsedMs: () -> Long, wallMs: () -> Long) :
        this(mapOf(selectedPackage to AppContentPolicy(level)), approved, elapsedMs, wallMs)
    companion object {
        const val TTL_MS = 600_000L
        const val MAX_FRAMES = 64
        const val MAX_IDENTITIES = 8
        const val MAX_EVENTS = 100
        const val MAX_APPS = 8
    }
    private val policies = policies.toMutableMap()
    init { require(approved && policies.size <= MAX_APPS && policies.keys.all(::validContentPackage) &&
        (habitual || policies.values.any { it.level != ContentLevel.DISABLED })) }
    val sessionAlias = UUID.randomUUID().toString().take(8)
    private val appAliases = policies.keys.sorted().mapIndexed { i, pkg -> pkg to "app-${i + 1}" }.toMap().toMutableMap()
    private val started = elapsedMs()
    private var lastClock = started
    private val salt = ByteArray(32).also(SecureRandom()::nextBytes)
    private val identities = linkedMapOf<String, String>()
    private val identitySources = mutableMapOf<String, String>()
    private val channels = linkedMapOf<String, String>()
    private val channelSources = mutableMapOf<String, String>()
    private val active = mutableSetOf<String>()
    private val lastPosted = mutableMapOf<String, Long>()
    private val fingerprints = mutableMapOf<String, Map<ContentField, String>>()
    private val fullHashes = mutableMapOf<String, String>()
    private val redactions = mutableMapOf<String, Set<ContentField>>()
    private val previousSeconds = mutableMapOf<String, Long?>()
    private val history = ArrayDeque<ContentFrame>()
    private val latest = linkedMapOf<String, ContentFrame>()
    private val presentation = PinnedPresentation()
    private val timing = TimerDiagnostics(started, if (habitual) 2_000_000_000L else 100L)
    private val extractor = NotificationContentExtractor()
    private val interpreter = UniversalContentInterpreter()
    private val contexts = if (habitual) ContextLedger(MAX_IDENTITIES, { digest(*it.toTypedArray()) },
        rules = rules, matched = ruleMatched) else null
    private var sequence = 0L
    private var wireSequence = 0L
    private var callbacks = 0L
    private var open = true
    var ignoredDuplicates = 0; private set
    var ignoredOlder = 0; private set
    var ending = "STOPPED"; private set
    var displaced = 0L; private set
    private fun digest(vararg values: String): String {
        val md = MessageDigest.getInstance("SHA-256"); md.update(salt)
        for (s in values) { md.update(s.length.toString().toByteArray()); md.update(0.toByte()); md.update(s.toByteArray(Charsets.UTF_8)) }
        val digits = "0123456789abcdef"
        return buildString(64) {
            for (byte in md.digest()) {
                val value = byte.toInt() and 255
                append(digits[value ushr 4]); append(digits[value and 15])
            }
        }
    }
    @Synchronized fun running(): Boolean {
        val now = elapsedMs()
        if (open && (now < lastClock || !habitual && now - started >= TTL_MS)) close("EXPIRED_OR_CLOCK_CHANGED")
        lastClock = now
        return open
    }
    @Synchronized fun remainingSeconds() = if (!running()) 0 else if (habitual) Int.MAX_VALUE else ((TTL_MS - (elapsedMs() - started)) / 1000).toInt()
    @Synchronized fun frames(): List<ContentFrame> = if (running()) history.toList() else emptyList()
    @Synchronized fun markers(): List<ManualTimerMark> = if (running()) timing.markers() else emptyList()
    @Synchronized fun mark(marker: TimerMarker) { if (running()) timing.mark(marker, elapsedMs(), sequence) }
    @Synchronized fun wireRevision() = if (running()) wireSequence else -1
    @Synchronized fun eventRevision() = if (running()) sequence else -1
    @Synchronized fun nextContextExpiry(): Long? = if (running()) contexts?.nextExpiry(elapsedMs()) else null

    @Synchronized fun contextHud(frame: ContentFrame): ContextHud? {
        val policy = policies[frame.content.source]
        if (!running() || policy?.transmit != true || policy.level < ContentLevel.TITLE_AND_TEXT ||
            latest[frame.alias] !== frame) return null
        return contexts?.presentation(frame, elapsedMs())
    }

    @Synchronized fun configuredIcon(frame: ContentFrame, resolveContext: Boolean = false): String? {
        val policy = policies[frame.content.source]
        if (!running() || policy?.transmit != true || policy.level == ContentLevel.DISABLED ||
            frame.kind == "removed" || latest[frame.alias] !== frame) return null
        val fallback = policy.contextFilters.singleOrNull()?.icon
        if (!resolveContext || frame.content.level < ContentLevel.TITLE_AND_TEXT) return fallback
        val finding = contexts?.finding(frame, elapsedMs()) ?: return fallback
        if (finding.reason == ContextReason.CONFLICT || finding.reason == ContextReason.FILTER_EXCLUDED) return null
        if (finding.category == ContextCategory.CUSTOM) return rules().filter(finding.rule?.target?.custom)?.icon ?: fallback
        val filter = finding.category.filter()?.takeIf {
            finding.confidence == ContextConfidence.HIGH || finding.confidence == ContextConfidence.MEDIUM
        }
        return filter?.icon ?: fallback
    }

    @Synchronized fun contextDiagnostics(includeInput: Boolean = false): List<ContextDiagnostic> {
        if (!running()) return emptyList()
        val ledger = contexts ?: return emptyList()
        val now = elapsedMs()
        val visible = presentation.state(now)
        return ledger.observations(now).mapNotNull { observation ->
            val policy = policies[observation.source]?.takeIf { it.transmit && it.level != ContentLevel.DISABLED } ?: return@mapNotNull null
            val id = observation.occurrence
            val display = when {
                observation.finding.reason == ContextReason.REMOVED -> ContextPresentation.REMOVED
                visible.pin == id || id in visible.pages -> ContextPresentation.PINNED
                visible.primary == id -> ContextPresentation.PRIMARY
                visible.bubble?.notice == id && visible.bubble.remainingMs > 0 -> ContextPresentation.BUBBLE
                policy.priority == NoticePriority.SILENT -> ContextPresentation.SILENT
                presentation.isQueued(id, now) -> ContextPresentation.QUEUED
                else -> ContextPresentation.AVAILABLE
            }
            val frame = latest[id.alias]?.takeIf { it.occurrence == id && it.sequence == observation.revision }
            val input = if (includeInput) frame?.let {
                val content = it.content
                ContextInputStatus(it.wireVersion, content.level, content.category,
                    content.fields.filterKeys(content.level::permits).mapValues { field -> field.value.access },
                    content.advanced.texts.map { text -> text.origin }.toSet(), content.advanced.status,
                    it.callbackMs, it.receivedMs, it.classifiedMs)
            } else null
            ContextDiagnostic(observation, display, policy.priority, frame?.let { ledger.presentation(it, now) }, input, policy.contextFilters)
        }
    }
    private val representativeOrder = compareBy<ContentFrame> { it.groupSummary }.thenBy { it.occurrence.created }
    private val latestPhaseOrder = compareBy<ContentFrame> { it.groupSummary }
        .thenByDescending { lastPosted[it.alias] ?: 0 }
        .thenByDescending { it.sequence }
    private val activityModes = setOf(ContextCategory.WORKOUT, ContextCategory.WORKOUT_REST,
        ContextCategory.NAVIGATION, ContextCategory.PUBLIC_TRANSPORT, ContextCategory.TIMER)
    private val pageOrder = compareBy<ContentFrame> {
        when (this.policies.getValue(it.content.source).priority) {
            NoticePriority.HIGH -> 0
            NoticePriority.NORMAL -> 1
            NoticePriority.SILENT -> 2
        }
    }.then(representativeOrder)

    private fun advancePresentation(now: Long) {
        val eligible = latest.values.filter { frame ->
            val policy = policies[frame.content.source]
            frame.kind != "removed" && policy?.transmit == true && policy.level == frame.content.level
        }
        val mode = mainMode
        if (mode == null) {
            if (presentation.advance(now, eligible.minWithOrNull(representativeOrder)?.occurrence)) wireSequence++
            return
        }
        val pages = eligible.filter {
            policies[it.content.source]?.pinned == true && contexts?.expiredRestAlert(it, now) != true
        }
            .groupBy { it.content.source }.values
            .sortedWith(compareBy(pageOrder) { it.minWith(representativeOrder) })
            .map { it.minWith(latestPhaseOrder).occurrence }
        presentation.advancePages(now, pages, mode)
    }

    @Synchronized fun presentation(): PresentationState {
        val now = elapsedMs()
        if (running()) advancePresentation(now)
        return presentation.state(now)
    }
    internal fun traceElapsedMs() = (elapsedMs() - started).coerceAtLeast(0)
    @Synchronized fun restRefreshAt(source: String, key: String, now: Long): Pair<NoticeOccurrence, Long>? {
        val alias = identities[digest(source, key)] ?: return null
        val frame = latest[alias]?.takeIf { alias in active } ?: return null
        return contexts?.restRefreshAt(frame, now)?.let { frame.occurrence to it }
    }
    @Synchronized fun setBubbleDuration(seconds: Int) { presentation.seconds = seconds }
    @Synchronized fun offerBubble(ticket: Long) =
        if (running()) presentation.offerBubble(ticket, elapsedMs()) else null
    @Synchronized fun setMainMode(mode: MainDisplayMode) {
        if (mainMode == mode) return
        mainMode = mode
        advancePresentation(elapsedMs())
        wireSequence++
    }
    @Synchronized fun setPin(notice: NoticeOccurrence, fixed: Boolean): Boolean {
        if (!habitual || mainMode != null || !running()) return false
        val state = presentation()
        val frame = latest[notice.alias]?.takeIf { it.occurrence == notice && it.kind != "removed" } ?: return false
        if (policies[frame.content.source]?.transmit != true || !fixed && state.pin != notice) return false
        if (presentation.pin(notice.takeIf { fixed }, elapsedMs())) wireSequence++
        return true
    }

    @Synchronized fun toggleSourcePin(source: String): SourcePinResult {
        if (!habitual || policies[source]?.transmit != true) return SourcePinResult.UNAVAILABLE
        val candidates = transmittable().filter { it.kind != "removed" && it.content.source == source }
        val pin = presentation().pin
        val pinnedHere = pin?.takeIf { pinned -> candidates.any { it.occurrence == pinned } }
        val target = pinnedHere ?: when (candidates.size) {
            0 -> return SourcePinResult.NO_ACTIVE_NOTICE
            1 -> candidates.single().occurrence
            else -> return SourcePinResult.CHOOSE_NOTICE
        }
        return if (setPin(target, pinnedHere == null)) SourcePinResult.CHANGED else SourcePinResult.UNAVAILABLE
    }
    @Synchronized fun transmittable(): List<ContentFrame> = if (!running()) emptyList() else latest.values
        .filter { policies[it.content.source]?.let { p -> p.transmit && p.level == it.content.level && p.level != ContentLevel.DISABLED } == true }
        .sortedBy { it.wireVersion }
    @Synchronized fun updateAdvancedReading(source: String, policy: AppContentPolicy) {
        val previous = policies.getValue(source)
        require(habitual && previous.level == ContentLevel.ALL_STANDARD_CONTENT &&
            policy == previous.copy(advanced = !previous.advanced))
        updatePolicy(source, policy)
    }
    /** A rule or custom filter changed: reclassify the current notices (like a recognition-only policy change). */
    @Synchronized fun rulesChanged() {
        if (!running()) return
        val now = elapsedMs()
        val affected = latest.values.filter { frame ->
            frame.kind != "removed" && policies[frame.content.source]?.let { it.level >= ContentLevel.TITLE_AND_TEXT } == true
        }
        affected.forEach { frame ->
            val policy = policies.getValue(frame.content.source)
            contexts?.reclassify(frame, now, (now - started - frame.receivedMs).coerceAtLeast(0), policy.advanced, policy.contextFilters)
        }
        if (affected.isNotEmpty()) wireSequence++
    }
    @Synchronized fun updatePolicy(source: String, policy: AppContentPolicy?) {
        require(habitual && validContentPackage(source) &&
            (policy == null || policy.transmit && policy.level != ContentLevel.DISABLED &&
                (source in policies || policies.size < MAX_APPS)))
        val previous = policies[source]
        if (previous == policy) return
        if (policy?.differsOnlyInRecognition(previous) == true) {
            policies[source] = policy
            if (policy.level != ContentLevel.DISABLED) {
                val now = elapsedMs()
                val affected = latest.values.filter { it.kind != "removed" && it.content.source == source }
                if (policy.level >= ContentLevel.TITLE_AND_TEXT) affected.forEach { frame ->
                    contexts?.reclassify(frame, now, (now - started - frame.receivedMs).coerceAtLeast(0), policy.advanced, policy.contextFilters)
                }
                if (affected.isNotEmpty()) wireSequence++
            }
            return
        }
        if (policy?.differsOnlyInPresentation(previous) == true) {
            policies[source] = policy
            val priorityChanged = presentation.updatePriority(source, policy.priority)
            if (previous?.pinned != policy.pinned && policy.pinned) presentation.removeBubbles(source)
            advancePresentation(elapsedMs())
            if (mainMode != null || priorityChanged) wireSequence++
            return
        }
        if (policy == null) {
            policies.remove(source)
            appAliases.remove(source)
        } else {
            policies[source] = policy
            appAliases.getOrPut(source) { (1..MAX_APPS).map { "app-$it" }.first { it !in appAliases.values } }
        }
        val invalidated = identitySources.filterValues { it == source }.keys
        val hadProjection = invalidated.any { it in latest }
        for (alias in invalidated) {
            latest.remove(alias)?.let { presentation.remove(it.occurrence) }; active.remove(alias); lastPosted.remove(alias)
            fingerprints.remove(alias); fullHashes.remove(alias); redactions.remove(alias); previousSeconds.remove(alias)
            timing.forget(alias)
            contexts?.forget(alias)
        }
        history.removeAll { it.alias in invalidated }
        if (policy == null) {
            identities.entries.removeAll { it.value in invalidated }
            identitySources.keys.removeAll(invalidated)
        }
        val removedChannels = channelSources.filterValues { it == source }.keys
        channels.keys.removeAll(removedChannels); channelSources.keys.removeAll(removedChannels)
        if (hadProjection) {
            advancePresentation(elapsedMs())
            wireSequence++
        }
    }
    @Synchronized fun receive(
        sourcePackage: String, removed: Boolean, accessStillAllowed: Boolean,
        key: () -> String, read: () -> ContentInput, postedAt: () -> Long = { 0 },
        reconstructed: Boolean = false, groupSummary: Boolean = false, groupKey: String? = null,
        readContextSignals: () -> ContextSignals = { ContextSignals() },
        labelOwner: AppLabelOwner? = null,
        callbackElapsedMs: Long? = null,
        includeStageTiming: Boolean = false,
    ) {
        if (!accessStillAllowed) { close("ACCESS_LOST"); return }
        val policy = policies[sourcePackage] ?: return
        // Gate before key, ranking, notification, Bundle and all reader callbacks.
        if (!running() || policy.level == ContentLevel.DISABLED) return
        if (++callbacks > if (habitual) 2_000_000_000L else MAX_EVENTS.toLong()) { close("LIMIT_REACHED"); return }
        val identity = try { digest(sourcePackage, key()) } catch (_: RuntimeException) { close("READ_FAILED"); return }
        val known = identities[identity]
        if (removed && (known == null || known !in active)) { ignoredDuplicates++; return }
        if (known == null && identities.size >= MAX_IDENTITIES) {
            if (!habitual) { close("LIMIT_REACHED"); return }
            val display = presentation()
            // D18 Q5 (19E.4): the bubble the user is reading is protected like the pages and the main card, so a full table
            // never evicts it while it is on the glasses; the oldest other notification makes room instead.
            val protected = display.pages + listOfNotNull(display.primary, display.bubble?.notice)
            val preferred = latest.values.filter { it.occurrence !in protected }
            val retired = identities.values.firstOrNull { it !in active }
                ?: preferred.minByOrNull { it.receivedMs }?.alias
                // Everything else protected: as before, a group summary of the same app may make room, but never the bubble.
                ?: latest.values.firstOrNull { it.occurrence != display.bubble?.notice && it.content.source == sourcePackage && it.groupSummary && !groupSummary }?.alias
            if (retired == null) { displaced++; return }
            val projected = latest[retired]?.content?.source?.let { policies[it]?.transmit } == true
            if (projected) { wireSequence++; if (retired in active) displaced++ }
            identities.entries.removeAll { it.value == retired }; identitySources.remove(retired); active.remove(retired)
            latest.remove(retired)?.let { presentation.remove(it.occurrence) }
            lastPosted.remove(retired); fingerprints.remove(retired); fullHashes.remove(retired)
            redactions.remove(retired); previousSeconds.remove(retired); history.removeAll { it.alias == retired }
            contexts?.forget(retired)
            // Reusing a display slot must never carry timer inference from another notification.
            timing.clear()
        }
        val alias = known ?: (1..MAX_IDENTITIES).map { "n-%03d".format(Locale.ROOT, it) }.first { it !in identities.values }.also {
            identities[identity] = it
            identitySources[it] = sourcePackage
        }
        val posted = try { postedAt().coerceAtLeast(0) } catch (_: RuntimeException) { 0 }
        val prior = lastPosted[alias] ?: 0
        if (posted > 0 && prior > 0 && (posted < prior || (!removed && alias !in active && known != null && posted == prior))) { ignoredOlder++; return }
        val received = elapsedMs(); val wall = wallMs()
        val callbackAge = callbackElapsedMs?.let { (received - it).coerceAtLeast(0) } ?: 0
        val replayedAgeMs = if (posted > 0 && (reconstructed || callbackElapsedMs != null))
            maxOf(callbackAge, wall - posted) else callbackAge
        var channelAlias: String? = null
        var contextSignals = ContextSignals()
        val content = try {
            if (removed) ExtractedContent(sourcePackage, policy.level,
                ContentField.entries.associateWith { ContentValue(if (policy.level.permits(it)) FieldAccess.NOT_READ_REMOVAL else FieldAccess.NOT_AUTHORIZED) }, ContentTimes(), null)
            else {
                val input = read()
                if (policy.level == ContentLevel.ALL_STANDARD_CONTENT) input.channel()?.takeIf { it.length <= 256 }?.let { channel ->
                    val hash = digest(sourcePackage, channel)
                    channelAlias = channels[hash] ?: (1..MAX_IDENTITIES).asSequence()
                        .map { "c-%03d".format(Locale.ROOT, it) }.firstOrNull { it !in channels.values }?.also {
                            channels[hash] = it
                            channelSources[hash] = sourcePackage
                        }
                }
                val redacted = redactions[alias].orEmpty()
                if (contexts != null && policy.level == ContentLevel.ALL_STANDARD_CONTENT && redacted.isEmpty()) {
                    contextSignals = try { readContextSignals() } catch (_: RuntimeException) { ContextSignals() }
                }
                extractor.extract(sourcePackage, policy.level, input, redacted, policy.advanced)
            }
        } catch (_: RuntimeException) { close("READ_FAILED"); return }
        val group = groupKey?.takeIf { habitual && it.length in 1..1024 }?.let { digest(sourcePackage, it) }
        val hashes = content.fields.mapValues { (_, v) -> digest(v.access.name, v.truncated.toString(), *v.values.toTypedArray()) }
        val fullHash = digest(hashes.values.joinToString(), content.times.toString(), content.category.orEmpty(), content.metadata.toString(), channelAlias.orEmpty(),
            group.orEmpty(), groupSummary.toString(), contextSignals.toString(),
            *content.advanced.texts.flatMap { listOf(it.origin.name, it.role.name, it.text) }.toTypedArray())
        if (!removed && alias in active && posted == prior && fullHashes[alias] == fullHash) {
            ignoredDuplicates++
            return
        }
        lastPosted[alias] = maxOf(prior, posted)
        fullHashes[alias] = fullHash
        val changes = hashes.keys.filter { hashes[it] != fingerprints[alias]?.get(it) }.toSet()
        fingerprints[alias] = hashes
        val kind = if (removed) "removed" else if (alias in active) "updated" else "created"
        if (removed) active.remove(alias) else active.add(alias)
        val timer = timing.receive(alias, ++sequence, kind, received, wall,
            content.times.referenceWallMs, content.times.chronometer, content.times.countdown,
            content.times.flags, content.times.timeoutMs, changes.isNotEmpty(), false)
        val interpreted = if (removed) ContentInterpretation(ContentState.UNKNOWN, "NOTIFICATION_REMOVED_NOT_CAUSE_PROOF", "NONE")
            else if (policy.level == ContentLevel.NOTICE_ONLY) ContentInterpretation(ContentState.UNKNOWN, "NOTICE_ONLY", "NONE")
            else interpreter.interpret(content, timer, previousSeconds[alias])
        previousSeconds[alias] = interpreted.data.reportedSeconds?.value
        if (habitual) history.clear() else if (history.size == MAX_FRAMES) history.removeFirst()
        val occurrence = if (kind == "created") NoticeOccurrence(alias, sequence)
            else latest[alias]?.occurrence ?: NoticeOccurrence(alias, sequence)
        if (removed) contexts?.remove(occurrence, sequence, received)
        else contexts?.observe(occurrence, sequence, received, content, policy.advanced, contextSignals, timer,
            replayedAgeMs = replayedAgeMs, filters = policy.contextFilters)
        val frame = ContentFrame(alias, sequence, kind, (received - started).coerceAtLeast(0), changes, content, timer, interpreted,
            appAliases.getValue(sourcePackage), channelAlias, if (policy.transmit) ++wireSequence else 0,
            if (policy.level == ContentLevel.ALL_STANDARD_CONTENT && posted > 0) (wall - posted).takeIf { it in -86_400_000..86_400_000 } else null,
            occurrence, group, groupSummary, labelOwner.takeIf { habitual && !removed },
            callbackElapsedMs?.takeIf { includeStageTiming }?.let { (it - started).coerceAtLeast(0) },
            if (includeStageTiming) traceElapsedMs() else null)
        val previous = latest[alias]
        history.addLast(frame); latest[alias] = frame
        if (habitual && policy.transmit) {
            if (removed) presentation.remove(occurrence)
            advancePresentation(received)
            val summaryWithChild = groupSummary && (group == null || latest.values.any {
                it.group == group && !it.groupSummary && it.kind != "removed"
            })
            val category = contexts?.finding(frame, received)?.category
            val messaging = category == ContextCategory.MESSAGE || ContextFilter.MESSAGES in policy.contextFilters
            // MessagingStyle can reuse the same Android key for every new message in a conversation.
            fun messageText(item: ContentFrame?) = item?.content?.advanced?.texts?.firstOrNull {
                it.origin == TextOrigin.MESSAGING_LATEST
            }?.text ?: item?.content?.fields?.get(ContentField.TEXT)?.values?.firstOrNull()
            val messageUpdated = kind == "updated" && messaging && messageText(frame)?.let {
                it.isNotBlank() && it != messageText(previous)
            } == true
            val opensBubble = !reconstructed && !summaryWithChild && (kind == "created" || messageUpdated)
            val supersededMessage = opensBubble && messaging && !groupSummary && latest.values.any {
                it !== frame && it.content.source == sourcePackage && it.kind != "removed" && !it.groupSummary &&
                    latestPhaseOrder.compare(it, frame) < 0
            }
            if (opensBubble && !supersededMessage) {
                presentation.created(occurrence, sourcePackage, received, group, groupSummary, policy.priority,
                    sourcePinned = mainMode != null && policy.pinned) { old ->
                    val priorFrame = latest[old.alias]
                    if (mainMode == null || priorFrame?.occurrence != old || latestPhaseOrder.compare(frame, priorFrame) >= 0) false
                    else {
                        messaging ||
                            category in activityModes && group != null && group == priorFrame.group &&
                            contexts?.finding(priorFrame, received)?.category in activityModes ||
                            category !in activityModes && contexts?.finding(priorFrame, received)?.category !in activityModes
                    }
                }
            }
        }
    }
    @Synchronized fun markRedacted(alias: String, field: ContentField) {
        if (!running() || field in redactions[alias].orEmpty() || history.none { it.alias == alias && it.content.level.permits(field) }) return
        redactions[alias] = redactions[alias].orEmpty() + field
        contexts?.forget(alias)
        fun rewrite(frame: ContentFrame) = if (frame.alias != alias) frame else frame.copy(
            content = frame.content.copy(fields = frame.content.fields + (field to ContentValue(FieldAccess.REDACTED_BY_USER)), advanced = com.glancenative.advanced.AdvancedText()),
            interpretation = ContentInterpretation(ContentState.UNKNOWN, "MANUAL_REDACTION_ANNOTATION", "NONE"))
        val rewritten = history.map(::rewrite); history.clear(); history.addAll(rewritten)
        latest[alias]?.let { latest[alias] = rewrite(it) }
        fingerprints.remove(alias); fullHashes.remove(alias); previousSeconds.remove(alias)
        if (latest[alias]?.let { policies[it.content.source]?.transmit } == true) wireSequence++
    }
    @Synchronized fun close(reason: String = "STOPPED") {
        open = false; ending = reason
        history.clear(); latest.clear(); identities.clear(); identitySources.clear(); channels.clear(); channelSources.clear(); active.clear(); lastPosted.clear()
        fingerprints.clear(); fullHashes.clear(); redactions.clear(); previousSeconds.clear(); timing.clear(); salt.fill(0)
        contexts?.clear()
        presentation.pin(null, 0)
        presentation.advance(0, null)
        mainMode?.let { presentation.advancePages(0, emptyList(), it) }
    }
}
