// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative.durable

import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/** Signed endpoint only. No assets, arbitrary routes, cookies, outbound connections or raw logging. */
internal class DurableServer private constructor(
    private val auth: DurableAuthenticator, private val allowed: () -> Boolean,
    private val snapshot: (epoch: String, ack: Long, protocol: Int) -> String?,
) : Closeable {
    companion object {
        const val PREFIX = "/daily/v1/"
        const val PRESENTATION_ACCEPT = "application/json; ei-presentation=2"
        const val PRIMARY_ACCEPT = "application/json; ei-presentation=3"
        const val MULTIPAGE_ACCEPT = "application/json; ei-presentation=4"
        const val CONTEXT_ACCEPT = "application/json; ei-presentation=5"
        const val ICON_ACCEPT = "application/json; ei-presentation=6"
        const val CONTEXT_ICON_ACCEPT = "application/json; ei-presentation=7"
        private val requestHeaders = setOf("x-ei-peer", "x-ei-client", "x-ei-proof", "x-ei-nonce", "x-ei-instance", "x-ei-ack")
        fun open(auth: DurableAuthenticator, allowed: () -> Boolean, snapshot: (String, Long) -> String?, port: Int = 4179): DurableServer {
            return openVersioned(auth, allowed, { epoch, ack, _ -> snapshot(epoch, ack) }, port)
        }
        fun openVersioned(auth: DurableAuthenticator, allowed: () -> Boolean,
            snapshot: (String, Long, Int) -> String?, port: Int = 4179): DurableServer {
            val server = DurableServer(auth, allowed, snapshot)
            try { server.start(port); return server } catch (failure: Exception) { server.close(); throw failure }
        }
    }
    private val open = AtomicBoolean(true)
    private val listener = ServerSocket()
    private val clients = ConcurrentHashMap.newKeySet<Socket>()
    private val deadlines = Executors.newSingleThreadScheduledExecutor { task -> Thread(task, "ei-durable-deadlines").apply { isDaemon = true } }
    private val workers = ThreadPoolExecutor(0, 4, 5, TimeUnit.SECONDS, SynchronousQueue(), { task -> Thread(task, "ei-durable-http").apply { isDaemon = true } })
    private val accepted = AtomicInteger()
    private val denied = AtomicInteger()
    private val health = DurableHttpDiagnostics()
    @Volatile private var snapshotPolicyRevision = 0L
    val running get() = open.get() && listener.isBound && !listener.isClosed
    val address get() = listener.localSocketAddress as InetSocketAddress
    val served get() = accepted.get()
    val rejected get() = denied.get()
    fun diagnostics() = health.snapshot()
    fun receivingRecently() = running && health.receivingRecently()
    @Synchronized fun invalidateSnapshots() { snapshotPolicyRevision++ }
    private fun start(port: Int) {
        require(port in 0..65535)
        // Rebind after the prior channel closes, even while its accepted sockets are in TIME_WAIT.
        // SO_REUSEPORT is never enabled: two Android listeners cannot own the same endpoint.
        listener.reuseAddress = true
        listener.bind(InetSocketAddress(InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)), port), 4)
        check(listener.inetAddress.hostAddress == "127.0.0.1")
        Thread({
            while (running) {
                val socket = try { listener.accept() } catch (_: Exception) { if (open.get()) close(); break }
                if (!running) { socket.close(); break }
                health.connected()
                clients.add(socket)
                try { workers.execute {
                    var deadline: java.util.concurrent.ScheduledFuture<*>? = null
                    try {
                        deadline = deadlines.schedule({ runCatching { socket.close() } }, 2500, TimeUnit.MILLISECONDS)
                        socket.use(::serve)
                    } catch (_: Exception) { health.completed(0, DurableHttpResult.IO_FAILED) }
                    finally { deadline?.cancel(false); clients.remove(socket); runCatching { socket.close() } }
                } } catch (_: RejectedExecutionException) { clients.remove(socket); socket.close(); denied.incrementAndGet(); health.completed(0, DurableHttpResult.BUSY) }
            }
        }, "ei-durable-listen").apply { isDaemon = true; start() }
    }
    private class BadRequest(val status: Int) : Exception()
    private class Request(val method: String, val target: String, val headers: Map<String, String>)
    private fun request(socket: Socket): Request {
        socket.soTimeout = 1500
        val bytes = ByteArrayOutputStream(); val input = socket.getInputStream(); var end = 0
        while (end != 0x0d0a0d0a) {
            val byte = input.read()
            if (byte < 0 || byte < 32 && byte !in listOf(9, 10, 13) || byte > 126) throw BadRequest(400)
            bytes.write(byte); if (bytes.size() > 4096) throw BadRequest(431)
            end = (end shl 8) or byte
        }
        val lines = bytes.toString("US-ASCII").dropLast(4).split("\r\n")
        if (lines.size > 33 || lines.any { '\r' in it || '\n' in it }) throw BadRequest(431)
        val first = lines[0].split(' ')
        if (first.size != 3 || first[2] != "HTTP/1.1" || !Regex("^[A-Z]{1,12}$").matches(first[0])) throw BadRequest(400)
        val headers = linkedMapOf<String, String>()
        for (line in lines.drop(1)) {
            val colon = line.indexOf(':'); if (colon < 1) throw BadRequest(400)
            val name = line.take(colon).lowercase(Locale.ROOT)
            if (!Regex("^[a-z0-9-]{1,64}$").matches(name) || name in headers) throw BadRequest(400)
            headers[name] = line.substring(colon + 1).trim(' ', '\t')
        }
        if (headers.containsKey("transfer-encoding") || headers.containsKey("upgrade") || headers.containsKey("cookie") ||
            headers["content-length"]?.let { it != "0" } == true) throw BadRequest(400)
        return Request(first[0], first[1], headers)
    }
    private fun serve(socket: Socket) {
        val req = try { request(socket) } catch (failure: BadRequest) { reply(socket, failure.status); return }
        health.requested(when {
            req.method == "OPTIONS" -> DurableHttpPhase.PREFLIGHT
            req.target == PREFIX + "challenge" -> DurableHttpPhase.CHALLENGE
            req.target == PREFIX + "snapshot" -> DurableHttpPhase.SNAPSHOT
            else -> DurableHttpPhase.OTHER
        })
        val h = req.headers
        if (h["host"] != "127.0.0.1:${address.port}") { reply(socket, 403, result = DurableHttpResult.HOST_REJECTED); return }
        if (req.target !in setOf(PREFIX + "challenge", PREFIX + "snapshot")) { reply(socket, 404, result = DurableHttpResult.ROUTE_REJECTED); return }
        val origin = h["origin"]
        val originDecision = auth.originDecision(origin)
        if (!originDecision.permitted) {
            val rejected = when (originDecision.kind) {
                DurableOriginKind.MISSING -> DurableHttpResult.ORIGIN_MISSING
                DurableOriginKind.INVALID -> DurableHttpResult.ORIGIN_INVALID
                DurableOriginKind.LOCAL_PORT_CHANGED -> DurableHttpResult.ORIGIN_LOCAL_PORT_CHANGED
                else -> DurableHttpResult.ORIGIN_CHANGED
            }
            reply(socket, 403, result = rejected); return
        }
        checkNotNull(origin)
        val cors = mapOf("Access-Control-Allow-Origin" to origin, "Vary" to "Origin", "Access-Control-Expose-Headers" to "X-EI-Response-Mac,X-EI-Instance")
        if (req.method == "OPTIONS") {
            val requested = h["access-control-request-headers"].orEmpty().lowercase(Locale.ROOT).split(',').map(String::trim).filter(String::isNotEmpty)
            if (h["access-control-request-method"] != "GET" || requested.any { it !in requestHeaders }) { reply(socket, 403, result = DurableHttpResult.PREFLIGHT_REJECTED); return }
            reply(socket, 204, headers = cors + mapOf("Access-Control-Allow-Methods" to "GET", "Access-Control-Allow-Headers" to requestHeaders.joinToString(","), "Access-Control-Max-Age" to "0"), result = DurableHttpResult.PREFLIGHT_OK); return
        }
        if (req.method != "GET") { reply(socket, 405, headers = cors, result = DurableHttpResult.METHOD_REJECTED); return }
        if (!running || !allowed()) { reply(socket, 503, headers = cors, result = DurableHttpResult.ACCESS_CLOSED); return }
        val id = h["x-ei-peer"].orEmpty(); val client = h["x-ei-client"].orEmpty(); val proof = h["x-ei-proof"].orEmpty()
        if (req.target.endsWith("/challenge")) {
            val issued = auth.issueChallenge(id, client, origin, proof)
            if (!running || !allowed()) { denied.incrementAndGet(); reply(socket, 503, headers = cors, result = DurableHttpResult.ACCESS_CLOSED); return }
            val challenge = when (issued) {
                is DurableChallengeResult.Granted -> issued.value
                DurableChallengeResult.Unauthorized -> { denied.incrementAndGet(); reply(socket, 401, headers = cors, result = DurableHttpResult.AUTH_REJECTED); return }
                DurableChallengeResult.Busy -> { denied.incrementAndGet(); reply(socket, 429, headers = cors, result = DurableHttpResult.BUSY); return }
            }
            reply(socket, 200, challenge.wire(), cors + mapOf("Content-Type" to "text/plain; charset=utf-8"), DurableHttpResult.CHALLENGE_OK); return
        }
        val ackText = h["x-ei-ack"].orEmpty()
        val ack = if (Regex("^(0|[1-9][0-9]{0,9})$").matches(ackText)) ackText.toLongOrNull() else null
        val nonce = h["x-ei-nonce"].orEmpty()
        if (ack == null || !auth.consume(id, client, origin, nonce, h["x-ei-instance"].orEmpty(), ack, proof)) { denied.incrementAndGet(); reply(socket, 401, headers = cors, result = DurableHttpResult.CHALLENGE_REJECTED); return }
        // One fresh snapshot on a policy race, signed with the same consumed challenge.
        repeat(2) {
            val revision = snapshotPolicyRevision
            val protocol = when (h["accept"]) {
                // 14 (19E.4) = 13 + design icon slots for the exit, roundabout and merge glyphs (HudDesignStore.wire).
                "application/json; ei-presentation=14" -> 14
                // 13 (19E.1) = 12 + presentation.locale and presentation.clock.
                "application/json; ei-presentation=13" -> 13
                "application/json; ei-presentation=12" -> 12
                "application/json; ei-presentation=11" -> 11
                "application/json; ei-presentation=10" -> 10
                "application/json; ei-presentation=9" -> 9
                "application/json; ei-presentation=8" -> 8
                CONTEXT_ICON_ACCEPT -> 7
                ICON_ACCEPT -> 6
                CONTEXT_ACCEPT -> 5
                MULTIPAGE_ACCEPT -> 4
                PRIMARY_ACCEPT -> 3
                PRESENTATION_ACCEPT -> 2
                else -> 1
            }
            val body = snapshot(auth.epoch, ack, protocol)
            if (body == null || body.toByteArray(Charsets.UTF_8).size > 16000 || !running || !allowed()) {
                reply(socket, 503, headers = cors, result = DurableHttpResult.DATA_UNAVAILABLE)
                return
            }
            val mac = auth.response(client, origin, nonce, body)
            if (!running || !allowed()) { reply(socket, 503, headers = cors, result = DurableHttpResult.ACCESS_CLOSED); return }
            // No runtime callbacks while holding this monitor.
            synchronized(this) {
                if (revision == snapshotPolicyRevision && running) {
                    accepted.incrementAndGet()
                    reply(socket, 200, body, cors + mapOf("Content-Type" to "application/json; charset=utf-8", "X-EI-Response-Mac" to mac, "X-EI-Instance" to auth.epoch), DurableHttpResult.SNAPSHOT_OK)
                    return
                }
            }
        }
        reply(socket, 503, headers = cors, result = DurableHttpResult.DATA_UNAVAILABLE)
    }
    private fun reply(socket: Socket, status: Int, body: String = "", headers: Map<String, String> = emptyMap(), result: DurableHttpResult = DurableHttpResult.REQUEST_INVALID) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val fields = linkedMapOf("Content-Length" to bytes.size.toString(), "Connection" to "close", "Cache-Control" to "no-store", "X-Content-Type-Options" to "nosniff", "Referrer-Policy" to "no-referrer") + headers
        val head = "HTTP/1.1 $status Response\r\n" + fields.entries.joinToString("") { "${it.key}: ${it.value}\r\n" } + "\r\n"
        socket.getOutputStream().run { write(head.toByteArray(Charsets.US_ASCII)); write(bytes); flush() }
        health.completed(status, result)
    }
    override fun close() {
        if (!open.getAndSet(false)) return
        runCatching { listener.close() }; clients.toList().forEach { runCatching { it.close() } }; clients.clear()
        workers.shutdownNow(); deadlines.shutdownNow(); auth.close()
    }
}
