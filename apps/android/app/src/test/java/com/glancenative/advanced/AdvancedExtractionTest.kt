// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative.advanced

import com.glancenative.content.*
import com.glancenative.durable.*
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.CopyOnWriteArrayList

/** Invented fixtures only. No Android objects, personal notification content or time inference. */
class AdvancedExtractionTest {
    @Test fun `discarding a source clears queued work and invalidates its in flight result`() {
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val delivered = CountDownLatch(1)
        val output = CopyOnWriteArrayList<String>()
        ExtractionQueue<String> { _, value -> output.add(value); delivered.countDown() }.use { queue ->
            try {
                val old = queue.submit("old", false, source = source) {
                    started.countDown()
                    release.await(2, TimeUnit.SECONDS)
                    "old"
                }!!
                assertTrue(started.await(2, TimeUnit.SECONDS))
                val pending = queue.submit("queued", false, source = source) { "queued" }!!
                val other = queue.submit("other", false, source = "org.example.other") { "other" }!!
                queue.discardSource(source)
                assertFalse(queue.current(old))
                assertFalse(queue.current(pending))
                assertTrue(queue.current(other))
                release.countDown()
                assertTrue(delivered.await(2, TimeUnit.SECONDS))
                assertEquals(listOf("other"), output)
            } finally { release.countDown() }
        }
    }
    private val source = "org.example.synthetic"
    private class Input(val text: String = "", val extra: String = "", val expanded: String = "") : ContentInput {
        var advancedReads = 0
        override fun contains(field: ContentField) = field in setOf(ContentField.TEXT, ContentField.BIG_TEXT)
        override fun read(field: ContentField): Any = if (field == ContentField.BIG_TEXT) expanded else text
        override fun times() = ContentTimes()
        override fun category() = "test"
        override fun advanced(): AdvancedText { advancedReads++; return AdvancedText(listOf(PublicText(TextOrigin.RV_EXPANDED, TextRole.VISUAL, extra)), "COMPLETE") }
    }
    @Test fun `all five old privacy contracts forbid advanced reads by default and even opt in cannot widen low levels`() {
        for (level in ContentLevel.entries) for (opt in listOf(false, true)) {
            val input = Input(extra = "Private synthetic line")
            val content = NotificationContentExtractor().extract(source, level, input, advancedAllowed = opt)
            assertEquals(if (opt && level == ContentLevel.ALL_STANDARD_CONTENT) 1 else 0, input.advancedReads)
            assertEquals(input.advancedReads, content.advanced.texts.size)
            if (level.ordinal < 3) assertTrue(content.fields[ContentField.TEXT]!!.values.isEmpty())
        }
    }
    @Test fun `big text is independently read when normal text is empty and skips view fallback`() {
        val content = NotificationContentExtractor().extract(source, ContentLevel.ALL_STANDARD_CONTENT, Input(expanded = "Expanded synthetic line"))
        assertEquals(FieldAccess.EMPTY, content.fields[ContentField.TEXT]!!.access)
        assertEquals("Expanded synthetic line", content.fields[ContentField.BIG_TEXT]!!.values.single())
        assertTrue(TextConsolidation.hasBody(content))
    }
    @Test fun `normalization deduplicates public origins against standard and preserves extra lines within bounds`() {
        val base = NotificationContentExtractor().extract(source, ContentLevel.ALL_STANDARD_CONTENT, Input(text = "Same   line"))
        val result = TextConsolidation.consolidate(base, listOf(
            PublicText(TextOrigin.RV_COMPACT, TextRole.VISUAL, "same line"),
            PublicText(TextOrigin.RV_EXPANDED, TextRole.VISUAL, "Extra line"),
            PublicText(TextOrigin.BUILDER_EXPANDED, TextRole.VISUAL, "Extra line")))
        assertEquals(listOf("Extra line"), result.map { it.text }); assertEquals(TextOrigin.RV_EXPANDED, result.single().origin)
        val many = TextConsolidation.consolidate(base, (0..100).map { PublicText(TextOrigin.RV_COMPACT, TextRole.VISUAL, "$it" + "x".repeat(500)) })
        assertTrue(many.size <= 6); assertTrue(many.sumOf { it.text.length } <= 1024)
    }
    @Test fun `same identity updates enhancement changes and removal clears every public text`() {
        val session = LocalContentSession(mapOf(source to AppContentPolicy(ContentLevel.ALL_STANDARD_CONTENT, true, true)), true, { 0 }, { 0 }, true)
        session.receive(source, false, true, { "key" }, { Input(extra = "Navigation synthetic A") }, { 1 })
        session.receive(source, false, true, { "key" }, { Input(extra = "Training synthetic B") }, { 1 })
        assertEquals(1, session.transmittable().size); val frame = session.transmittable().single()
        assertEquals("n-001", frame.alias); assertEquals("updated", frame.kind)
        assertTrue(ContentProjection.frame(frame, true).contains("Training synthetic B"))
        session.receive(source, true, true, { "key" }, { error("No removed payload read") }, { 1 })
        assertTrue(session.transmittable().single().content.advanced.texts.isEmpty())
        assertFalse(ContentProjection.frame(session.transmittable().single(), true).contains("advanced"))
    }
    @Test fun `live advanced opt in and out preserve the signed revision and unrelated source`() {
        val other = "org.example.other"
        val original = AppContentPolicy(ContentLevel.ALL_STANDARD_CONTENT, transmit = true)
        val upgraded = original.copy(advanced = true)
        val session = LocalContentSession(mapOf(source to original, other to original), true, { 0 }, { 0 }, true)
        fun post(pkg: String, input: Input) = session.receive(pkg, false, true, { "key" }, { input }, { 1 })
        val public = Input(extra = "Synthetic expanded line")
        post(source, public)
        post(other, Input(text = "Other authorized card"))
        val alias = session.transmittable().first().alias
        val unchanged = session.transmittable().last()
        assertEquals(0, public.advancedReads)
        session.updateAdvancedReading(source, upgraded)
        assertTrue(session.running())
        assertEquals(3L, session.wireRevision())
        assertEquals(listOf(unchanged), session.transmittable())
        post(source, public)
        val expanded = session.transmittable().last()
        assertEquals(alias, expanded.alias)
        assertTrue(ContentProjection.frame(expanded, true).contains("Synthetic expanded line"))
        session.updateAdvancedReading(source, original)
        assertEquals(5L, session.wireRevision())
        assertEquals(listOf(unchanged), session.transmittable())
        post(source, public)
        assertEquals(1, public.advancedReads)
        assertTrue(session.transmittable().last().content.advanced.texts.isEmpty())
        assertThrows(IllegalArgumentException::class.java) {
            session.updateAdvancedReading(source, upgraded.copy(transmit = false))
        }
    }
    @Test fun `redaction access loss and stop discard enhanced content`() {
        val s = LocalContentSession(mapOf(source to AppContentPolicy(ContentLevel.ALL_STANDARD_CONTENT, true, true)), true, { 0 }, { 0 }, true)
        s.receive(source, false, true, { "key" }, { Input(extra = "Synthetic secret") })
        s.markRedacted("n-001", ContentField.TEXT)
        assertTrue(s.transmittable().single().content.advanced.texts.isEmpty())
        s.receive(source, false, false, { error("No key") }, { error("No input") })
        assertFalse(s.running()); assertTrue(s.frames().isEmpty())
    }
    @Test fun `policy migration leaves enhanced processing off and invalid reductions fail closed`() {
        val v2 = "EI-DURABLE-2\n-\n-\n0:0:0\n$source:4:0\n"
        assertFalse(DurableStateCodec.decode(v2.toByteArray()).policies.getValue(source).advanced)
        val s = DurableState(policies = mapOf(source to AppContentPolicy(ContentLevel.ALL_STANDARD_CONTENT, false, true)))
        assertEquals(s, DurableStateCodec.decode(DurableStateCodec.encode(s)))
        assertThrows(IllegalArgumentException::class.java) { DurableState(policies = mapOf(source to AppContentPolicy(ContentLevel.NOTICE_ONLY, false, true))) }
        var cleared = 0; val policies = ContentPolicies { cleared++ }
        policies.apply(source, AppContentPolicy(ContentLevel.ALL_STANDARD_CONTENT, true, true))
        policies.apply(source, AppContentPolicy(ContentLevel.NOTICE_ONLY, true, true))
        assertFalse(policies.snapshot().getValue(source).advanced); assertEquals(2, cleared)
    }
    @Test fun `circuit opens after three failures and success resets the consecutive failure count`() {
        val circuit = ViewCircuit(); repeat(2) { circuit.result(false) }; assertTrue(circuit.available())
        circuit.result(true); repeat(2) { circuit.result(false) }; assertTrue(circuit.available())
        circuit.result(false); assertFalse(circuit.available())
    }
    @Test fun `new revision and removal reject slow obsolete worker results without waiting`() {
        val started = CountDownLatch(1); val release = CountDownLatch(1); val done = CountDownLatch(1); val sentinelDone = CountDownLatch(1)
        val out = CopyOnWriteArrayList<String>(); lateinit var q: ExtractionQueue<String>
        q = ExtractionQueue { t, value -> if (q.current(t)) { out.add(value); (if (value == "after") sentinelDone else done).countDown() } }
        try {
            q.submit("key", false) { started.countDown(); release.await(2, TimeUnit.SECONDS); "old" }
            assertTrue(started.await(2, TimeUnit.SECONDS))
            q.submit("key", false) { "new" }
            q.submit("key", true) { "removed" }
            assertTrue(done.await(50, TimeUnit.MILLISECONDS)); release.countDown()
            // One worker: it must return from "old" (whose delivery current() rejects) before it can run this sentinel, so a
            // delivered sentinel proves the late result had its chance and was dropped. Replaces a fixed sleep.
            q.submit("sentinel", false) { "after" }
            assertTrue(sentinelDone.await(5, TimeUnit.SECONDS))
            assertEquals(listOf("removed", "after"), out)
        } finally { release.countDown(); q.close() }
    }
    @Test fun `recovery snapshot cannot resurrect a tombstone or overwrite newer updates and older callbacks are rejected`() {
        val out = CopyOnWriteArrayList<String>(); lateinit var q: ExtractionQueue<String>
        q = ExtractionQueue { t, value -> if (q.current(t)) out.add(value) }
        try {
            val before = q.watermark(); q.submit("key", true, postedAt = 20) { "removed" }
            assertNull(q.submit("key", false, before) { "stale snapshot" })
            assertNull(q.submit("key", false, postedAt = 19) { "older" })
            val recovered = q.submit("other", false, q.watermark()) { "recovered" }
            assertNotNull(recovered)
            repeat(12) { q.submit("t$it", true) { "technical" } }
            assertNull(q.submit("key", false, before) { "evicted old snapshot" })
        } finally { q.close() }
    }
    @Test fun `same post recovery leaves pending or in flight callback intact`() {
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val delivered = CountDownLatch(1)
        val out = CopyOnWriteArrayList<String>()
        val q = ExtractionQueue<String> { _, value -> out.add(value); delivered.countDown() }
        try {
            q.submit("key", false, postedAt = 20) { started.countDown(); release.await(2, TimeUnit.SECONDS); "live" }
            assertNull(q.submit("key", false, q.watermark(), postedAt = 20) { "older views" })
            assertTrue(started.await(2, TimeUnit.SECONDS))
            assertNull(q.submit("key", false, q.watermark(), postedAt = 20) { "older views" })
            release.countDown()
            assertTrue(delivered.await(2, TimeUnit.SECONDS))
            assertEquals(listOf("live"), out)
        } finally { release.countDown(); q.close() }
    }
    @Test fun `closed queue rejects future reads and clears delayed work`() {
        val out = CopyOnWriteArrayList<String>(); val q = ExtractionQueue<String> { _, v -> out.add(v) }
        val t = q.submit("key", false) { error("Cancelled work must not execute") }!!
        q.close(); assertFalse(q.current(t)); assertNull(q.submit("key", false) { "bad" }); assertTrue(out.isEmpty())
    }
    @Test fun `local enhanced processing does not authorize transmission`() {
        val s = LocalContentSession(mapOf(source to AppContentPolicy(ContentLevel.ALL_STANDARD_CONTENT, false, true)), true, { 0 }, { 0 })
        s.receive(source, false, true, { "key" }, { Input(extra = "Local synthetic only") })
        assertEquals("Local synthetic only", s.frames().single().content.advanced.texts.single().text)
        assertTrue(s.transmittable().isEmpty()); assertEquals(0L, s.wireRevision())
        assertFalse(s.frames().single().content.advanced.toString().contains("Local synthetic only"))
    }
    @Test fun `advanced reader failure preserves conventional content and safe fallback status`() {
        val standard = Input(text = "Conventional synthetic body")
        val failed = object : ContentInput by standard { override fun advanced(): AdvancedText = throw IllegalStateException("Synthetic failure") }
        val content = NotificationContentExtractor().extract(source, ContentLevel.ALL_STANDARD_CONTENT, failed, advancedAllowed = true)
        assertEquals("Conventional synthetic body", content.fields[ContentField.TEXT]!!.values.single())
        assertEquals("READ_FAILED", content.advanced.status); assertTrue(content.advanced.texts.isEmpty())
    }
}
