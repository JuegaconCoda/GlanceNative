// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative.durable

import com.glancenative.content.AppContentPolicy
import com.glancenative.content.ContentLevel
import com.glancenative.context.ContextFilter
import org.junit.Assert.*
import org.junit.Test

/**
 * 19B.1B, reconnection tests 1-14: "Reconectar si Even App cambia de puerto" is on by default and an explicit choice
 * (on or off) is kept. Same pin rules as before: same local host, port 1024-65535, valid signed proof, no other host.
 */
class PortChangeDefaultTest {
    private val base = "http://127.0.0.1:4179"
    private val moved = "http://127.0.0.1:49234"
    private val policies = mapOf("org.example.transit" to AppContentPolicy(ContentLevel.TITLE_AND_TEXT, true))
    private fun roundTrip(state: DurableState) = DurableStateCodec.decode(DurableStateCodec.encode(state))
    private fun paired(official: Boolean = false) = DurableState().copy(pair = DurablePair.create(official)).withPortDefault()

    @Test fun `01 new install is on as soon as a pairing exists`() {
        val fresh = DurableState()
        assertFalse("Without a pairing there is nothing to reconnect", fresh.allowLocalPortChanges)
        assertFalse(fresh.portChoiceExplicit)
        val state = paired()
        assertTrue(state.allowLocalPortChanges); assertFalse(state.portChoiceExplicit)
        val first = roundTrip(state).withFirstOrigin(base)
        assertTrue(first.allowLocalPortChanges)
        assertTrue(DurableOriginPolicy.permits(moved, first.origin, first.allowLocalPortChanges))
    }

    @Test fun `02 an existing install without explicit value becomes on`() {
        val pair = DurablePair.create()
        for (stored in listOf("EI-DURABLE-1\n${pair.pairingCode()}\n$base\n1:1\n",
            "EI-DURABLE-2\n${pair.pairingCode()}\n$base\n1:1:0\n",
            "EI-DURABLE-3\n${pair.pairingCode()}\n$base\n1:1:0\norg.example.transit:3:1:0\n",
            "EI-DURABLE-5\n${pair.pairingCode()}\n$base\n1:1:0:0:0\norg.example.transit:3:1:0:NORMAL:0\n",
            "EI-DURABLE-6\n${pair.pairingCode()}\n-\n0:0:0:0:0\norg.example.transit:3:1:0:NORMAL:0:TRANSIT\n")) {
            val state = DurableStateCodec.decode(stored.toByteArray(Charsets.UTF_8))
            assertTrue(stored.lineSequence().first(), state.allowLocalPortChanges)
            assertFalse(state.portChoiceExplicit)
            assertEquals(pair.pairingCode(), state.pair?.pairingCode())
        }
    }

    @Test fun `03 explicit true is kept`() {
        val chosen = paired().withPortChoice(true)
        val text = DurableStateCodec.encode(chosen).toString(Charsets.UTF_8)
        assertTrue(text.startsWith("EI-DURABLE-7\n"))
        val restored = DurableStateCodec.decode(text.toByteArray(Charsets.UTF_8))
        assertTrue(restored.allowLocalPortChanges && restored.portChoiceExplicit)
    }

    @Test fun `04 explicit false is kept, also through the first origin`() {
        val off = roundTrip(paired().withPortChoice(false))
        assertFalse(off.allowLocalPortChanges); assertTrue(off.portChoiceExplicit)
        val pinned = roundTrip(off.withFirstOrigin(base))
        assertFalse(pinned.allowLocalPortChanges)
        assertFalse(DurableOriginPolicy.permits(moved, pinned.origin, pinned.allowLocalPortChanges))
        assertSame(pinned, pinned.withPortDefault())
    }

    @Test fun `05 and 06 manual deactivation and reactivation`() {
        val on = paired().withFirstOrigin(base)
        val off = roundTrip(on.withPortChoice(false))
        assertFalse(off.allowLocalPortChanges)
        val again = roundTrip(off.withPortChoice(true))
        assertTrue(again.allowLocalPortChanges && again.portChoiceExplicit)
        assertTrue(DurableOriginPolicy.permits(moved, again.origin, again.allowLocalPortChanges))
    }

    @Test fun `07 restarts do not change the value and the encoding is stable`() {
        for (state in listOf(paired(), paired().withPortChoice(false), paired().withPortChoice(true))) {
            val once = DurableStateCodec.encode(state)
            val twice = DurableStateCodec.encode(DurableStateCodec.decode(once))
            assertArrayEquals("Decoding is idempotent", once, twice)
            assertEquals(state.allowLocalPortChanges, DurableStateCodec.decode(twice).allowLocalPortChanges)
        }
    }

    @Test fun `08 update keeps policies, pairing and an explicit choice`() {
        val pair = DurablePair.create()
        val full = mapOf("org.example.transit" to AppContentPolicy(ContentLevel.ALL_STANDARD_CONTENT, true,
            contextFilters = setOf(ContextFilter.TRANSIT)))
        val state = DurableState(pair, base, full, true, true).withPortChoice(false)
        val restored = roundTrip(state)
        assertArrayEquals(DurableStateCodec.encode(state), DurableStateCodec.encode(restored))
        assertEquals(full, restored.policies); assertFalse(restored.allowLocalPortChanges); assertTrue(restored.portChoiceExplicit)
        // Without an explicit choice the older formats are still written, so a downgrade keeps reading the file.
        assertTrue(DurableStateCodec.encode(DurableState(pair, base, full, true, true).withPortDefault())
            .toString(Charsets.UTF_8).startsWith("EI-DURABLE-6\n"))
    }

    @Test fun `09 and 10 a legitimate port change authenticates with the default`() {
        val pair = DurablePair.create()
        val state = DurableState(pair, base, policies, true, true).withPortDefault()
        assertTrue(state.allowLocalPortChanges)
        val auth = DurableAuthenticator(pair, { 0L }, { state.origin }, { candidate ->
            DurableOriginPolicy.claimForChannel(candidate, state.origin, state.allowLocalPortChanges) { true }
        }, allowLocalPortChanges = state.allowLocalPortChanges)
        val client = randomId()
        val challenge = auth.hello(pair.id, client, moved, pair.requestProof(DurableProof.hello(pair.id, client, moved)))
        assertNotNull("Another port of the same local host with a valid proof", challenge)
        val stranger = randomId()
        assertNull("The proof stays mandatory", auth.hello(pair.id, stranger, moved, "0".repeat(64)))
        auth.close()
    }

    @Test fun `11 an unauthorised plugin, host or code is still refused`() {
        val state = DurableState(DurablePair.create(), base).withPortDefault()
        for (origin in listOf("http://localhost:4179", "http://203.0.113.20:4179", "https://127.0.0.1:4179", "https://hub.example.invalid"))
            assertFalse(origin, DurableOriginPolicy.permits(origin, state.origin, state.allowLocalPortChanges))
        val other = DurablePair.create()
        val auth = DurableAuthenticator(state.pair!!, { 0L }, { state.origin }, { true }, allowLocalPortChanges = true)
        val client = randomId()
        assertNull("A proof made with another pairing code", auth.hello(state.pair!!.id, client, moved,
            other.requestProof(DurableProof.hello(state.pair!!.id, client, moved))))
        auth.close()
    }

    @Test fun `12 invalid ports never qualify as a local port change`() {
        val state = DurableState(DurablePair.create(), base).withPortDefault()
        for (origin in listOf("http://127.0.0.1:80", "http://127.0.0.1:1023", "http://127.0.0.1:65536", "http://127.0.0.1:0", "http://127.0.0.1"))
            assertFalse(origin, DurableOriginPolicy.permits(origin, state.origin, state.allowLocalPortChanges))
        // A pin that does not support port changes keeps the option off, and the state stays valid.
        for (origin in listOf("null", "https://hub.example.invalid")) {
            val pinned = DurableState(DurablePair.create(), origin).withPortDefault()
            assertFalse(pinned.allowLocalPortChanges)
            assertArrayEquals(DurableStateCodec.encode(pinned), DurableStateCodec.encode(roundTrip(pinned)))
        }
    }

    @Test fun `13 Other and Official keep their own codes and the same default`() {
        for (official in listOf(false, true)) {
            val state = roundTrip(paired(official).withFirstOrigin(base))
            assertTrue(state.allowLocalPortChanges)
            assertEquals(official, state.pair!!.official)
            assertTrue(state.pair!!.pairingCode().startsWith(if (official) "EIO." else "EI1."))
        }
    }

    @Test fun `14 the normal connection on the pinned port is unchanged`() {
        for (choice in listOf<Boolean?>(null, false, true)) {
            val start = DurableState(DurablePair.create(), base, policies, true, true)
            val state = roundTrip(if (choice == null) start.withPortDefault() else start.withPortChoice(choice))
            assertTrue(DurableOriginPolicy.permits(base, state.origin, state.allowLocalPortChanges))
            assertEquals(DurableOriginKind.MATCHED, DurableOriginPolicy.classify(base, state.origin))
            assertEquals(policies, state.policies)
            assertTrue(state.observe && state.transmit)
        }
    }
}
