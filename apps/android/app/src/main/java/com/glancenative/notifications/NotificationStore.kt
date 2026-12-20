// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative.notifications

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class EventKind { POSTED, REMOVED }

// Technical projection only. Never retain titles, text, Bundles, keys, tags or actions.
data class NotificationMetadata(
    val packageName: String,
    val importance: Int?,
    val ongoing: Boolean,
    val notificationId: Int,
    val category: String,
    val postedAt: Long,
    val standardChronometer: Boolean?,
)

/** Categories are app-supplied strings: never retain an arbitrary custom value. */
fun technicalCategory(raw: String?): String = when (raw) {
    null -> "sin categoría"
    "call", "navigation", "msg", "email", "event", "promo", "alarm", "progress",
    "social", "err", "transport", "sys", "service", "recommendation", "status",
    "reminder", "car_emergency", "car_warning", "car_information", "workout",
    "location_sharing", "stopwatch", "missed_call", "voicemail" -> raw
    else -> "otra"
}

data class PreviewEvent(
    val sequence: Long,
    val receivedAt: Long,
    val kind: EventKind,
    val metadata: NotificationMetadata,
)

data class LocalFilter(
    val highPriorityOnly: Boolean = false,
    val hideOngoing: Boolean = true,
    val allowedPackages: Set<String> = emptySet(),
) {
    fun accepts(metadata: NotificationMetadata): Boolean =
        (!hideOngoing || !metadata.ongoing) &&
            (allowedPackages.isEmpty() || metadata.packageName in allowedPackages) &&
            (!highPriorityOnly || (metadata.importance ?: -1) >= 4)
}

data class NotificationState(
    val connected: Boolean = false,
    val recording: Boolean = false,
    val filter: LocalFilter = LocalFilter(),
    val events: List<PreviewEvent> = emptyList(),
)

/** Process memory only. Settings and events intentionally disappear on process death. */
class NotificationStore(private val now: () -> Long = System::currentTimeMillis) {
    private val mutable = MutableStateFlow(NotificationState())
    val state = mutable.asStateFlow()
    private var sequence = 0L

    fun setConnected(connected: Boolean) {
        mutable.update { it.copy(connected = connected, recording = if (connected) it.recording else false, events = if (connected) it.events else emptyList()) }
    }

    fun setRecording(recording: Boolean) {
        mutable.update { it.copy(recording = recording && it.connected, events = emptyList()) }
    }

    fun setFilter(filter: LocalFilter) {
        // A stricter filter must also remove previously visible metadata.
        mutable.update { it.copy(filter = filter, events = emptyList()) }
    }

    fun clear() { mutable.update { it.copy(events = emptyList()) } }

    fun prune() {
        val cutoff = now() - RETENTION_MS
        mutable.update { it.copy(events = it.events.filter { event -> event.receivedAt > cutoff }) }
    }

    @Synchronized
    fun receive(kind: EventKind, metadata: NotificationMetadata) {
        val receivedAt = now()
        val next = ++sequence
        mutable.update { current ->
            if (!current.recording || !current.filter.accepts(metadata)) current
            else current.copy(events = (listOf(PreviewEvent(next, receivedAt, kind, metadata)) +
                current.events.filter { it.receivedAt > receivedAt - RETENTION_MS }).take(MAX_EVENTS))
        }
    }

    companion object {
        const val MAX_EVENTS = 50
        const val RETENTION_MS = 5 * 60 * 1_000L
    }
}

object NotificationSession {
    val store = NotificationStore()
}
