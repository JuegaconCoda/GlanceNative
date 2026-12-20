// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative.durable

import com.glancenative.content.AppContentPolicy
import com.glancenative.content.ContentLevel
import com.glancenative.content.NoticePriority
import com.glancenative.context.ContextFilter
import org.junit.Assert.*
import org.junit.Test

class DurableStateTest {
    @Test fun `saved filters migrate from automatic and round trip without changing permissions or pairing`() {
        val source = "org.example.maps"
        val pair = DurablePair.create()
        val old = "EI-DURABLE-5\n${pair.pairingCode()}\nnull\n1:1:0:1:1\n$source:4:1:0:HIGH:1\norg.example.other:1:0:0:NORMAL:0\n"
        val migrated = DurableStateCodec.decode(old.toByteArray())
        assertTrue(migrated.policies.values.all { it.contextFilters.isEmpty() })
        val choices = listOf(emptySet(), ContextFilter.entries.toSet()) + ContextFilter.entries.map { setOf(it) }
        for (filters in choices) {
            val selected = migrated.copy(policies = migrated.policies + (source to migrated.policies.getValue(source).copy(contextFilters = filters)))
            val bytes = DurableStateCodec.encode(selected)
            val restored = DurableStateCodec.decode(bytes)
            assertEquals(selected, restored.copy(pair = selected.pair))
            assertEquals(pair.pairingCode(), restored.pair?.pairingCode())
            assertEquals(if (filters.isEmpty()) "EI-DURABLE-5" else "EI-DURABLE-6",
                bytes.toString(Charsets.UTF_8).lineSequence().first())
        }
    }
    @Test fun `V3 migrates to normal and other priorities round trip independently from privacy`() {
        val pair = DurablePair.create()
        val old = "EI-DURABLE-3\n${pair.pairingCode()}\nhttp://127.0.0.1:4179\n1:1:1\norg.example.high:4:1:1\norg.example.silent:0:0:0\n"
        val migrated = DurableStateCodec.decode(old.toByteArray())
        assertTrue(migrated.policies.values.all { it.priority == NoticePriority.NORMAL })
        assertTrue(DurableStateCodec.encode(migrated).toString(Charsets.UTF_8).startsWith("EI-DURABLE-3\n"))
        val chosen = migrated.copy(policies = migrated.policies.mapValues { (source, policy) ->
            policy.copy(priority = if (source.endsWith("high")) NoticePriority.HIGH else NoticePriority.SILENT)
        })
        val encoded = DurableStateCodec.encode(chosen).toString(Charsets.UTF_8)
        assertTrue(encoded.startsWith("EI-DURABLE-4\n"))
        val restored = DurableStateCodec.decode(encoded.toByteArray())
        assertTrue(restored.pair?.pairingCode() == pair.pairingCode())
        assertEquals(chosen, restored.copy(pair = chosen.pair))
        assertThrows(IllegalArgumentException::class.java) {
            DurableStateCodec.decode(encoded.replace(":HIGH", ":UNKNOWN").toByteArray())
        }
    }

    @Test fun `configured transmission can stay signed and empty after last source is revoked`() {
        val state = DurableState(pair = DurablePair.create(), observe = true, transmit = true)
        val restored = DurableStateCodec.decode(DurableStateCodec.encode(state))
        assertTrue(restored.observe && restored.transmit && restored.policies.isEmpty())
        assertEquals(state.pair?.id, restored.pair?.id)
    }
    @Test fun `habitual V2 upgrade retains every privacy level keys consent and port choice without enabling advanced`() {
        val pair = DurablePair.create()
        for (origin in listOf("http://127.0.0.1:48123", "http://localhost:48123"))
            for (portChoice in listOf(false, true))
                for ((observe, transmit) in listOf(false to false, true to false, true to true)) {
                    val policies = ContentLevel.entries.associate { level ->
                        "org.example.level${level.ordinal}" to AppContentPolicy(level, level != ContentLevel.DISABLED)
                    }
                    val flags = "${if (observe) 1 else 0}:${if (transmit) 1 else 0}:${if (portChoice) 1 else 0}"
                    val old = "EI-DURABLE-2\n${pair.pairingCode()}\n$origin\n$flags\n" +
                        policies.entries.joinToString("") { (pkg, p) -> "$pkg:${p.level.ordinal}:${if (p.transmit) 1 else 0}\n" }
                    val migrated = DurableStateCodec.decode(old.toByteArray(Charsets.UTF_8))
                    assertEquals(pair.pairingCode(), migrated.pair?.pairingCode())
                    assertEquals(origin, migrated.origin); assertEquals(policies, migrated.policies)
                    assertEquals(observe, migrated.observe); assertEquals(transmit, migrated.transmit)
                    // 19B.1B: a stored 0 cannot be told apart from "never chosen", so both local hosts get the default (on).
                    assertTrue(migrated.allowLocalPortChanges); assertFalse(migrated.portChoiceExplicit)
                    assertTrue(migrated.policies.values.none { it.advanced })
                    val reread = DurableStateCodec.decode(DurableStateCodec.encode(migrated))
                    assertTrue("All configuration bytes must survive the V3 roundtrip",
                        DurableStateCodec.encode(migrated).contentEquals(DurableStateCodec.encode(reread)))
                }
    }

    @Test fun `configuration and pair round trip while stop retains pair but clears consent`() {
        val pair = DurablePair.create()
        val active = DurableState(pair, "null", mapOf("com.android.shell" to AppContentPolicy(ContentLevel.TITLE_AND_TEXT, true)), true, true)
        val restored = DurableStateCodec.decode(DurableStateCodec.encode(active))
        assertEquals(pair.id, restored.pair?.id); assertEquals(active.policies, restored.policies)
        assertTrue(restored.observe && restored.transmit)
        assertFalse(restored.allowLocalPortChanges)
        val stopped = restored.copy(observe = false, transmit = false)
        assertEquals(pair.id, DurableStateCodec.decode(DurableStateCodec.encode(stopped)).pair?.id)
        assertFalse(stopped.toString().contains(pair.pairingCode()))
    }

    @Test fun `version two round trips explicit local port choice without granting other consent`() {
        val pair = DurablePair.create()
        val policies = mapOf("com.android.shell" to AppContentPolicy(ContentLevel.TITLE_AND_TEXT, true))
        for (origin in listOf("http://127.0.0.1:4179", "http://localhost:4179")) for (enabled in listOf(false, true)) {
            // 19B.1B: an explicit choice is written as EI-DURABLE-7 (sixth flag), so "off" survives the new default.
            val saved = DurableState(pair, origin, policies).withPortChoice(enabled)
            val bytes = DurableStateCodec.encode(saved)
            assertTrue(bytes.toString(Charsets.UTF_8).startsWith("EI-DURABLE-7\n"))
            assertEquals("0:0:${if (enabled) 1 else 0}:0:0:1", bytes.toString(Charsets.UTF_8).split('\n')[3])
            val restored = DurableStateCodec.decode(bytes)
            assertEquals(enabled, restored.allowLocalPortChanges)
            assertEquals(origin, restored.origin); assertEquals(policies, restored.policies)
            assertTrue("Pair keys must remain identical", pair.pairingCode() == restored.pair?.pairingCode())
            assertFalse(restored.observe); assertFalse(restored.transmit)
        }
    }

    @Test fun `version one migration preserves keys policies and consent with the port default`() {
        val pair = DurablePair.create()
        val policies = linkedMapOf(
            "com.example.disabled" to AppContentPolicy(ContentLevel.DISABLED, false),
            "com.android.shell" to AppContentPolicy(ContentLevel.TITLE_AND_TEXT, true),
            "com.example.local" to AppContentPolicy(ContentLevel.TITLE_ONLY, false),
        )
        for (origin in listOf("null", "https://synthetic.example", "http://127.0.0.1:4179", "http://localhost:4179")) {
            for ((observe, transmit) in listOf(false to false, true to false, true to true)) {
                val legacyFlags = "${if (observe) 1 else 0}:${if (transmit) 1 else 0}"
                val legacy = "EI-DURABLE-1\n${pair.pairingCode()}\n$origin\n$legacyFlags\n" +
                    policies.entries.joinToString("") { (pkg, policy) -> "$pkg:${policy.level.ordinal}:${if (policy.transmit) 1 else 0}\n" }
                val restored = DurableStateCodec.decode(legacy.toByteArray(Charsets.UTF_8))
                assertTrue("Migration must preserve both pair keys", pair.pairingCode() == restored.pair?.pairingCode())
                assertEquals(origin, restored.origin); assertEquals(policies, restored.policies)
                // 19B.1B: without an explicit choice the port option follows the new default (on where the origin allows it).
                val expected = DurableOriginPolicy.supportsLocalPortChanges(origin)
                assertEquals(observe, restored.observe); assertEquals(transmit, restored.transmit)
                assertEquals(expected, restored.allowLocalPortChanges); assertFalse(restored.portChoiceExplicit)
                val migrated = DurableStateCodec.encode(restored).toString(Charsets.UTF_8).split('\n')
                assertEquals("EI-DURABLE-3", migrated[0]); assertEquals("$legacyFlags:${if (expected) 1 else 0}", migrated[3])
                assertEquals(expected, DurableStateCodec.decode(DurableStateCodec.encode(restored)).allowLocalPortChanges)
            }
        }
        val empty = DurableStateCodec.decode("EI-DURABLE-1\n-\n-\n0:0\n".toByteArray(Charsets.UTF_8))
        assertEquals(DurableState(), empty); assertFalse(empty.allowLocalPortChanges)
    }

    @Test fun `new permission requires an existing pair and an eligible pinned local origin`() {
        val pair = DurablePair.create()
        assertThrows(IllegalArgumentException::class.java) { DurableState(allowLocalPortChanges = true) }
        for (origin in listOf("null", "https://127.0.0.1:4179", "http://127.0.0.1", "http://127.0.0.1:80",
            "http://127.0.0.1:1023", "http://127.0.0.2:4179", "http://example.com:4179", "http://LOCALHOST:4179")) {
            assertThrows(IllegalArgumentException::class.java) { DurableState(pair, origin, allowLocalPortChanges = true) }
            assertThrows(IllegalArgumentException::class.java) {
                DurableStateCodec.decode("EI-DURABLE-2\n${pair.pairingCode()}\n$origin\n0:0:1\n".toByteArray(Charsets.UTF_8))
            }
        }
        assertThrows(IllegalArgumentException::class.java) {
            DurableStateCodec.decode("EI-DURABLE-2\n-\n-\n0:0:1\n".toByteArray(Charsets.UTF_8))
        }
    }

    @Test fun `first signed origin only retains pending port flexibility for the same compatible local host`() {
        for (official in listOf(false, true)) {
            val pending = DurableState(pair = DurablePair.create(official), allowLocalPortChanges = true)
            val restored = DurableStateCodec.decode(DurableStateCodec.encode(pending))
            assertTrue(restored.canChooseLocalPortChanges)
            assertTrue(restored.allowLocalPortChanges)
            assertNull(restored.origin)
            assertFalse(restored.observe)
            assertFalse(restored.transmit)
            val local = restored.withFirstOrigin("http://127.0.0.1:48123")
            assertTrue(local.allowLocalPortChanges)
            assertTrue(DurableOriginPolicy.permits("http://127.0.0.1:49234", local.origin, local.allowLocalPortChanges))
            assertFalse(DurableOriginPolicy.permits("http://localhost:49234", local.origin, local.allowLocalPortChanges))
            for (origin in listOf("null", "https://hub.example.invalid")) {
                val pinned = restored.withFirstOrigin(origin)
                assertFalse(pinned.canChooseLocalPortChanges)
                assertFalse(pinned.allowLocalPortChanges)
                assertTrue(DurableOriginPolicy.permits(origin, pinned.origin))
                assertFalse(DurableOriginPolicy.permits("http://127.0.0.1:49234", pinned.origin))
            }
        }
    }

    @Test fun `versions and permission flags must match an exact supported schema`() {
        val pair = DurablePair.create()
        for ((header, flags) in listOf(
            "EI-DURABLE-0" to "0:0", "EI-DURABLE-5" to "0:0:0",
            "EI-DURABLE-1" to "0:0:0", "EI-DURABLE-1" to "0:0:1",
            "EI-DURABLE-2" to "0:0", "EI-DURABLE-2" to "0:0:0:0",
            "EI-DURABLE-2" to "0:0:true", "EI-DURABLE-2" to "0:0:2", "EI-DURABLE-2" to "0:0:",
        )) assertThrows(IllegalArgumentException::class.java) {
            DurableStateCodec.decode("$header\n${pair.pairingCode()}\nhttp://127.0.0.1:4179\n$flags\n".toByteArray(Charsets.UTF_8))
        }
    }

    @Test fun `invalid policy corrupted state and transmission without consent fail closed`() {
        assertThrows(IllegalArgumentException::class.java) { DurableState(transmit = true) }
        assertThrows(IllegalArgumentException::class.java) { DurableState(observe = true) }
        assertThrows(IllegalArgumentException::class.java) { DurableStateCodec.decode(ByteArray(4097)) }
        assertThrows(IllegalArgumentException::class.java) { DurableStateCodec.decode("EI-DURABLE-1\n-\n-\n0:0\ncom.android.shell:4:1\ncom.android.shell:4:1\n".toByteArray()) }
        assertThrows(IllegalArgumentException::class.java) { DurableStateCodec.decode("EI-DURABLE-1\n-\n-\n0:0\ncom.android.shell:0:1\n".toByteArray()) }
        assertEquals(DurableState(), DurableStateCodec.decode(DurableStateCodec.encode(DurableState())))
    }
}
