// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative.durable

import org.junit.Assert.*
import org.junit.Test
import java.net.Socket
import java.net.BindException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class DurableServerTest {
    private data class Response(val status: Int, val headers: Map<String, String>, val body: String)
    private fun request(server: DurableServer, target: String, headers: Map<String, String> = emptyMap(), method: String = "GET"): Response {
        return Socket("127.0.0.1", server.address.port).use { socket ->
            socket.soTimeout = 4000
            val all = mapOf("Host" to "127.0.0.1:${server.address.port}", "Origin" to "null") + headers
            val raw = "$method $target HTTP/1.1\r\n" + all.entries.joinToString("") { "${it.key}: ${it.value}\r\n" } + "\r\n"
            socket.getOutputStream().write(raw.toByteArray(Charsets.US_ASCII))
            val parts = socket.getInputStream().readBytes().toString(Charsets.UTF_8).split("\r\n\r\n", limit = 2)
            val head = parts[0].split("\r\n")
            Response(head[0].split(' ')[1].toInt(), head.drop(1).associate { it.substringBefore(':').lowercase() to it.substringAfter(':').trim() }, parts.getOrElse(1) { "" })
        }
    }
    @Test fun `one loopback owner hands the port to the other without accepting its pairing`() {
        val other = DurablePair.create()
        val official = DurablePair.create(official = true)
        fun open(pair: DurablePair, port: Int) =
            DurableServer.open(DurableAuthenticator(pair, { 0 }, { "null" }, { true }), { true }, { _, _ -> "{}" }, port)
        fun challenge(server: DurableServer, pair: DurablePair): Response {
            val client = randomId()
            return request(server, "/daily/v1/challenge", mapOf("X-EI-Peer" to pair.id, "X-EI-Client" to client,
                "X-EI-Proof" to pair.requestProof(DurableProof.hello(pair.id, client, "null"))))
        }
        val port = open(other, 0).use { owner ->
            val address = owner.address.port
            assertThrows(BindException::class.java) { open(official, address).close() }
            assertEquals(401, challenge(owner, official).status)
            assertEquals(200, challenge(owner, other).status)
            address
        }
        open(official, port).use { owner ->
            assertEquals(401, challenge(owner, other).status)
            assertEquals(200, challenge(owner, official).status)
        }
        open(other, port).use { owner -> assertEquals(200, challenge(owner, other).status) }
    }
    @Test fun `real loopback handshake authenticates snapshot and rejects replay`() {
        val pair = DurablePair.create(); val auth = DurableAuthenticator(pair, { 0 }, { "null" }, { true })
        val body = """{"test":"synthetic-only"}"""
        DurableServer.open(auth, { true }, { _, _ -> body }, 0).use { server ->
            assertEquals("127.0.0.1", server.address.address.hostAddress)
            val client = randomId()
            val base = mapOf("X-EI-Peer" to pair.id, "X-EI-Client" to client)
            val hello = request(server, "/daily/v1/challenge", base + ("X-EI-Proof" to pair.requestProof(DurableProof.hello(pair.id, client, "null"))))
            assertEquals(200, hello.status)
            val ticket = hello.body.split('.')
            assertEquals(3, ticket.size)
            assertTrue(equalProof(pair.responseProof(DurableProof.welcome(pair.id, client, "null", ticket[1], ticket[0])), ticket[2]))
            val headers = base + mapOf("X-EI-Nonce" to ticket[0], "X-EI-Instance" to ticket[1], "X-EI-Ack" to "0",
                "X-EI-Proof" to pair.requestProof(DurableProof.fetch(pair.id, client, "null", ticket[1], ticket[0], 0)))
            val received = request(server, "/daily/v1/snapshot", headers)
            assertEquals(200, received.status); assertEquals(body, received.body)
            assertTrue(equalProof(pair.responseProof(DurableProof.snapshot(pair.id, client, "null", ticket[1], ticket[0], body)), received.headers.getValue("x-ei-response-mac")))
            assertEquals("null", received.headers["access-control-allow-origin"])
            assertFalse((hello.body + received.body).contains(pair.pairingCode()))
            assertEquals(401, request(server, "/daily/v1/snapshot", headers).status)
            val stats = server.diagnostics()
            assertEquals(3, stats.connections); assertEquals(3, stats.requests)
            assertEquals(1, stats.challenges); assertEquals(2, stats.snapshots); assertEquals(1, stats.signed)
            assertEquals(DurableHttpResult.CHALLENGE_REJECTED, stats.result)
            assertEquals(401, stats.status)
        }
    }
    @Test fun `unsigned caller bad host origin routes and methods never receive content`() {
        val calls = AtomicInteger()
        DurableServer.open(DurableAuthenticator(DurablePair.create(), { 0 }, { "null" }, { true }), { true }, { _, _ -> calls.incrementAndGet(); "private-must-not-return" }, 0).use { server ->
            assertEquals(401, request(server, "/daily/v1/challenge").status)
            assertEquals(401, request(server, "/daily/v1/snapshot").status)
            assertEquals(403, request(server, "/daily/v1/challenge", mapOf("Origin" to "https://other.invalid")).status)
            assertEquals(403, request(server, "/daily/v1/challenge", mapOf("Host" to "localhost:${server.address.port}")).status)
            assertEquals(404, request(server, "/v1/sync").status)
            assertEquals(405, request(server, "/daily/v1/challenge", method = "POST").status)
            assertEquals(400, request(server, "/daily/v1/challenge", mapOf("Content-Length" to "1")).status)
            assertEquals(400, request(server, "/daily/v1/challenge", mapOf("Cookie" to "ignored")).status)
            assertEquals(0, calls.get())
        }
    }

    @Test fun `presentation is negotiated only on an authenticated snapshot and signed with the body`() {
        val pair = DurablePair.create()
        val auth = DurableAuthenticator(pair, { 0 }, { "null" }, { true })
        val reads = java.util.concurrent.CopyOnWriteArrayList<Int>()
        DurableServer.openVersioned(auth, { true }, { _, _, requested ->
            reads.add(requested)
            """{"protocol":$requested}"""
        }, 0).use { server ->
            val accept = mapOf("Accept" to DurableServer.PRIMARY_ACCEPT)
            assertEquals(401, request(server, "/daily/v1/snapshot", accept).status)
            assertTrue(reads.isEmpty())
            for (version in 1..3) {
                val client = randomId()
                val base = mapOf("X-EI-Peer" to pair.id, "X-EI-Client" to client)
                val hello = request(server, "/daily/v1/challenge",
                    base + ("X-EI-Proof" to pair.requestProof(DurableProof.hello(pair.id, client, "null"))))
                val (nonce, epoch) = hello.body.split('.')
                val headers = base + mapOf("X-EI-Nonce" to nonce, "X-EI-Instance" to epoch, "X-EI-Ack" to "0",
                    "X-EI-Proof" to pair.requestProof(DurableProof.fetch(pair.id, client, "null", epoch, nonce, 0)))
                val negotiation = when (version) {
                    2 -> mapOf("Accept" to DurableServer.PRESENTATION_ACCEPT)
                    3 -> accept
                    else -> emptyMap()
                }
                val response = request(server, "/daily/v1/snapshot", headers + negotiation)
                assertEquals(200, response.status)
                assertEquals("""{"protocol":$version}""", response.body)
                assertTrue(equalProof(pair.responseProof(DurableProof.snapshot(pair.id, client, "null", epoch, nonce, response.body)),
                    response.headers.getValue("x-ei-response-mac")))
            }
            assertEquals(listOf(1, 2, 3), reads)
        }
    }
    @Test fun `policy change during snapshot returns only the fresh payload under the same challenge`() {
        val pair = DurablePair.create()
        val auth = DurableAuthenticator(pair, { 0 }, { "null" }, { true })
        val calls = AtomicInteger()
        lateinit var server: DurableServer
        server = DurableServer.open(auth, { true }, { _, _ ->
            if (calls.getAndIncrement() == 0) {
                server.invalidateSnapshots()
                "old-expanded-text"
            } else "fresh-standard-text"
        }, 0)
        server.use {
            val client = randomId()
            val base = mapOf("X-EI-Peer" to pair.id, "X-EI-Client" to client)
            val hello = request(server, "/daily/v1/challenge", base +
                ("X-EI-Proof" to pair.requestProof(DurableProof.hello(pair.id, client, "null"))))
            assertEquals(200, hello.status)
            val (nonce, epoch) = hello.body.split('.')
            val response = request(server, "/daily/v1/snapshot", base + mapOf("X-EI-Nonce" to nonce,
                "X-EI-Instance" to epoch, "X-EI-Ack" to "0",
                "X-EI-Proof" to pair.requestProof(DurableProof.fetch(pair.id, client, "null", epoch, nonce, 0))))
            assertEquals(200, response.status)
            assertEquals("fresh-standard-text", response.body)
            assertEquals(epoch, response.headers["x-ei-instance"])
            assertTrue(equalProof(pair.responseProof(DurableProof.snapshot(pair.id, client, "null", epoch, nonce, response.body)),
                response.headers.getValue("x-ei-response-mac")))
            assertEquals(2, calls.get())
            assertEquals(1, server.served)
        }
    }
    @Test fun `diagnostics distinguish listening before events preflight origin auth and access failures without storing headers`() {
        val allowed = AtomicBoolean(true)
        DurableServer.open(DurableAuthenticator(DurablePair.create(), { 0 }, { "null" }, { true }), allowed::get, { _, _ -> "synthetic" }, 0).use { server ->
            assertTrue(server.running); assertEquals(DurableHttpStats(), server.diagnostics())
            val options = mapOf("Access-Control-Request-Method" to "GET", "Access-Control-Request-Headers" to "x-ei-client,x-ei-peer,x-ei-proof,x-ei-nonce,x-ei-instance,x-ei-ack")
            assertEquals(204, request(server, "/daily/v1/challenge", options, "OPTIONS").status)
            assertEquals(DurableHttpResult.PREFLIGHT_OK, server.diagnostics().result)
            assertEquals(1, server.diagnostics().preflights); assertEquals(0, server.diagnostics().signed)
            assertEquals(403, request(server, "/daily/v1/challenge", mapOf("Origin" to "https://synthetic-foreign.invalid")).status)
            assertEquals(DurableHttpResult.ORIGIN_CHANGED, server.diagnostics().result)
            assertEquals(401, request(server, "/daily/v1/challenge").status)
            assertEquals(DurableHttpResult.AUTH_REJECTED, server.diagnostics().result)
            allowed.set(false)
            assertEquals(503, request(server, "/daily/v1/challenge").status)
            val stats = server.diagnostics()
            assertEquals(DurableHttpResult.ACCESS_CLOSED, stats.result); assertEquals(503, stats.status)
            assertEquals(4, stats.connections); assertEquals(4, stats.requests); assertEquals(0, stats.signed)
            assertFalse(stats.toString().contains("synthetic-foreign")); assertFalse(stats.toString().contains("x-ei-"))
        }
    }
    @Test fun `diagnostics distinguish a socket with no complete HTTP request from an idle listener`() {
        DurableServer.open(DurableAuthenticator(DurablePair.create(), { 0 }, { "null" }, { true }), { true }, { _, _ -> "synthetic" }, 0).use { server ->
            Socket("127.0.0.1", server.address.port).use { socket ->
                socket.soTimeout = 4000; socket.shutdownOutput()
                assertTrue(socket.getInputStream().readBytes().toString(Charsets.US_ASCII).startsWith("HTTP/1.1 400"))
            }
            val stats = server.diagnostics()
            assertEquals(1, stats.connections); assertEquals(0, stats.requests)
            assertEquals(DurableHttpResult.REQUEST_INVALID, stats.result); assertEquals(400, stats.status)
        }
    }
    @Test fun `CORS preflight is fixed and cannot read data while consent is off`() {
        val allowed = AtomicBoolean(false); val calls = AtomicInteger()
        val auth = DurableAuthenticator(DurablePair.create(), { 0 }, { "null" }, { true })
        val server = DurableServer.open(auth, allowed::get, { _, _ -> calls.incrementAndGet(); "must-not-read" }, 0)
        server.use {
            val options = mapOf("Access-Control-Request-Method" to "GET", "Access-Control-Request-Headers" to "X-EI-Proof,X-EI-Peer")
            val response = request(server, "/daily/v1/challenge", options, "OPTIONS")
            assertEquals(204, response.status); assertEquals("null", response.headers["access-control-allow-origin"])
            assertNull(response.headers["access-control-allow-credentials"])
            assertEquals(403, request(server, "/daily/v1/challenge", options + ("Access-Control-Request-Headers" to "authorization"), "OPTIONS").status)
            assertEquals(503, request(server, "/daily/v1/challenge").status)
            assertEquals(0, calls.get())
        }
        assertFalse(server.running)
    }
}
