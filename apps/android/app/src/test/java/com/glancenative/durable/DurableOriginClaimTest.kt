// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative.durable

import org.junit.Assert.*
import org.junit.Test

class DurableOriginClaimTest {
    @Test fun `repeated authenticated local ports use the active policy without reading encrypted storage`() {
        val pair = DurablePair.create()
        val pin = "http://127.0.0.1:48123"
        var now = 0L
        var storageClaims = 0
        val auth = DurableAuthenticator(pair, { now }, { pin }, { candidate ->
            DurableOriginPolicy.claimForChannel(candidate, pin, true) { storageClaims++; true }
        }, allowLocalPortChanges = true)
        repeat(300) { index ->
            now += 1_100
            val origin = "http://127.0.0.1:${49234 + index % 2}"
            val client = randomId()
            val challenge = checkNotNull(auth.hello(pair.id, client, origin,
                pair.requestProof(DurableProof.hello(pair.id, client, origin))))
            assertTrue(auth.consume(pair.id, client, origin, challenge.nonce, challenge.epoch, 0,
                pair.requestProof(DurableProof.fetch(pair.id, client, origin, challenge.epoch, challenge.nonce, 0))))
            val body = "synthetic-empty"
            assertTrue(equalProof(pair.responseProof(DurableProof.snapshot(pair.id, client, origin, challenge.epoch, challenge.nonce, body)),
                auth.response(client, origin, challenge.nonce, body)))
        }
        assertEquals("An admitted port must not reopen encrypted storage on every poll", 0, storageClaims)
        assertEquals(DurableOriginKind.MATCHED, auth.originKind(pin))
        auth.close()
    }

    @Test fun `only the first authenticated origin is persisted and a failed claim is not cached`() {
        val pair = DurablePair.create()
        val origin = "http://127.0.0.1:48123"
        var pin: String? = null
        var storageClaims = 0
        var maySave = false
        val auth = DurableAuthenticator(pair, { 0L }, { pin }, { candidate ->
            val accepted = DurableOriginPolicy.claimForChannel(candidate, pin, false) { storageClaims++; maySave }
            if (accepted && pin == null) pin = candidate
            accepted
        })
        fun hello(valid: Boolean = true): DurableChallenge? {
            val client = randomId()
            return auth.hello(pair.id, client, origin, if (valid) pair.requestProof(DurableProof.hello(pair.id, client, origin)) else "0".repeat(64))
        }
        assertNull(hello(false)); assertEquals(0, storageClaims); assertNull(pin)
        assertNull(hello()); assertEquals(1, storageClaims); assertNull(pin)
        maySave = true
        assertNotNull(hello()); assertEquals(2, storageClaims); assertEquals(origin, pin)
        repeat(4) { assertNotNull(hello()) }
        assertEquals(2, storageClaims)
        auth.close()
    }

    @Test fun `cached origin policy never grants another host or survives channel revocation`() {
        val pair = DurablePair.create()
        val pin = "http://127.0.0.1:48123"
        val changed = "http://127.0.0.1:49234"
        var storageClaims = 0
        val auth = DurableAuthenticator(pair, { 0L }, { pin }, { candidate ->
            DurableOriginPolicy.claimForChannel(candidate, pin, true) { storageClaims++; true }
        }, allowLocalPortChanges = true)
        fun hello(target: DurableAuthenticator, origin: String, valid: Boolean = true): DurableChallenge? {
            val client = randomId()
            return target.hello(pair.id, client, origin, if (valid) pair.requestProof(DurableProof.hello(pair.id, client, origin)) else "0".repeat(64))
        }
        assertNull(hello(auth, changed, false))
        for (origin in listOf("http://localhost:49234", "https://127.0.0.1:49234", "null", "http://127.0.0.1:49234/")) {
            assertFalse(DurableOriginPolicy.claimForChannel(origin, pin, true) { error("No storage fallback for a rejected origin") })
            assertNull(hello(auth, origin))
        }
        assertNotNull(hello(auth, changed))
        auth.close()
        assertNull(hello(auth, changed))
        val strict = DurableAuthenticator(pair, { 0L }, { pin }, { candidate ->
            DurableOriginPolicy.claimForChannel(candidate, pin, false) { storageClaims++; true }
        })
        assertNull(hello(strict, changed)); assertNotNull(hello(strict, pin))
        strict.close()
        assertEquals(0, storageClaims)
    }
}
