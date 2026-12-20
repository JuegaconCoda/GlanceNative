// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative.durable

import com.glancenative.content.*
import org.junit.Assert.*
import org.junit.Test

class HabitualContentTest {
    private class Input : ContentInput {
        override fun contains(field: ContentField) = field in setOf(ContentField.TITLE, ContentField.TEXT)
        override fun read(field: ContentField): Any = if (field == ContentField.TITLE) "Synthetic title" else "Synthetic body"
        override fun times() = ContentTimes()
        override fun category(): String? = null
    }
    private fun noFields() = object : ContentInput {
        override fun contains(field: ContentField): Boolean = error("L1 field access")
        override fun read(field: ContentField): Any = error("L1 content read")
        override fun times(): ContentTimes = error("L1 clock read")
        override fun category(): String = error("L1 category read")
    }
    @Test fun `habitual stream exceeds diagnostic time and callback caps while retaining only bounded latest content`() {
        var elapsed = 0L
        val s = LocalContentSession(mapOf("org.example.test" to AppContentPolicy(ContentLevel.TITLE_AND_TEXT, true)), true, { elapsed }, { elapsed }, habitual = true)
        repeat(250) { index -> elapsed += 10_000; s.receive("org.example.test", false, true, { "one-key" }, { Input() }, { elapsed }) }
        assertTrue(s.running()); assertEquals(250L, s.eventRevision()); assertEquals(1, s.frames().size); assertEquals(1, s.transmittable().size)
        val frame = s.transmittable().single(); assertTrue(ContentProjection.frame(frame, true).contains("Synthetic body"))
        assertThrows(IllegalArgumentException::class.java) { ContentProjection.frame(frame) }
        s.close(); assertTrue(s.frames().isEmpty()); assertTrue(s.transmittable().isEmpty())
    }
    @Test fun `new identities evict bounded slots with a visible loss count instead of accumulating data`() {
        var elapsed = 0L
        val s = LocalContentSession(mapOf("org.example.test" to AppContentPolicy(ContentLevel.NOTICE_ONLY, true)), true, { elapsed }, { elapsed }, habitual = true)
        repeat(50) { n -> elapsed++; s.receive("org.example.test", false, true, { "key-$n" }, ::noFields, { elapsed }) }
        assertTrue(s.running()); assertEquals(8, s.transmittable().size); assertEquals(8, s.transmittable().map { it.alias }.toSet().size)
        assertEquals(42L, s.displaced); assertEquals(1, s.frames().size)
        assertTrue(s.transmittable().all { ContentProjection.frame(it, true).let { wire -> !wire.contains("Synthetic") && !wire.contains("context") } })
    }
    @Test fun `revoked or unapproved input is gated before identifiers and notification reads`() {
        val s = LocalContentSession(mapOf("org.example.test" to AppContentPolicy(ContentLevel.TITLE_AND_TEXT, true)), true, { 0 }, { 0 }, habitual = true)
        s.receive("org.example.other", false, true, { error("foreign identifier") }, { error("foreign read") })
        assertEquals(0, s.frames().size)
        s.receive("org.example.test", false, false, { error("revoked identifier") }, { error("revoked read") })
        assertFalse(s.running()); assertEquals("ACCESS_LOST", s.ending)
    }
    @Test fun `legacy cap and TTL remain active and independent of habitual mode`() {
        var elapsed = 0L
        val old = LocalContentSession(mapOf("org.example.test" to AppContentPolicy(ContentLevel.NOTICE_ONLY, true)), true, { elapsed }, { elapsed })
        elapsed = 600_000; assertFalse(old.running())
        val second = LocalContentSession(mapOf("org.example.test" to AppContentPolicy(ContentLevel.NOTICE_ONLY, true)), true, { elapsed }, { elapsed })
        repeat(101) { elapsed++; second.receive("org.example.test", false, true, { "key" }, ::noFields, { elapsed }) }
        assertFalse(second.running()); assertEquals("LIMIT_REACHED", second.ending)
    }
}
