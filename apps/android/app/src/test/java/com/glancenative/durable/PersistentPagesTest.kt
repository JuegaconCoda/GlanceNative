// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative.durable

import com.glancenative.content.*
import org.junit.Assert.*
import org.junit.Test

class PersistentPagesTest {
    private val one = "org.example.one"
    private val two = "org.example.two"
    private val three = "org.example.three"
    private val ordinary = "org.example.ordinary"
    private val allowed = AppContentPolicy(ContentLevel.ALL_STANDARD_CONTENT, transmit = true)
    private val pinned = allowed.copy(pinned = true)
    private var now = 100L

    private fun session(policies: Map<String, AppContentPolicy> = mapOf(one to allowed, ordinary to allowed),
        mode: MainDisplayMode = MainDisplayMode.PINNED_ONLY) =
        LocalContentSession(policies, true, { now }, { now }, habitual = true, mainMode = mode)

    private fun LocalContentSession.emit(source: String, key: String, removed: Boolean = false, summary: Boolean = false,
        title: String = key, posted: Long? = null, group: String? = null, category: String? = null,
        body: String? = null): NoticeOccurrence? {
        val before = eventRevision()
        receive(source, removed, true, { key }, { object : ContentInput {
            override fun contains(field: ContentField) = field == ContentField.TITLE || field == ContentField.TEXT && body != null
            override fun read(field: ContentField) = if (field == ContentField.TITLE) title else body
            override fun times() = ContentTimes()
            override fun category(): String? = category
        } }, { posted ?: ++now }, groupSummary = summary, groupKey = group)
        return transmittable().lastOrNull()?.takeIf { eventRevision() > before }?.occurrence
    }

    @Test fun `pin before first post and after removal with one representative per source`() {
        val live = session()
        live.updatePolicy(one, pinned)
        assertTrue(live.presentation().pages.isEmpty())
        val first = live.emit(one, "first")
        val second = live.emit(one, "second")
        assertEquals(listOf(second), live.presentation().pages)
        live.emit(one, "first", title = "updated")
        assertEquals(listOf(first), live.presentation().pages)
        assertNull(live.presentation().bubble)
        live.emit(one, "first", removed = true)
        assertEquals(listOf(second), live.presentation().pages)
        live.emit(one, "second", removed = true)
        assertNull(live.presentation().primary)
        val replacement = live.emit(one, "replacement")
        assertEquals(listOf(replacement), live.presentation().pages)
        live.updatePolicy(one, allowed)
        assertNull(live.presentation().primary)
        assertNotNull(live.emit(one, "future ordinary"))
        assertNotNull(live.presentation().bubble)
    }

    @Test fun `late older phases and group summaries cannot replace the newest pinned phase or move its page`() {
        val live = session(mapOf(one to pinned, two to pinned))
        live.emit(one, "route", posted = 100)
        val other = live.emit(two, "other", posted = 200)
        val rest = live.emit(one, "rest", posted = 300)
        live.emit(one, "route", title = "late route update", posted = 250)
        live.emit(one, "summary", summary = true, posted = 400)
        assertEquals(listOf(rest, other), live.presentation().pages)
        assertEquals(rest, live.presentation().primary)
    }

    @Test fun `priority and stable tie order with a silent page and a child replacing a summary`() {
        val live = session(mapOf(one to pinned, two to pinned.copy(priority = NoticePriority.HIGH),
            three to pinned.copy(priority = NoticePriority.SILENT), ordinary to pinned))
        val silent = live.emit(three, "silent")
        live.emit(one, "summary", summary = true)
        val child = live.emit(one, "child")
        val normal = live.emit(ordinary, "other")
        val high = live.emit(two, "high")
        assertEquals(listOf(high, child, normal, silent), live.presentation().pages)
        live.emit(two, "high", title = "changed")
        live.updatePolicy(two, pinned)
        assertEquals(listOf(child, normal, high, silent), live.presentation().pages)
        live.updatePolicy(one, null)
        assertEquals(listOf(normal, high, silent), live.presentation().pages)
        assertTrue(live.transmittable().none { it.content.source == one })
        live.receive(one, false, true, { error("revoked key read") }, { error("revoked content read") })
    }

    @Test fun `empty bubble expires and modes switch on the same signed session`() {
        val live = session()
        val notice = live.emit(ordinary, "ordinary")
        val empty = live.presentation()
        assertNull(empty.primary)
        assertEquals(notice, empty.bubble?.notice)
        val epoch = "a".repeat(32)
        val v4 = projectDurableSnapshot(live, epoch, 0, false, 4, 61)!!.body
        assertTrue(v4.contains("\"mode\":\"pinned\",\"pages\":[],\"phoneBattery\":61"))
        assertTrue(v4.contains("\"bubble\":{\"id\":\"${notice?.alias}\""))
        val v3 = projectDurableSnapshot(live, epoch, 0, false, 3, 61)!!.body
        assertTrue(v3.contains("\"bubble\":null"))
        assertTrue(v3.contains("\"cards\":[]"))
        assertFalse(v3.contains("phoneBattery"))
        now += 5_000
        assertNull(live.presentation().bubble)
        val revision = live.wireRevision()
        live.setMainMode(MainDisplayMode.AUTOMATIC)
        assertEquals(revision + 1, live.wireRevision())
        assertNull(live.presentation().primary)
        live.setMainMode(MainDisplayMode.PINNED_ONLY)
        assertNull(live.presentation().primary)
        assertNull(live.presentation().bubble)
    }

    @Test fun `an ordinary notice gets its configured duration after idle and updates cannot extend it`() {
        val epoch = "a".repeat(32)
        for (mode in MainDisplayMode.entries) for (seconds in PinnedPresentation.durations) {
            val live = session(mode = mode)
            live.setBubbleDuration(seconds)
            val ordinaryNotice = live.emit(ordinary, "new")!!
            // A 3-second notice must survive the plug-in's 5-second idle polling interval.
            now += 5_000
            assertNull(live.presentation().primary)
            val oldProtocol = projectDurableSnapshot(live, epoch, 0, false, 3)!!.body
            assertTrue(oldProtocol.contains("\"cards\":[]"))
            val first = projectDurableSnapshot(live, epoch, 0, false, 4)!!.body
            assertTrue(first.contains("\"id\":\"${ordinaryNotice.alias}\",\"ticket\":1,\"remainingMs\":${seconds * 1000}"))
            now += seconds * 1000L - 2
            live.emit(ordinary, "new", title = "same Android notification, new text")
            assertEquals(1L, live.presentation().bubble?.remainingMs)
            now++
            assertNull(live.presentation().primary)
            assertNull(live.presentation().bubble)
            assertTrue(live.transmittable().any { it.occurrence == ordinaryNotice && it.kind != "removed" })
        }
    }

    @Test fun `a new key in the same group updates an unpinned notice within its existing display time`() {
        val live = session(mode = MainDisplayMode.AUTOMATIC)
        val initial = live.emit(ordinary, "route", title = "Sigue recto durante 10 km", group = "activity", category = "navigation")!!
        val offered = live.offerBubble(live.presentation().bubble!!.ticket)!!
        assertEquals(initial, offered.notice)
        now += 2000
        val rest = live.emit(ordinary, "rest", title = "Descanso 5:00", posted = now, group = "activity", category = "workout")
        val updated = live.presentation().bubble!!
        assertEquals(rest, updated.notice)
        assertEquals(offered.ticket, updated.ticket)
        assertEquals(offered.remainingMs - 2000, updated.remainingMs)
        now += updated.remainingMs
        assertNull(live.presentation().bubble)
    }

    @Test fun `a messaging burst replaces pending and visible notices without replaying an older one`() {
        val live = session(mapOf(one to allowed, ordinary to allowed))
        live.emit(one, "other-app")
        live.offerBubble(live.presentation().bubble!!.ticket)
        live.emit(ordinary, "message-one", category = "msg", posted = 200)
        val latestPending = live.emit(ordinary, "message-two", category = "msg", posted = 300)
        live.emit(ordinary, "old-delayed", category = "msg", posted = 250)
        assertEquals(1, live.presentation().queued)
        now += 5000
        val shown = live.offerBubble(live.presentation().bubble!!.ticket)!!
        assertEquals(latestPending, shown.notice)
        now += 1500
        val latestVisible = live.emit(ordinary, "message-three", category = "msg", posted = 400)
        live.emit(ordinary, "another-old-delayed", category = "msg", posted = 350)
        live.emit(ordinary, "summary", category = "msg", summary = true, posted = 500)
        val next = live.presentation().bubble!!
        assertEquals(0, live.presentation().queued)
        assertEquals(latestVisible, next.notice)
        assertEquals(shown.ticket, next.ticket)
        assertEquals(3500L, next.remainingMs)
        now += 3500
        assertNull(live.presentation().bubble)
    }

    @Test fun `a changed message on the same Android key can open a new bubble after expiry`() {
        val live = session()
        val first = live.emit(ordinary, "conversation", category = "msg", body = "First message")!!
        val initial = live.offerBubble(live.presentation().bubble!!.ticket)!!
        live.emit(ordinary, "conversation", category = "msg", body = "Second message")
        assertEquals(initial.ticket, live.presentation().bubble?.ticket)
        assertEquals(0, live.presentation().queued)
        now += 5000
        assertNull(live.presentation().bubble)
        live.emit(ordinary, "conversation", category = "msg", body = "Second message")
        assertNull(live.presentation().bubble)
        live.emit(ordinary, "conversation", category = "msg", body = "Third message")
        val latest = live.presentation().bubble!!
        assertEquals(first, latest.notice)
        assertTrue(latest.ticket > initial.ticket)
    }

    @Test fun `phone battery opt in applies to both signed HUD formats`() {
        val live = session()
        val epoch = "a".repeat(32)
        for (protocol in 1..5) {
            val hidden = optedInPhoneBattery(protocol, false) { error("Opt-out must not read the battery") }
            assertNull(hidden)
            val shown = optedInPhoneBattery(protocol, true) {
                check(protocol >= 4) { "Legacy clients must not read the battery" }
                61
            }
            val body = projectDurableSnapshot(live, epoch, 0, false, protocol, shown)!!.body
            if (protocol >= 4) {
                assertTrue(body.contains("\"phoneBattery\":61"))
                assertTrue(projectDurableSnapshot(live, epoch, 0, false, protocol, hidden)!!.body.contains("\"phoneBattery\":null"))
            } else assertFalse(body.contains("phoneBattery"))
        }
    }

    @Test fun `new app identities preserve the remaining pin on an older client`() {
        val longId = "org." + "q".repeat(219)
        val live = session(mapOf("android" to pinned, longId to pinned, ordinary to pinned))
        live.emit("android", "platform")
        live.emit(longId, "long identity")
        val standard = live.emit(ordinary, "standard")!!.alias
        val epoch = "a".repeat(32)
        val legacy = projectDurableSnapshot(live, epoch, 0, false, 8)!!.body
        assertFalse(legacy.contains("\"source\":\"android\""))
        assertFalse(legacy.contains(longId))
        assertTrue(legacy.contains("\"pin\":\"$standard\""))
        assertTrue(legacy.contains("\"primary\":\"$standard\""))
        val current = projectDurableSnapshot(live, epoch, 0, false, 9, appLabel = { frame ->
            when (frame.content.source) { "android" -> "Sistema Android"; longId -> "App localizada"; else -> null }
        })!!.body
        assertTrue(current.contains("\"source\":\"android\""))
        assertTrue(current.contains(longId))
        assertTrue(current.contains("\"name\":\"App localizada\""))
    }

    @Test fun `pins and display mode persist without conferring authorization`() {
        val original = DurableState(policies = mapOf(one to pinned, two to AppContentPolicy(pinned = true)),
            mainMode = MainDisplayMode.PINNED_ONLY, showPhoneBattery = true)
        val loaded = DurableStateCodec.decode(DurableStateCodec.encode(original))
        assertEquals(original, loaded)
        val restarted = session(loaded.policies, loaded.mainMode)
        restarted.receive(two, false, true, { error("L0 key read") }, { error("L0 content read") })
        assertEquals(emptyList<NoticeOccurrence>(), restarted.presentation().pages)
        assertEquals(listOf(restarted.emit(one, "new")), restarted.presentation().pages)
        val legacy = DurableState(policies = mapOf(one to allowed.copy(priority = NoticePriority.HIGH)))
        assertEquals(MainDisplayMode.AUTOMATIC, DurableStateCodec.decode(DurableStateCodec.encode(legacy)).mainMode)
    }

    @Test fun `bounded identity table protects existing pages from extra posts`() {
        val sources = (1..LocalContentSession.MAX_APPS).map { "org.example.app$it" }
        val live = session(sources.associateWith { pinned })
        val initial = sources.map { live.emit(it, "initial") }
        live.emit(sources.first(), "extra")
        assertEquals(initial, live.presentation().pages)
        assertEquals(1L, live.displaced)
    }

    // D18 Q5 (19E.4): when the bounded table is full, the bubble on the glasses is never the one evicted.
    @Test fun `a full identity table never evicts the bubble being read`() {
        val sources = (1..LocalContentSession.MAX_APPS).map { "org.example.app$it" }
        val live = session(sources.associateWith { allowed })
        val reading = sources.mapIndexed { index, source -> live.emit(source, "k$index") }.first()
        assertEquals(reading, live.presentation().bubble?.notice)
        assertEquals(LocalContentSession.MAX_IDENTITIES, live.transmittable().size)
        // One more notification than the table holds: the oldest one that is not on screen makes room.
        live.emit(sources[2], "overflow")
        assertEquals(reading, live.presentation().bubble?.notice)
        assertTrue("the bubble being read is still projected", live.transmittable().any { it.occurrence == reading })
        assertEquals(LocalContentSession.MAX_IDENTITIES, live.transmittable().size)
    }
}
