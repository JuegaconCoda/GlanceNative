// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative.durable

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class DurablePairTest {
    private val v = File(System.getProperty("ei.repoRoot"), "apps/even-hub/test/fixtures/durable-auth-v1.tsv")
        .readLines().filter { it.isNotBlank() && !it.startsWith('#') }.associate { it.split('\t', limit = 2).let { p -> p[0] to p[1] } }
    private fun f(k: String) = v.getValue(k)
    private val pair get() = DurablePair.parse("EI1.${f("id")}.${f("request")}.${f("response")}")
    @Test fun `native HMAC messages match the shared TypeScript vector`() {
        val p = pair
        assertEquals(f("helloMac"), p.requestProof(DurableProof.hello(p.id, f("client"), f("origin"))))
        assertEquals(f("welcomeMac"), p.responseProof(DurableProof.welcome(p.id, f("client"), f("origin"), f("epoch"), f("nonce"))))
        assertEquals(f("fetchMac"), p.requestProof(DurableProof.fetch(p.id, f("client"), f("origin"), f("epoch"), f("nonce"), 7)))
        assertEquals(f("snapshotMac"), p.responseProof(DurableProof.snapshot(p.id, f("client"), f("origin"), f("epoch"), f("nonce"), f("body"))))
        assertFalse(p.toString().contains(f("request")))
    }
    @Test fun `pairing survives serialization but corruption and equal keys fail`() {
        val created = DurablePair.create()
        assertEquals(created.id, DurablePair.parse(created.pairingCode()).id)
        for (invalid in listOf("", pair.pairingCode() + " ", pair.pairingCode().replace(f("id"), "0".repeat(32)), "EI1.${f("id")}.${f("request")}.${f("request")}")) {
            assertThrows(IllegalArgumentException::class.java) { DurablePair.parse(invalid) }
        }
    }
    @Test fun `challenge requires key origin and a fresh client nonce then consumes only once`() {
        var origin: String? = null
        val p = pair
        val auth = DurableAuthenticator(p, { 0 }, { origin }, { candidate -> if (origin != null && origin != candidate) false else { origin = candidate; true } })
        assertNull(auth.hello(p.id, f("client"), "null", "0".repeat(64)))
        assertNull(origin)
        val challenge = auth.hello(p.id, f("client"), "null", f("helloMac"))!!
        assertEquals("null", origin)
        assertNull(auth.hello(p.id, f("client"), "null", f("helloMac")))
        val proof = p.requestProof(DurableProof.fetch(p.id, f("client"), "null", auth.epoch, challenge.nonce, 0))
        assertFalse(auth.consume(p.id, f("client"), "https://other.invalid", challenge.nonce, auth.epoch, 0, proof))
        assertFalse(auth.consume(p.id, f("client"), "null", challenge.nonce, auth.epoch, 1, proof))
        assertTrue(auth.consume(p.id, f("client"), "null", challenge.nonce, auth.epoch, 0, proof))
        assertFalse(auth.consume(p.id, f("client"), "null", challenge.nonce, auth.epoch, 0, proof))
    }
    @Test fun `reboot expiry backwards time and revoke invalidate previous challenges`() {
        var now = 0L
        val p = pair
        fun server() = DurableAuthenticator(p, { now }, { "null" }, { true })
        val old = server(); val challenge = old.hello(p.id, f("client"), "null", f("helloMac"))!!
        val proof = p.requestProof(DurableProof.fetch(p.id, f("client"), "null", old.epoch, challenge.nonce, 0))
        assertFalse(server().consume(p.id, f("client"), "null", challenge.nonce, old.epoch, 0, proof))
        now = 15_000
        assertFalse(old.consume(p.id, f("client"), "null", challenge.nonce, old.epoch, 0, proof))
        now = 0
        assertNull(old.hello(p.id, randomId(), "null", "0".repeat(64)))
        val revoked = server(); revoked.close()
        assertNull(revoked.hello(p.id, f("client"), "null", f("helloMac")))
    }
    @Test fun `origins are serialized origins only and response MAC detects changed body`() {
        for (good in listOf("null", "https://hub.evenrealities.com", "http://127.0.0.1:4178")) assertTrue(DurableProof.validOrigin(good))
        for (bad in listOf("*", "https://host/", "https://user@host", "https://host?q=1", "https://host#x", "null\nX:1", "http://host:99999")) assertFalse(DurableProof.validOrigin(bad))
        val p = pair
        assertFalse(equalProof(f("snapshotMac"), p.responseProof(DurableProof.snapshot(p.id, f("client"), "null", f("epoch"), f("nonce"), "changed"))))
    }
}
