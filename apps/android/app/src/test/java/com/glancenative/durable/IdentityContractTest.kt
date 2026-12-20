// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative.durable

import com.glancenative.content.AppContentPolicy
import com.glancenative.content.ContentLevel
import com.glancenative.content.MainDisplayMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Characterization of the CURRENT identity contract on the Android side (phase 18.5B-4C, group 1).
 * Every literal is an immutable external contract. Synthetic vector only; no real pairing or key is used.
 * These tests use no Android Context, so the store's own constants are pinned by the group-4 tests instead.
 */
class IdentityContractTest {
    private val request = "01".repeat(32)
    private val response = "02".repeat(32)
    private val otherId = "f818afd37a6dc3bc92fb447310112770"
    private val officialId = "9357658d2da49391dc95126ee77bcf48"
    private val otherCode = "EI1.$otherId.$request.$response"
    private val officialCode = "EIO.$officialId.$request.$response"

    @Test fun `pairing codes of both families parse to the documented ids and print back unchanged`() {
        val other = DurablePair.parse(otherCode); val official = DurablePair.parse(officialCode)
        assertFalse(other.official); assertTrue(official.official)
        assertEquals(otherId, other.id); assertEquals(officialId, official.id)
        assertEquals(otherCode, other.pairingCode()); assertEquals(officialCode, official.pairingCode())
    }

    @Test fun `a code with the other family's derived id or another prefix is invalid`() {
        for (bad in listOf("EI1.$officialId.$request.$response", "EIO.$otherId.$request.$response", "EI2.$otherId.$request.$response",
            "ei1.$otherId.$request.$response", "$otherCode ", "", "EI1", "EI1.$otherId.$request.$request"))
            assertThrows(bad, IllegalArgumentException::class.java) { DurablePair.parse(bad) }
    }

    @Test fun `generated pairings carry the family prefix and a self-consistent id`() {
        repeat(3) {
            val other = DurablePair.create(); val official = DurablePair.create(official = true)
            assertTrue(other.pairingCode().startsWith("EI1.")); assertTrue(official.pairingCode().startsWith("EIO."))
            assertEquals(other.id, DurablePair.parse(other.pairingCode()).id); assertEquals(official.id, DurablePair.parse(official.pairingCode()).id)
            assertTrue(DurablePair.parse(official.pairingCode()).official); assertFalse(DurablePair.parse(other.pairingCode()).official)
        }
        assertFalse("create() defaults to the non-official family", DurablePair.create().official)
    }

    @Test fun `the persisted state text of a saved pairing is byte-for-byte the current format for both families`() {
        val policy = AppContentPolicy(ContentLevel.TITLE_AND_TEXT, transmit = true)
        for ((pair, code) in listOf(DurablePair.parse(otherCode) to otherCode, DurablePair.parse(officialCode) to officialCode)) {
            val state = DurableState(pair = pair, policies = mapOf("org.example.chat" to policy), observe = true, transmit = true,
                mainMode = MainDisplayMode.AUTOMATIC)
            val encoded = DurableStateCodec.encode(state).toString(Charsets.UTF_8)
            assertEquals("EI-DURABLE-3\n$code\n-\n1:1:0\norg.example.chat:${ContentLevel.TITLE_AND_TEXT.ordinal}:1:0\n", encoded)
            val decoded = DurableStateCodec.decode(encoded.toByteArray(Charsets.UTF_8))
            assertEquals(pair.official, decoded.pair?.official); assertEquals(code, decoded.pair?.pairingCode())
        }
    }
}
