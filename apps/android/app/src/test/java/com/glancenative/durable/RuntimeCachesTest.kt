// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative.durable

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Characterises the caches extracted from DurableRuntime in phase 18.5B-6. Every expectation is the behaviour the
 * inlined code had before the extraction (60 s / 3 s lifetimes, locale reset, 32-entry insertion-order eviction).
 */
class RuntimeCachesTest {
    private var clock = 0L
    private val resolutions = mutableListOf<String>()
    private fun resolver(key: String, name: String?) = { resolutions += key; name }

    @Test fun `a resolved label is reused for just under sixty seconds and resolved again at sixty`() {
        val cache = AppLabelCache<String>({ clock })
        assertEquals("Calendar", cache.label("a", "es", resolver("a", "Calendar")))
        clock = AppLabelCache.RESOLVED_TTL_MS - 1
        assertEquals("Calendar", cache.label("a", "es", resolver("a", "Changed")))
        assertEquals(listOf("a"), resolutions)
        clock = AppLabelCache.RESOLVED_TTL_MS
        assertEquals("Changed", cache.label("a", "es", resolver("a", "Changed")))
        assertEquals(listOf("a", "a"), resolutions)
    }

    @Test fun `an unresolved label is retried after three seconds, not sixty`() {
        val cache = AppLabelCache<String>({ clock })
        assertNull(cache.label("a", "es", resolver("a", null)))
        clock = AppLabelCache.UNRESOLVED_TTL_MS - 1
        assertNull(cache.label("a", "es", resolver("a", "Late")))
        assertEquals(1, resolutions.size)
        clock = AppLabelCache.UNRESOLVED_TTL_MS
        assertEquals("Late", cache.label("a", "es", resolver("a", "Late")))
        assertEquals(2, resolutions.size)
    }

    @Test fun `a clock that moves backwards treats the entry as expired`() {
        val cache = AppLabelCache<String>({ clock })
        clock = 10_000
        cache.label("a", "es", resolver("a", "Old"))
        clock = 9_999
        assertEquals("New", cache.label("a", "es", resolver("a", "New")))
        assertEquals(2, resolutions.size)
    }

    @Test fun `a locale change empties the whole cache`() {
        val cache = AppLabelCache<String>({ clock })
        cache.label("a", "es", resolver("a", "Calendario"))
        cache.label("b", "es", resolver("b", "Reloj"))
        assertEquals("Calendar", cache.label("a", "en", resolver("a", "Calendar")))
        assertEquals("Clock", cache.label("b", "en", resolver("b", "Clock")))
        assertEquals(listOf("a", "b", "a", "b"), resolutions)
    }

    @Test fun `at capacity the oldest inserted key is evicted and an expired refresh keeps its position`() {
        val cache = AppLabelCache<String>({ clock }, capacity = 3)
        for (key in listOf("a", "b", "c")) cache.label(key, "es", resolver(key, key.uppercase()))
        // Expired refresh of an existing key: no eviction, and "a" stays the oldest by insertion.
        clock = AppLabelCache.RESOLVED_TTL_MS
        cache.label("a", "es", resolver("a", "A2"))
        cache.label("d", "es", resolver("d", "D"))
        resolutions.clear()
        // "b" and "c" were inserted at time 0 and are expired anyway; "a" must have been the evicted entry.
        clock = AppLabelCache.RESOLVED_TTL_MS + 1
        assertEquals("A3", cache.label("a", "es", resolver("a", "A3")))
        assertEquals(listOf("a"), resolutions)
    }

    @Test fun `a reading is reused for just under its lifetime, including a null reading`() {
        var reads = 0
        val reading = ExpiringReading<Int>(60_000L) { clock }
        assertNull(reading.get { reads++; null })
        clock = 59_999
        assertNull(reading.get { reads++; 80 })
        assertEquals(1, reads)
        clock = 60_000
        assertEquals(80, reading.get { reads++; 80 })
        assertEquals(2, reads)
    }

    @Test fun `clearing a reading or moving the clock backwards forces a new read`() {
        var reads = 0
        val reading = ExpiringReading<Int>(60_000L) { clock }
        clock = 5_000
        assertEquals(50, reading.get { reads++; 50 })
        reading.clear()
        assertEquals(51, reading.get { reads++; 51 })
        clock = 4_999
        assertEquals(52, reading.get { reads++; 52 })
        assertEquals(3, reads)
    }

    @Test fun `the cache never resolves a key it already holds fresh, whatever other keys do`() {
        val cache = AppLabelCache<Pair<String, String?>>({ clock })
        cache.label("pkg" to null, "es", resolver("pkg", "App"))
        cache.label("pkg" to "owner", "es", resolver("pkg/owner", "Owner"))
        assertEquals("App", cache.label("pkg" to null, "es", resolver("pkg", "Other")))
        assertEquals("Owner", cache.label("pkg" to "owner", "es", resolver("pkg/owner", "Other")))
        assertEquals(listOf("pkg", "pkg/owner"), resolutions)
    }
}
