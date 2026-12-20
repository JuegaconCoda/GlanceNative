// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative.durable

import org.junit.Assert.*
import org.junit.Test
import java.net.Socket
import java.util.concurrent.atomic.AtomicLong

/** Synthetic JVM loopback only: interrupted clients must not turn backpressure into bad credentials. */
class DurableReconnectRegressionTest {
    private data class Response(val status: Int, val body: String)
    private fun request(server: DurableServer, headers: Map<String, String>): Response =
        Socket("127.0.0.1", server.address.port).use { socket ->
            socket.soTimeout = 4000
            val all = mapOf("Host" to "127.0.0.1:${server.address.port}", "Origin" to "null") + headers
            val raw = "GET /daily/v1/challenge HTTP/1.1\r\n" +
                all.entries.joinToString("") { "${it.key}: ${it.value}\r\n" } + "\r\n"
            socket.getOutputStream().write(raw.toByteArray(Charsets.US_ASCII))
            val parts = socket.getInputStream().readBytes().toString(Charsets.UTF_8).split("\r\n\r\n", limit = 2)
            Response(parts[0].substringBefore("\r\n").split(' ')[1].toInt(), parts.getOrElse(1) { "" })
        }
    private fun headers(pair: DurablePair, client: String = randomId(), proof: String? = null) = mapOf(
        "X-EI-Peer" to pair.id, "X-EI-Client" to client,
        "X-EI-Proof" to (proof ?: pair.requestProof(DurableProof.hello(pair.id, client, "null"))),
    )

    @Test fun `abandoned challenges return retryable backpressure instead of rejecting a valid reconnect identity`() {
        val pair = DurablePair.create()
        val auth = DurableAuthenticator(pair, { 0L }, { "null" }, { true })
        DurableServer.open(auth, { true }, { _, _ -> error("Challenge cannot expose content") }, 0).use { server ->
            repeat(16) { assertEquals(200, request(server, headers(pair)).status) }
            val blocked = request(server, headers(pair))
            assertEquals("A valid reconnect hit the pending limit, not an authentication error", 429, blocked.status)
            assertTrue(blocked.body.isEmpty())
        }
    }

    @Test fun `consumed client replay cache pressure is retryable and releases after its bounded lifetime`() {
        val clock = AtomicLong(0)
        val pair = DurablePair.create()
        val auth = DurableAuthenticator(pair, clock::get, { "null" }, { true })
        repeat(64) {
            val client = randomId()
            val challenge = auth.hello(pair.id, client, "null", pair.requestProof(DurableProof.hello(pair.id, client, "null")))!!
            assertTrue(auth.consume(pair.id, client, "null", challenge.nonce, challenge.epoch, 0,
                pair.requestProof(DurableProof.fetch(pair.id, client, "null", challenge.epoch, challenge.nonce, 0))))
        }
        DurableServer.open(auth, { true }, { _, _ -> error("Challenge cannot expose content") }, 0).use { server ->
            val blocked = request(server, headers(pair))
            clock.set(60_000)
            assertEquals(200, request(server, headers(pair)).status)
            assertEquals("Full replay cache must not label the paired client unauthorized", 429, blocked.status)
        }
    }

    @Test fun `full capacity still rejects invalid keys and origins before reporting backpressure`() {
        val pair = DurablePair.create()
        val auth = DurableAuthenticator(pair, { 0L }, { "null" }, { true })
        DurableServer.open(auth, { true }, { _, _ -> error("Challenge cannot expose content") }, 0).use { server ->
            repeat(16) { assertEquals(200, request(server, headers(pair)).status) }
            assertEquals(401, request(server, headers(pair, proof = "0".repeat(64))).status)
            assertEquals(DurableHttpResult.AUTH_REJECTED, server.diagnostics().result)
            assertEquals(403, request(server, headers(pair) + ("Origin" to "https://foreign.synthetic.invalid")).status)
            assertEquals(DurableHttpResult.ORIGIN_CHANGED, server.diagnostics().result)
            assertEquals(429, request(server, headers(pair)).status)
        }
    }

    @Test fun `expired abandoned challenges free capacity while old challenge proofs remain unusable`() {
        val clock = AtomicLong(0)
        val pair = DurablePair.create()
        val auth = DurableAuthenticator(pair, clock::get, { "null" }, { true })
        val oldClient = randomId()
        val old = auth.hello(pair.id, oldClient, "null", pair.requestProof(DurableProof.hello(pair.id, oldClient, "null")))!!
        repeat(15) {
            val client = randomId()
            assertNotNull(auth.hello(pair.id, client, "null", pair.requestProof(DurableProof.hello(pair.id, client, "null"))))
        }
        DurableServer.open(auth, { true }, { _, _ -> error("Challenge cannot expose content") }, 0).use { server ->
            val blocked = request(server, headers(pair))
            clock.set(15_000)
            assertEquals(200, request(server, headers(pair)).status)
            assertFalse(auth.consume(pair.id, oldClient, "null", old.nonce, old.epoch, 0,
                pair.requestProof(DurableProof.fetch(pair.id, oldClient, "null", old.epoch, old.nonce, 0))))
            assertEquals(429, blocked.status)
        }
    }
}
