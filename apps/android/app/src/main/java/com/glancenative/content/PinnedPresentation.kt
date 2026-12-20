// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative.content

/** Identifies an occurrence even if the notification later reuses a display slot. */
internal data class NoticeOccurrence(val alias: String, val created: Long)
internal enum class NoticePriority { NORMAL, HIGH, SILENT }
internal enum class MainDisplayMode { PINNED_ONLY, AUTOMATIC }
internal data class NoticeBubble(val notice: NoticeOccurrence, val ticket: Long, val remainingMs: Long)
internal data class PresentationState(
    val pin: NoticeOccurrence?, val primary: NoticeOccurrence?,
    val bubble: NoticeBubble?, val queued: Int, val arrival: Long,
    val pages: List<NoticeOccurrence> = emptyList(),
    val mode: MainDisplayMode? = null,
)

/** Keeps only session-local identities and deadlines. Owned by the content session monitor. */
internal class PinnedPresentation {
    companion object {
        val durations = listOf(3, 5, 8)
        const val DEFAULT_SECONDS = 5
        const val PIN_TTL_MS = 30 * 60_000L
        private const val QUEUE_TTL_MS = 20_000L
        private const val MAX_QUEUED = 4
        private const val MAX_PRIORITY_BURST = 2
    }
    private data class Entry(val notice: NoticeOccurrence, val source: String, val ticket: Long, val expires: Long,
        val group: String?, val summary: Boolean, val priority: NoticePriority)
    private var pin: NoticeOccurrence? = null
    private var primary: NoticeOccurrence? = null
    private var pages = emptyList<NoticeOccurrence>()
    private var mode: MainDisplayMode? = null
    private var pinUntil = 0L
    private var arrival = 0L
    private var bubble: Entry? = null
    private var bubbleUntil: Long? = null
    private val queue = mutableListOf<Entry>()
    private val lastSource = mutableMapOf<NoticePriority, String>()
    private var priorityBurst = 0
    var seconds = DEFAULT_SECONDS
        set(value) { require(value in durations); field = value }

    fun pin(notice: NoticeOccurrence?, now: Long): Boolean {
        if (pin == notice) return false
        pin = notice
        pinUntil = now + PIN_TTL_MS
        bubble = null
        queue.clear()
        lastSource.clear()
        priorityBurst = 0
        return true
    }

    fun remove(notice: NoticeOccurrence): Boolean {
        val removedPin = notice == pin
        if (removedPin) { pin = null; pinUntil = 0 }
        if (bubble?.notice == notice) bubble = null
        queue.removeAll { it.notice == notice }
        return removedPin
    }

    fun created(notice: NoticeOccurrence, source: String, now: Long, group: String?, summary: Boolean,
        priority: NoticePriority, sourcePinned: Boolean = false, replacesPhase: (NoticeOccurrence) -> Boolean = { false }) {
        if (priority == NoticePriority.SILENT || sourcePinned || notice == primary ||
            primary == null && mode == null) return
        val shown = bubble
        if (shown?.notice == notice) return
        if (!summary && shown != null && shown.source == source) {
            // Preserve the current turn and deadline when its notification is superseded.
            if (group != null && shown.group == group && shown.summary || replacesPhase(shown.notice)) {
                bubble = shown.copy(notice = notice, group = group, summary = false)
                queue.removeAll { it.source == source }
                return
            }
        }
        val pending = queue.indexOfFirst { it.source == source }
        if (pending >= 0) {
            val old = queue[pending]
            if (!summary && (group != null && old.group == group && old.summary || replacesPhase(old.notice))) {
                queue[pending] = old.copy(notice = notice, group = group, summary = false)
            }
            return
        }
        if (queue.size >= MAX_QUEUED) {
            // Protect the oldest normal entry so a priority burst cannot crowd out its turn.
            if (priority != NoticePriority.HIGH || queue.count { it.priority == NoticePriority.NORMAL } < 2) return
            queue.removeAt(queue.indexOfLast { it.priority == NoticePriority.NORMAL })
        }
        queue.add(Entry(notice, source, ++arrival, now + QUEUE_TTL_MS, group, summary, priority))
        advanceBubble(now)
    }

    fun updatePriority(source: String, priority: NoticePriority): Boolean {
        val pending = queue.indexOfFirst { it.source == source }
        if (pending < 0 || queue[pending].priority == priority) return false
        if (priority == NoticePriority.SILENT) queue.removeAt(pending)
        else queue[pending] = queue[pending].copy(priority = priority)
        return true
    }

    fun removeBubbles(source: String) {
        if (bubble?.source == source) bubble = null
        queue.removeAll { it.source == source }
    }

    fun advancePages(now: Long, pinnedPages: List<NoticeOccurrence>, displayMode: MainDisplayMode) {
        pages = pinnedPages
        mode = displayMode
        pin = pages.firstOrNull()
        primary = pin
        if (bubble?.notice?.let { it in pages } == true) bubble = null
        queue.removeAll { it.notice in pages }
        advanceBubble(now)
    }

    fun advance(now: Long, automatic: NoticeOccurrence?): Boolean {
        val expired = pin != null && now >= pinUntil && pin(null, now)
        primary = pin ?: automatic
        if (primary == null) {
            bubble = null
            queue.clear()
            lastSource.clear()
            priorityBurst = 0
        } else {
            if (bubble?.notice == primary) bubble = null
            queue.removeAll { it.notice == primary }
            advanceBubble(now)
        }
        return expired
    }

    private fun advanceBubble(now: Long) {
        if (bubble?.let { now >= (bubbleUntil ?: it.expires) } == true) bubble = null
        queue.removeAll { now >= it.expires }
        val normal = queue.firstOrNull { it.priority == NoticePriority.NORMAL }
        if (normal == null) priorityBurst = 0
        if (bubble == null && queue.isNotEmpty()) {
            val visibleMs = seconds * 1000L
            val canWait = normal == null || priorityBurst < MAX_PRIORITY_BURST && now + visibleMs < normal.expires
            val priority = if (canWait && queue.any { it.priority == NoticePriority.HIGH }) {
                NoticePriority.HIGH
            } else NoticePriority.NORMAL
            val next = queue.indexOfFirst { it.priority == priority && it.source != lastSource[priority] }
                .takeIf { it >= 0 } ?: queue.indexOfFirst { it.priority == priority }
            priorityBurst = if (priority == NoticePriority.HIGH && normal != null) priorityBurst + 1 else 0
            bubble = queue.removeAt(next).also { lastSource[priority] = it.source }
            // A notice posted between polls keeps its full display time until first included in a response.
            bubbleUntil = if (mode == null) now + visibleMs else null
        }
    }

    fun offerBubble(ticket: Long, now: Long): NoticeBubble? {
        val entry = bubble?.takeIf { it.ticket == ticket } ?: return null
        if (now >= (bubbleUntil ?: entry.expires)) return null
        val deadline = bubbleUntil ?: (now + seconds * 1000L).also { bubbleUntil = it }
        return NoticeBubble(entry.notice, entry.ticket, deadline - now)
    }

    fun state(now: Long) = PresentationState(pin, primary, bubble?.let {
        NoticeBubble(it.notice, it.ticket, (bubbleUntil?.minus(now) ?: seconds * 1000L).coerceAtLeast(0))
    },
        queue.size, arrival, pages, mode)

    fun isQueued(notice: NoticeOccurrence, now: Long) = queue.any { it.notice == notice && it.expires > now }
}
