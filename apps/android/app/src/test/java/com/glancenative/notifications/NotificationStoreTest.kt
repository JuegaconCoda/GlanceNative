// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative.notifications

import org.junit.Assert.*
import org.junit.Test

class NotificationStoreTest {
    private val metadata = NotificationMetadata("com.example.synthetic", 4, false, 2020, "sin categoría", 900, false)

    @Test fun recordingIsOptInAndPausePurgesMemory() {
        val store = NotificationStore { 1_000 }
        store.receive(EventKind.POSTED, metadata)
        assertTrue(store.state.value.events.isEmpty())
        store.setConnected(true)
        store.setRecording(true)
        store.receive(EventKind.POSTED, metadata)
        assertEquals(1, store.state.value.events.size)
        store.setRecording(false)
        assertTrue(store.state.value.events.isEmpty())
    }

    @Test fun allowlistAndPriorityRejectUnknownRankingAndOngoingEvents() {
        val filter = LocalFilter(highPriorityOnly = true, allowedPackages = setOf(metadata.packageName))
        assertTrue(filter.accepts(metadata))
        assertFalse(filter.accepts(metadata.copy(packageName = "com.other")))
        assertFalse(filter.accepts(metadata.copy(importance = null)))
        assertFalse(filter.accepts(metadata.copy(importance = 3)))
        assertFalse(filter.accepts(metadata.copy(ongoing = true)))
    }

    @Test fun retentionIsBoundedAndExpiresWithoutNewNotifications() {
        var now = 0L
        val store = NotificationStore { now }
        store.setConnected(true)
        store.setRecording(true)
        repeat(100) { store.receive(EventKind.POSTED, metadata) }
        assertEquals(50, store.state.value.events.size)
        now = NotificationStore.RETENTION_MS
        store.prune()
        assertTrue(store.state.value.events.isEmpty())
    }

    @Test fun disconnectAndFilterChangesPurgePreviouslyVisibleMetadata() {
        val store = NotificationStore { 0 }
        store.setConnected(true)
        store.setRecording(true)
        store.receive(EventKind.REMOVED, metadata)
        store.setFilter(LocalFilter(allowedPackages = setOf("com.other")))
        assertTrue(store.state.value.events.isEmpty())
        store.setFilter(LocalFilter())
        store.receive(EventKind.POSTED, metadata)
        store.setConnected(false)
        assertFalse(store.state.value.recording)
        assertTrue(store.state.value.events.isEmpty())
    }

    @Test fun cannotObserveBeforeConnectionOrAfterRevocation() {
        val store = NotificationStore { 0 }
        store.setRecording(true)
        assertFalse(store.state.value.recording)
        store.setConnected(true)
        store.setRecording(true)
        store.receive(EventKind.POSTED, metadata)
        store.setConnected(false)
        store.setRecording(true)
        store.receive(EventKind.POSTED, metadata)
        assertFalse(store.state.value.recording)
        assertTrue(store.state.value.events.isEmpty())
    }

    @Test fun repeatedPostedCallbackAndRemovalKeepSameTechnicalIdWithoutInventingUpdateIdentity() {
        var time = 1_000L
        val store = NotificationStore { time++ }
        store.setConnected(true)
        store.setRecording(true)
        store.receive(EventKind.POSTED, metadata)
        store.receive(EventKind.POSTED, metadata.copy(postedAt = 950, standardChronometer = true))
        store.receive(EventKind.REMOVED, metadata.copy(postedAt = 950))
        val events = store.state.value.events
        assertEquals(listOf(EventKind.REMOVED, EventKind.POSTED, EventKind.POSTED), events.map { it.kind })
        assertEquals(listOf(2020, 2020, 2020), events.map { it.metadata.notificationId })
        assertTrue(events[1].metadata.standardChronometer == true)
        assertEquals(950L, events[1].metadata.postedAt)
        assertEquals(3, events.map { it.sequence }.distinct().size)
    }

    @Test fun customCategoryCannotRetainPrivateAppSuppliedText() {
        assertEquals("otra", technicalCategory("private message pretending to be a category"))
        assertEquals("sin categoría", technicalCategory(null))
        assertEquals("stopwatch", technicalCategory("stopwatch"))
        assertEquals("msg", technicalCategory("msg"))
    }
}
