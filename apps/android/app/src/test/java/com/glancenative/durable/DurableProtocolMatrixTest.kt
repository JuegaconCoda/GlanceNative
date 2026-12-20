// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative.durable

import com.glancenative.content.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit

/**
 * Characterizes the protocol 1-14 window (13 = 12 + presentation.locale/clock, 19E.1; 14 = 13 whose design may name the exit,
 * roundabout and merge glyphs, 19E.4) as the Android side implements it today
 * (the plugin side is apps/even-hub/test/protocol-compatibility.test.ts).
 * It does not retire or add versions. All data is synthetic.
 */
class DurableProtocolMatrixTest {
    private data class Response(val status: Int, val body: String)
    private fun get(server: DurableServer, target: String, headers: Map<String, String>): Response =
        Socket("127.0.0.1", server.address.port).use { socket ->
            socket.soTimeout = 4000
            val all = mapOf("Host" to "127.0.0.1:${server.address.port}", "Origin" to "null") + headers
            socket.getOutputStream().write(("GET $target HTTP/1.1\r\n" + all.entries.joinToString("") { "${it.key}: ${it.value}\r\n" } + "\r\n").toByteArray(Charsets.US_ASCII))
            val parts = socket.getInputStream().readBytes().toString(Charsets.UTF_8).split("\r\n\r\n", limit = 2)
            Response(parts[0].split("\r\n")[0].split(' ')[1].toInt(), parts.getOrElse(1) { "" })
        }

    /** One fresh authenticated challenge + snapshot request, offering [accept] (or no Accept header at all). */
    private fun snapshot(server: DurableServer, pair: DurablePair, accept: String?): Response {
        val client = randomId(); val base = mapOf("X-EI-Peer" to pair.id, "X-EI-Client" to client)
        val hello = get(server, "/daily/v1/challenge", base + ("X-EI-Proof" to pair.requestProof(DurableProof.hello(pair.id, client, "null"))))
        assertEquals(200, hello.status)
        val (nonce, epoch) = hello.body.split('.')
        val headers = base + mapOf("X-EI-Nonce" to nonce, "X-EI-Instance" to epoch, "X-EI-Ack" to "0",
            "X-EI-Proof" to pair.requestProof(DurableProof.fetch(pair.id, client, "null", epoch, nonce, 0)))
        return get(server, "/daily/v1/snapshot", if (accept == null) headers else headers + ("Accept" to accept))
    }

    @Test fun `Accept negotiates exactly versions 1 to 14 and every other value falls back to protocol 1`() {
        val pair = DurablePair.create()
        val reads = CopyOnWriteArrayList<Int>()
        DurableServer.openVersioned(DurableAuthenticator(pair, { 0 }, { "null" }, { true }), { true }, { _, _, requested ->
            reads.add(requested); """{"protocol":$requested}"""
        }, 0).use { server ->
            for (version in 2..14) assertEquals("""{"protocol":$version}""", snapshot(server, pair, "application/json; ei-presentation=$version").body)
            // Unknown, malformed or differently spelled values are not interpreted as a newer or older version.
            val fallbacks = listOf(null, "application/json", "application/json; ei-presentation=1", "application/json; ei-presentation=0",
                "application/json; ei-presentation=15", "application/json; ei-presentation=014", "application/json; ei-presentation=04", "Application/JSON; ei-presentation=10", "application/json;ei-presentation=10", "text/plain", "*/*")
            for (accept in fallbacks) assertEquals("Accept=$accept", """{"protocol":1}""", snapshot(server, pair, accept).body)
            assertEquals((2..14).toList() + List(fallbacks.size) { 1 }, reads.toList())
        }
    }

    @Test fun `every protocol the Android side can project is accepted by the production receiver parser`() {
        var now = 100L
        val workout = "org.example.workout"; val chat = "org.example.chat"
        val policy = AppContentPolicy(ContentLevel.ALL_STANDARD_CONTENT, true)
        val session = LocalContentSession(mapOf(workout to policy.copy(pinned = true), chat to policy), true, { now }, { now },
            habitual = true, mainMode = MainDisplayMode.AUTOMATIC)
        fun emit(source: String, key: String, title: String) {
            now++
            session.receive(source, false, true, { key }, { object : ContentInput {
                override fun contains(field: ContentField) = field == ContentField.TITLE
                override fun read(field: ContentField) = title
                override fun times() = ContentTimes()
                override fun category(): String? = "workout".takeIf { source == workout }
            } }, { now })
        }
        emit(workout, "w1", "Ejercicio: Sentadilla de prueba"); emit(chat, "c1", "Mensaje sintético")
        val epoch = "a".repeat(32)
        val rows = (1..14).map { protocol ->
            val projected = projectDurableSnapshot(session, epoch, 0, false, protocol, 61,
                appLabel = { frame -> "App ${frame.alias}" }, design = null,
                environment = com.glancenative.PresentationEnvironment.of("en", false))
            assertTrue("v$protocol must project while a session is live", projected != null)
            val body = checkNotNull(projected).body
            assertTrue("v$protocol stays below the 16000-byte wire limit", body.toByteArray(Charsets.UTF_8).size <= 16000)
            assertTrue("v$protocol declares itself", body.startsWith("""{"protocol":$protocol,"""))
            protocol to body
        }
        // The same session projected at a lower version never carries fields that belong to a newer one.
        for ((protocol, body) in rows) {
            assertEquals("v$protocol presentation", protocol >= 2, body.contains("\"presentation\":"))
            assertEquals("v$protocol contexts", protocol >= 5, body.contains("\"contexts\":"))
            assertEquals("v$protocol icons", protocol >= 6, body.contains("\"icons\":"))
            assertEquals("v$protocol labels", protocol >= 8, body.contains("\"labels\":"))
            assertEquals("v$protocol design", protocol >= 10, body.contains("\"design\":"))
            // Case E: a plugin up to 0.1.18 asks for 12 at most and must never see the 19E.1 fields.
            assertEquals("v$protocol locale", protocol >= 13, body.contains("\"locale\":"))
            assertEquals("v$protocol clock", protocol >= 13, body.contains("\"clock\":"))
        }
        val v13 = rows.first { it.first == 13 }.second
        assertTrue(v13.substringAfter("\"presentation\":").take(400), v13.contains(",\"locale\":\"en\",\"clock\":\"12\"}"))
        val root = File(checkNotNull(System.getProperty("ei.repoRoot")))
        val file = File.createTempFile("ei-protocol-matrix", ".json").apply { deleteOnExit() }
        file.writeText(rows.joinToString(",", "[", "]") { (protocol, body) ->
            """{"protocol":$protocol,"body":"${body.replace("\\", "\\\\").replace("\"", "\\\"")}"}""" })
        val process = ProcessBuilder("node", "--import", "tsx", File(root, "apps/even-hub/test/protocol-matrix-check.ts").absolutePath, file.absolutePath)
            .directory(root).redirectErrorStream(true).start()
        if (!process.waitFor(30, TimeUnit.SECONDS)) { process.destroyForcibly(); fail("Receiver parser check exceeded its deadline") }
        val output = process.inputStream.bufferedReader().readText().take(4000)
        assertEquals(output, 0, process.exitValue())
        for (protocol in 1..14) assertTrue("missing PASS for v$protocol in: $output", output.contains("PASS: v$protocol "))
        assertFalse(output.contains("Sentadilla"))
        session.close()
    }
}
