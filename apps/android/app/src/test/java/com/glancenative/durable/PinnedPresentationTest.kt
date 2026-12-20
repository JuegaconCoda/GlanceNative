// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative.durable

import com.glancenative.content.*
import org.junit.Assert.*
import org.junit.Test

class PinnedPresentationTest {
    private val sources = (1..6).map { "org.example.source$it" }
    private var now = 100L
    private var post = 0L
    private val session = LocalContentSession(sources.associateWith { AppContentPolicy(ContentLevel.ALL_STANDARD_CONTENT, true) },
        true, { now }, { now }, habitual = true)
    private val principal = "principal"
    private fun emit(key: String, app: Int = 0, title: String = key, removed: Boolean = false,
        rebuilt: Boolean = false, summary: Boolean = false, posted: Long = ++post, group: String? = null): NoticeOccurrence {
        session.receive(sources[app], removed, true, { key }, { object : ContentInput {
            override fun contains(field: ContentField) = field == ContentField.TITLE
            override fun read(field: ContentField) = title
            override fun times() = ContentTimes()
            override fun category(): String? = null
        } }, { posted }, rebuilt, summary, group)
        return session.transmittable().last().occurrence
    }
    private fun fixed() = emit(principal).also { assertTrue(session.setPin(it, true)) }

    private fun priority(app: Int, value: NoticePriority) {
        session.updatePolicy(sources[app], AppContentPolicy(ContentLevel.ALL_STANDARD_CONTENT, true, priority = value))
    }

    @Test fun `priority reorders pending arrivals without interrupting the visible bubble or replacing the pin`() {
        val pin = fixed()
        val visible = emit("already on screen", app = 1)
        val normal = emit("first in", app = 2)
        val preferred = emit("later arrival", app = 3)
        val revision = session.wireRevision()
        priority(3, NoticePriority.HIGH)
        assertEquals(revision + 1, session.wireRevision())
        assertEquals(visible, session.presentation().bubble?.notice)
        now += 4_999
        assertEquals(1L, session.presentation().bubble?.remainingMs)
        now++
        val high = session.presentation().bubble!!
        assertEquals(preferred, high.notice)
        assertEquals(preferred, emit("later arrival", app = 3, title = "updated"))
        assertEquals(high.ticket, session.presentation().bubble?.ticket)
        now += 5_000
        val next = session.presentation().bubble!!
        assertEquals(normal, next.notice)
        assertTrue(next.ticket < high.ticket)
        emit("first in", app = 2, removed = true)
        assertNull(session.presentation().bubble)
        assertEquals(pin, session.presentation().primary)
        assertEquals(pin, session.presentation().pin)
    }

    @Test fun `silent keeps its card and pin removes pending and does not replay upon reenable`() {
        val pin = fixed()
        val visible = emit("visible", app = 1)
        val silent = emit("pending", app = 2)
        assertEquals(1, session.presentation().queued)
        priority(2, NoticePriority.SILENT)
        priority(1, NoticePriority.SILENT)
        assertEquals(visible, session.presentation().bubble?.notice)
        assertEquals(0, session.presentation().queued)
        assertEquals(pin, session.presentation().pin)
        now += 5_000
        assertNull(session.presentation().bubble)
        assertEquals(silent, emit("pending", app = 2, title = "still active"))
        emit("another silent notice", app = 2)
        assertNull(session.presentation().bubble)
        assertTrue(session.setPin(silent, true))
        priority(2, NoticePriority.NORMAL)
        assertEquals(silent, session.presentation().pin)
        assertNull(session.presentation().bubble)
        session.updatePolicy(sources[2], null)
        assertNull(session.presentation().pin)
        assertTrue(session.transmittable().none { it.content.source == sources[2] })
    }

    @Test fun `full queue retains oldest normal and serves it after two priority turns`() {
        val pin = fixed()
        session.setBubbleDuration(3)
        val visible = emit("visible", app = 1)
        val oldest = emit("oldest normal", app = 2)
        priority(3, NoticePriority.HIGH)
        priority(4, NoticePriority.HIGH)
        priority(1, NoticePriority.HIGH)
        val high1 = emit("high one", app = 3)
        val high2 = emit("high two", app = 4)
        emit("discarded newest normal", app = 5)
        val high3 = emit("high three", app = 1)
        assertEquals(4, session.presentation().queued)
        assertEquals(visible, session.presentation().bubble?.notice)
        for (expected in listOf(high1, high2, oldest, high3)) {
            now += 3_000
            assertEquals(expected, session.presentation().bubble?.notice)
        }
        now += 3_000
        assertNull(session.presentation().bubble)
        assertEquals(pin, session.presentation().primary)
    }

    @Test fun `long bubbles give the oldest normal a turn before it expires`() {
        fixed()
        session.setBubbleDuration(8)
        emit("visible", app = 1)
        val normal = emit("waiting", app = 2)
        priority(3, NoticePriority.HIGH)
        priority(4, NoticePriority.HIGH)
        val first = emit("first priority", app = 3)
        emit("second priority", app = 4)
        now += 8_000
        assertEquals(first, session.presentation().bubble?.notice)
        now += 8_000
        assertEquals(normal, session.presentation().bubble?.notice)
    }

    @Test fun `quick pin targets the current occurrence of the tapped source`() {
        val other = fixed()
        assertEquals(SourcePinResult.NO_ACTIVE_NOTICE, session.toggleSourcePin(sources[1]))
        assertEquals(other, session.presentation().pin)

        val selected = emit("active", app = 1)
        assertEquals(SourcePinResult.CHANGED, session.toggleSourcePin(sources[1]))
        assertEquals(selected, session.presentation().pin)
        assertEquals(selected, emit("active", app = 1, title = "updated"))
        assertEquals(SourcePinResult.CHANGED, session.toggleSourcePin(sources[1]))
        assertNull(session.presentation().pin)

        emit("active", app = 1, removed = true)
        assertEquals(SourcePinResult.NO_ACTIVE_NOTICE, session.toggleSourcePin(sources[1]))
        session.updatePolicy(sources[1], null)
        assertEquals(SourcePinResult.UNAVAILABLE, session.toggleSourcePin(sources[1]))
    }

    @Test fun `quick pin leaves the existing pin in place while choosing among several notices`() {
        val other = fixed()
        val first = emit("first", app = 1)
        val second = emit("second", app = 1)
        assertEquals(SourcePinResult.CHOOSE_NOTICE, session.toggleSourcePin(sources[1]))
        assertEquals(other, session.presentation().pin)
        assertTrue(session.setPin(first, true))
        assertEquals(SourcePinResult.CHANGED, session.toggleSourcePin(sources[1]))
        assertNull(session.presentation().pin)
        emit("first", app = 1, removed = true)
        assertEquals(SourcePinResult.CHANGED, session.toggleSourcePin(sources[1]))
        assertEquals(second, session.presentation().pin)
    }

    @Test fun `revocation clears only the source from the pin queue and every wire format`() {
        val pin = fixed()
        val transient = emit("permitted alert", 1)
        emit("private queued", 0)
        val before = session.wireRevision()
        session.updatePolicy(sources[0], null)
        assertTrue(session.running())
        assertEquals(before + 1, session.wireRevision())
        assertNull(session.presentation().pin)
        assertEquals(transient, session.presentation().primary)
        assertEquals(0, session.presentation().queued)
        assertFalse(session.setPin(pin, true))
        for (version in 1..3) {
            val body = projectDurableSnapshot(session, "a".repeat(32), before, false, version)!!.body
            assertFalse(body.contains("private queued"))
            assertFalse(body.contains(sources[0]))
            assertTrue(body.contains("permitted alert"))
        }
        session.updatePolicy(sources[1], null)
        assertTrue(session.running())
        assertTrue(session.transmittable().isEmpty())
        assertTrue(projectDurableSnapshot(session, "a".repeat(32), before, false, 3)!!.body.contains("\"cards\":[]"))
    }

    @Test fun `adding a source preserves active occurrences and an exact choice can move the pin`() {
        val oldPin = fixed()
        val other = "org.example.newsource"
        val previous = session.transmittable().single()
        session.updatePolicy(other, AppContentPolicy(ContentLevel.NOTICE_ONLY, true))
        assertEquals(previous, session.transmittable().single())
        assertEquals(oldPin, session.presentation().pin)
        session.receive(other, false, true, { "other" }, { object : ContentInput {
            override fun contains(field: ContentField) = error("L1 must not inspect fields")
            override fun read(field: ContentField) = error("L1 must not read fields")
            override fun times() = error("L1 must not inspect times")
            override fun category(): String? = error("L1 must not inspect category")
        } })
        val selected = emit("second notice")
        assertTrue(session.setPin(selected, true))
        assertEquals(selected, session.presentation().pin)
        assertFalse(session.setPin(oldPin, false))
        assertEquals(selected, emit("second notice", title = "updated"))
        emit("second notice", removed = true)
        assertNull(session.presentation().pin)
    }

    @Test fun `an unpinned workout survives a message timeout and a burst of messages`() {
        val workout = emit("workout")
        val message = emit("message", 1)
        assertNull(session.presentation().pin)
        assertEquals(workout, session.presentation().primary)
        assertEquals(message, session.presentation().bubble?.notice)
        now += 5000
        assertNull(session.presentation().bubble)
        assertEquals(workout, session.presentation().primary)
        assertTrue(session.transmittable().any { it.occurrence == message && it.kind != "removed" })
        repeat(12) { emit("message$it", 1) }
        assertEquals(workout, session.presentation().primary)
        assertTrue(session.transmittable().any { it.occurrence == workout })
        assertEquals(workout, emit("workout", title = "updated workout"))
    }

    @Test fun `removing a message restores the active workout before and after pinning`() {
        val workout = emit("workout")
        emit("message", 1)
        emit("message", 1, removed = true)
        assertNull(session.presentation().bubble)
        assertEquals(workout, session.presentation().primary)
        assertTrue(session.setPin(workout, true))
        emit("another message", 1)
        emit("another message", 1, removed = true)
        assertNull(session.presentation().bubble)
        assertEquals(workout, session.presentation().pin)
        emit("workout", removed = true)
        assertNull(session.presentation().primary)
    }

    @Test fun `summary first and matching child share one bubble and deadline`() {
        val workout = emit("workout")
        val summary = emit("summary", 1, summary = true, group = "group")
        val ticket = session.presentation().bubble?.ticket
        assertEquals(summary, session.presentation().bubble?.notice)
        now += 2000
        val child = emit("child", 1, group = "group")
        assertEquals(child, session.presentation().bubble?.notice)
        assertEquals(ticket, session.presentation().bubble?.ticket)
        assertEquals(3000L, session.presentation().bubble?.remainingMs)
        emit("summary", 1, title = "changed summary", summary = true, group = "group")
        emit("child", 1, removed = true)
        assertNull(session.presentation().bubble)
        assertEquals(workout, session.presentation().primary)
        assertEquals(0, session.presentation().queued)
    }

    @Test fun `pin follows updates and can be unfixed without clearing other authorized content`() {
        val pin = fixed()
        assertEquals(pin, emit(principal, title = "new title"))
        assertEquals(pin, session.presentation().pin)
        assertTrue(ContentProjection.frame(session.transmittable().single(), true).contains("new title"))
        assertNull(session.presentation().bubble)
        assertTrue(session.setPin(pin, false))
        assertNull(session.presentation().pin)
        assertEquals(1, session.transmittable().size)
    }

    @Test fun `updates and duplicate callbacks keep one bubble and retain its original deadline`() {
        val pin = fixed()
        val bubble = emit("other")
        val arrival = session.presentation().arrival
        now += 2000
        assertEquals(bubble, emit("other", title = "tick"))
        emit("other", title = "tick", posted = post)
        assertEquals(1, session.ignoredDuplicates)
        assertEquals(arrival, session.presentation().arrival)
        assertEquals(3000L, session.presentation().bubble?.remainingMs)
        now += 3000
        assertNull(session.presentation().bubble)
        assertEquals(pin, session.presentation().pin)
        emit("other", title = "later tick")
        assertNull(session.presentation().bubble)
    }

    @Test fun `queue bounds bursts and gives another app the next turn`() {
        fixed()
        session.setBubbleDuration(3)
        val first = emit("first", 0)
        emit("repeat app", 0); emit("discard duplicate source", 0)
        val different = emit("different app", 1)
        emit("third", 2); emit("fourth", 3); emit("overflow", 4)
        assertEquals(first, session.presentation().bubble?.notice)
        assertEquals(4, session.presentation().queued)
        now += 3000
        assertEquals(different, session.presentation().bubble?.notice)
        now += 20_000
        assertEquals(0, session.presentation().queued)
        assertNull(session.presentation().bubble)
    }

    @Test fun `summary and reconstructed callbacks never interrupt but a live child does`() {
        val pin = fixed()
        emit("summary", summary = true)
        emit("restored", rebuilt = true)
        emit("restored", title = "first live update")
        assertEquals(0L, session.presentation().arrival)
        val child = emit("child")
        assertEquals(child, session.presentation().bubble?.notice)
        emit("child", removed = true)
        assertNull(session.presentation().bubble)
        emit(principal, removed = true)
        assertNull(session.presentation().pin)
        assertFalse(session.setPin(pin, true))
        val republished = emit(principal)
        assertEquals(pin.alias, republished.alias)
        assertNotEquals(pin, republished)
        assertFalse(session.setPin(pin, true))
    }

    @Test fun `pin expires and content revocation drops the presentation with the session`() {
        val pin = fixed()
        repeat(12) { emit("burst$it") }
        assertEquals(pin, session.presentation().pin)
        now += PinnedPresentation.PIN_TTL_MS
        val before = session.wireRevision()
        assertNull(session.presentation().pin)
        assertTrue(session.wireRevision() > before)
        assertTrue(session.setPin(pin, true))
        emit("after pin")
        session.receive(sources[0], false, false, { error("revoked key") }, { error("revoked content") })
        assertTrue(session.transmittable().isEmpty())
        assertNull(session.presentation().pin)
        assertNull(session.presentation().bubble)
        assertEquals(0, session.presentation().queued)
        val disabled = LocalContentSession(mapOf(sources[0] to AppContentPolicy(), sources[1] to AppContentPolicy(ContentLevel.NOTICE_ONLY, true)),
            true, { now }, { now }, habitual = true)
        disabled.receive(sources[0], false, true, { error("L0 key") }, { error("L0 content") })
        assertFalse(disabled.setPin(pin, true))
    }
}
