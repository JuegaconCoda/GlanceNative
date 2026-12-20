// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative.durable

import org.junit.Assert.*
import org.junit.Test
import java.net.Socket
import java.util.concurrent.atomic.AtomicInteger

/** Synthetic JVM loopback only; does not assert how Even App chooses its document origin. */
class DurableOriginPortRegressionTest {
    private data class Response(val status: Int, val headers: Map<String, String>, val body: String)
    private fun request(server: DurableServer, target: String, headers: Map<String, String>, method: String = "GET"): Response =
        Socket("127.0.0.1", server.address.port).use { socket ->
            socket.soTimeout = 4000
            val all = mapOf("Host" to "127.0.0.1:${server.address.port}") + headers
            val raw = "$method $target HTTP/1.1\r\n" + all.entries.joinToString("") { "${it.key}: ${it.value}\r\n" } + "\r\n"
            socket.getOutputStream().write(raw.toByteArray(Charsets.US_ASCII))
            val parts = socket.getInputStream().readBytes().toString(Charsets.UTF_8).split("\r\n\r\n", limit = 2)
            val head = parts[0].split("\r\n")
            Response(head[0].split(' ')[1].toInt(), head.drop(1).associate {
                it.substringBefore(':').lowercase() to it.substringAfter(':').trim()
            }, parts.getOrElse(1) { "" })
        }

    @Test fun `default exact origin pin blocks a fresh paired web opening if only its local port changes`() {
        val firstOrigin = "http://127.0.0.1:52123"
        val reopenedOrigin = "http://127.0.0.1:52124"
        val pair = DurablePair.create()
        var pinned: String? = null
        val auth = DurableAuthenticator(pair, { 0L }, { pinned }, { candidate ->
            if (pinned != null && pinned != candidate) false else { pinned = candidate; true }
        })
        val reads = AtomicInteger()
        val preflight = mapOf("Access-Control-Request-Method" to "GET",
            "Access-Control-Request-Headers" to "x-ei-peer,x-ei-client,x-ei-proof,x-ei-nonce,x-ei-instance,x-ei-ack")
        DurableServer.open(auth, { true }, { _, _ -> reads.incrementAndGet(); "synthetic-empty-snapshot" }, 0).use { server ->
            val initialOptions = request(server, "/daily/v1/challenge", preflight + ("Origin" to firstOrigin), "OPTIONS")
            assertEquals(204, initialOptions.status)
            assertNull("Unauthenticated preflight cannot establish the pin", pinned)
            val firstClient = randomId()
            val base = mapOf("Origin" to firstOrigin, "X-EI-Peer" to pair.id, "X-EI-Client" to firstClient)
            val hello = request(server, "/daily/v1/challenge", base +
                ("X-EI-Proof" to pair.requestProof(DurableProof.hello(pair.id, firstClient, firstOrigin))))
            assertEquals(200, hello.status)
            assertEquals(firstOrigin, pinned)
            val challenge = hello.body.split('.')
            val snapshot = request(server, "/daily/v1/snapshot", base + mapOf(
                "X-EI-Nonce" to challenge[0], "X-EI-Instance" to challenge[1], "X-EI-Ack" to "0",
                "X-EI-Proof" to pair.requestProof(DurableProof.fetch(pair.id, firstClient, firstOrigin, challenge[1], challenge[0], 0))))
            assertEquals(200, snapshot.status)
            assertEquals(1, reads.get())

            val reopenedOptions = request(server, "/daily/v1/challenge", preflight + ("Origin" to reopenedOrigin), "OPTIONS")
            assertEquals(403, reopenedOptions.status)
            assertNull(reopenedOptions.headers["access-control-allow-origin"])
            assertEquals(DurableHttpResult.ORIGIN_LOCAL_PORT_CHANGED, server.diagnostics().result)
            // Even a native caller bypassing browser preflight cannot use its correct key from B.
            val reopenedClient = randomId()
            val reopenedHello = request(server, "/daily/v1/challenge", mapOf(
                "Origin" to reopenedOrigin, "X-EI-Peer" to pair.id, "X-EI-Client" to reopenedClient,
                "X-EI-Proof" to pair.requestProof(DurableProof.hello(pair.id, reopenedClient, reopenedOrigin))))
            assertEquals(403, reopenedHello.status)
            assertEquals(firstOrigin, pinned)
            assertEquals(1, reads.get())
            assertEquals(1, server.diagnostics().signed)
        }
    }

    @Test fun `explicit local port mode authenticates the complete new origin without rewriting the original pin`() {
        for (host in listOf("127.0.0.1", "localhost")) {
            val pinned = "http://$host:52123"
            val reopened = "http://$host:52124"
            val pair = DurablePair.create()
            val auth = DurableAuthenticator(pair, { 0L }, { pinned }, {
                DurableOriginPolicy.permits(it, pinned, true)
            }, allowLocalPortChanges = true)
            val reads = AtomicInteger()
            DurableServer.open(auth, { true }, { _, _ -> reads.incrementAndGet(); "synthetic-empty-snapshot" }, 0).use { server ->
                val preflight = request(server, "/daily/v1/challenge", mapOf("Origin" to reopened,
                    "Access-Control-Request-Method" to "GET", "Access-Control-Request-Headers" to "x-ei-peer,x-ei-client,x-ei-proof"), "OPTIONS")
                assertEquals(204, preflight.status)
                assertEquals(reopened, preflight.headers["access-control-allow-origin"])
                assertNull(preflight.headers["access-control-allow-credentials"])
                assertEquals(0, reads.get())
                val client = randomId()
                val base = mapOf("Origin" to reopened, "X-EI-Peer" to pair.id, "X-EI-Client" to client)
                // Port compatibility never rewrites the origin included in either HMAC direction.
                assertEquals(401, request(server, "/daily/v1/challenge", base +
                    ("X-EI-Proof" to pair.requestProof(DurableProof.hello(pair.id, client, pinned)))).status)
                val hello = request(server, "/daily/v1/challenge", base +
                    ("X-EI-Proof" to pair.requestProof(DurableProof.hello(pair.id, client, reopened))))
                assertEquals(200, hello.status)
                val challenge = hello.body.split('.')
                assertTrue(equalProof(pair.responseProof(DurableProof.welcome(pair.id, client, reopened, challenge[1], challenge[0])), challenge[2]))
                assertFalse(equalProof(pair.responseProof(DurableProof.welcome(pair.id, client, pinned, challenge[1], challenge[0])), challenge[2]))
                val snapshotHeaders = base + mapOf("X-EI-Nonce" to challenge[0], "X-EI-Instance" to challenge[1], "X-EI-Ack" to "0")
                assertEquals(401, request(server, "/daily/v1/snapshot", snapshotHeaders +
                    ("X-EI-Proof" to pair.requestProof(DurableProof.fetch(pair.id, client, pinned, challenge[1], challenge[0], 0)))).status)
                val acceptedHeaders = snapshotHeaders +
                    ("X-EI-Proof" to pair.requestProof(DurableProof.fetch(pair.id, client, reopened, challenge[1], challenge[0], 0)))
                val snapshot = request(server, "/daily/v1/snapshot", acceptedHeaders)
                assertEquals(200, snapshot.status)
                val responseMac = snapshot.headers.getValue("x-ei-response-mac")
                assertTrue(equalProof(pair.responseProof(DurableProof.snapshot(pair.id, client, reopened, challenge[1], challenge[0], snapshot.body)), responseMac))
                assertFalse(equalProof(pair.responseProof(DurableProof.snapshot(pair.id, client, pinned, challenge[1], challenge[0], snapshot.body)), responseMac))
                assertEquals(401, request(server, "/daily/v1/snapshot", acceptedHeaders).status)
                assertEquals(1, reads.get())
                assertEquals(DurableOriginKind.MATCHED, auth.originKind(pinned))
                assertEquals(DurableOriginKind.LOCAL_PORT_CHANGED, auth.originKind(reopened))
            }
        }
    }

    @Test fun `local port mode rejects absent malformed cross host and unsupported scheme origins before content`() {
        val pinned = "http://127.0.0.1:52123"
        val pair = DurablePair.create()
        val auth = DurableAuthenticator(pair, { 0L }, { pinned }, { true }, allowLocalPortChanges = true)
        val origins = listOf(null, "", "file://", "*", "null", "https://127.0.0.1:52124", "http://localhost:52124",
            "http://127.0.0.2:52124", "http://127.1:52124", "http://127.0.0.1:1023", "http://127.0.0.1:65536",
            "http://127.0.0.1:052124", "http://127.0.0.1:52124/", "http://user@127.0.0.1:52124",
            "http://127.0.0.1:52124?q=1", "http://127.0.0.1:52124#fragment")
        DurableServer.open(auth, { true }, { _, _ -> error("Rejected origin cannot access content") }, 0).use { server ->
            for (origin in origins) {
                val originHeader = origin?.let { mapOf("Origin" to it) } ?: emptyMap()
                val response = request(server, "/daily/v1/challenge", originHeader + mapOf(
                    "Access-Control-Request-Method" to "GET", "Access-Control-Request-Headers" to "x-ei-proof"), "OPTIONS")
                assertEquals(403, response.status)
                assertNull(response.headers["access-control-allow-origin"])
                val expected = when (auth.originKind(origin)) {
                    DurableOriginKind.MISSING -> DurableHttpResult.ORIGIN_MISSING
                    DurableOriginKind.INVALID -> DurableHttpResult.ORIGIN_INVALID
                    else -> DurableHttpResult.ORIGIN_CHANGED
                }
                assertEquals(expected, server.diagnostics().result)
            }
            assertEquals(0, server.diagnostics().signed)
        }
    }
}
