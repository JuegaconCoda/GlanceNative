// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative.durable

import java.net.URI
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

internal fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it.toInt() and 255) }
internal fun unhex(value: String): ByteArray {
    require(value.length % 2 == 0 && value.all { it in '0'..'9' || it in 'a'..'f' }) { "Invalid hexadecimal value" }
    return ByteArray(value.length / 2) { value.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
}
internal fun randomId() = hex(ByteArray(16).also(SecureRandom()::nextBytes))
internal fun sha256(value: String) = hex(MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8)))
internal fun equalProof(expected: String, actual: String): Boolean = Regex("^[a-f0-9]{64}$").matches(actual) &&
    MessageDigest.isEqual(unhex(expected), unhex(actual))

/** Only pairingCode() intentionally exposes secrets to the explicit native copy action. */
internal class DurablePair private constructor(private val request: ByteArray, private val response: ByteArray,
    val official: Boolean,
) {
    val id = hex(MessageDigest.getInstance("SHA-256").apply {
        // Cryptographic domain separator of the EIO pairing family (protocol constant, shared with the Official plugin).
        // It is not the application id and intentionally kept unchanged by the 19B rename.
        if (official) update("com.even.intelligence\n".toByteArray(Charsets.US_ASCII))
    }.digest(request + response)).take(32)
    companion object {
        fun create(official: Boolean = false) = DurablePair(
            ByteArray(32).also(SecureRandom()::nextBytes), ByteArray(32).also(SecureRandom()::nextBytes), official)
        fun parse(code: String): DurablePair {
            require(Regex("^(EI1|EIO)\\.[a-f0-9]{32}\\.[a-f0-9]{64}\\.[a-f0-9]{64}$").matches(code)) { "Invalid pairing code" }
            val parts = code.split('.')
            val pair = DurablePair(unhex(parts[2]), unhex(parts[3]), parts[0] == "EIO")
            require(pair.id == parts[1] && !MessageDigest.isEqual(pair.request, pair.response)) { "Invalid pairing code" }
            return pair
        }
    }
    private fun mac(key: ByteArray, value: String): String = Mac.getInstance("HmacSHA256").run {
        init(SecretKeySpec(key, "HmacSHA256")); hex(doFinal(value.toByteArray(Charsets.UTF_8)))
    }
    fun requestProof(value: String) = mac(request, value)
    fun responseProof(value: String) = mac(response, value)
    fun pairingCode() = "${if (official) "EIO" else "EI1"}.$id.${hex(request)}.${hex(response)}"
    override fun toString() = "DurablePair(credentials withheld)"
}

/** Canonical, purpose-separated messages, shared byte-for-byte with TypeScript. */
internal object DurableProof {
    fun hello(id: String, client: String, origin: String) = "EI-D1\nHELLO\n$id\n$client\n$origin"
    fun welcome(id: String, client: String, origin: String, epoch: String, nonce: String) = "EI-D1\nWELCOME\n$id\n$client\n$origin\n$epoch\n$nonce"
    fun fetch(id: String, client: String, origin: String, epoch: String, nonce: String, ack: Long) = "EI-D1\nFETCH\n$id\n$client\n$origin\n$epoch\n$nonce\n$ack"
    fun snapshot(id: String, client: String, origin: String, epoch: String, nonce: String, body: String) = "EI-D1\nSNAPSHOT\n$id\n$client\n$origin\n$epoch\n$nonce\n${sha256(body)}"
    fun validOrigin(origin: String): Boolean {
        if (origin == "null") return true // Opaque WebView origin; proof of key is still mandatory.
        if (origin.length !in 8..200 || origin.any { it.code < 33 || it.code > 126 }) return false
        return try {
            val u = URI(origin)
            u.scheme in setOf("https", "http") && !u.host.isNullOrEmpty() && u.rawUserInfo == null &&
                u.rawPath.orEmpty().isEmpty() && u.rawQuery == null && u.rawFragment == null && u.port in -1..65535
        } catch (_: Exception) { false }
    }
}

internal enum class DurableOriginKind { MISSING, INVALID, UNBOUND, MATCHED, CHANGED, LOCAL_PORT_CHANGED }
internal data class DurableOriginDecision(val kind: DurableOriginKind, val permitted: Boolean)

/** Optional port flexibility never treats a different scheme/host or a malformed origin as the saved pin. */
internal object DurableOriginPolicy {
    private data class LocalOrigin(val host: String, val port: Int)
    private val local = Regex("http://(127\\.0\\.0\\.1|localhost):([1-9][0-9]{3,4})")
    private fun localOrigin(origin: String?): LocalOrigin? {
        val match = origin?.let(local::matchEntire) ?: return null
        val port = match.groupValues[2].toIntOrNull()?.takeIf { it in 1024..65535 } ?: return null
        return LocalOrigin(match.groupValues[1], port)
    }
    fun supportsLocalPortChanges(origin: String?): Boolean = localOrigin(origin) != null
    fun classify(origin: String?, pinned: String?): DurableOriginKind {
        if (origin == null) return DurableOriginKind.MISSING
        if (!DurableProof.validOrigin(origin)) return DurableOriginKind.INVALID
        if (pinned == null) return DurableOriginKind.UNBOUND
        if (origin == pinned) return DurableOriginKind.MATCHED
        val previous = localOrigin(pinned)
        val candidate = localOrigin(origin)
        return if (previous != null && candidate != null && previous.host == candidate.host && previous.port != candidate.port)
            DurableOriginKind.LOCAL_PORT_CHANGED else DurableOriginKind.CHANGED
    }
    fun permits(origin: String?, pinned: String?, allowLocalPortChanges: Boolean = false): Boolean =
        decision(origin, pinned, allowLocalPortChanges).permitted
    /** Called only after a valid HELLO proof; persistence is needed to establish the first base pin. */
    fun claimForChannel(origin: String, pinned: String?, allowLocalPortChanges: Boolean, persistFirst: (String) -> Boolean): Boolean =
        permits(origin, pinned, allowLocalPortChanges) && (pinned != null || persistFirst(origin))
    fun decision(origin: String?, pinned: String?, allowLocalPortChanges: Boolean = false): DurableOriginDecision {
        val kind = classify(origin, pinned)
        return DurableOriginDecision(kind, kind == DurableOriginKind.UNBOUND || kind == DurableOriginKind.MATCHED ||
            kind == DurableOriginKind.LOCAL_PORT_CHANGED && allowLocalPortChanges)
    }
}

internal data class DurableChallenge(val nonce: String, val epoch: String, val proof: String) {
    fun wire() = "$nonce.$epoch.$proof"
    override fun toString() = "DurableChallenge(proof withheld)"
}

internal sealed interface DurableChallengeResult {
    data class Granted(val value: DurableChallenge) : DurableChallengeResult
    data object Unauthorized : DurableChallengeResult
    data object Busy : DurableChallengeResult
}

/** One server instance; bounded, single-use challenges. A reboot invalidates all prior requests. */
internal class DurableAuthenticator(
    private val pair: DurablePair, private val elapsed: () -> Long,
    private val readOrigin: () -> String?, private val claimOrigin: (String) -> Boolean,
    val epoch: String = randomId(),
    private val allowLocalPortChanges: Boolean = false,
) {
    private data class Pending(val origin: String, val nonce: String, val at: Long)
    private val pending = linkedMapOf<String, Pending>()
    private val seen = linkedMapOf<String, Long>()
    private var last = elapsed()
    private var closed = false
    init { require(Regex("^[a-f0-9]{32}$").matches(epoch)) }
    @Synchronized private fun prune(): Boolean {
        val now = elapsed()
        if (closed || now < last) { close(); return false }
        last = now
        pending.entries.removeAll { now - it.value.at >= 15_000 }
        seen.entries.removeAll { now - it.value >= 60_000 }
        return true
    }
    @Synchronized fun originDecision(origin: String?) = DurableOriginPolicy.decision(origin, readOrigin(), allowLocalPortChanges)
    fun originKind(origin: String?) = originDecision(origin).kind
    fun permitsOrigin(origin: String?) = originDecision(origin).permitted
    fun hello(id: String, client: String, origin: String, proof: String): DurableChallenge? =
        (issueChallenge(id, client, origin, proof) as? DurableChallengeResult.Granted)?.value
    @Synchronized fun issueChallenge(id: String, client: String, origin: String, proof: String): DurableChallengeResult {
        if (!prune() || id != pair.id || !Regex("^[a-f0-9]{32}$").matches(client) || !permitsOrigin(origin) ||
            !equalProof(pair.requestProof(DurableProof.hello(id, client, origin)), proof) || client in seen) return DurableChallengeResult.Unauthorized
        if (!claimOrigin(origin)) return DurableChallengeResult.Unauthorized
        // Reject rather than grow or evict an in-flight challenge under load.
        if (pending.size >= 16 || seen.size >= 64) return DurableChallengeResult.Busy
        val nonce = randomId(); val now = elapsed()
        pending[client] = Pending(origin, nonce, now); seen[client] = now
        return DurableChallengeResult.Granted(DurableChallenge(nonce, epoch, pair.responseProof(DurableProof.welcome(id, client, origin, epoch, nonce))))
    }
    @Synchronized fun consume(id: String, client: String, origin: String, nonce: String, instance: String, ack: Long, proof: String): Boolean {
        if (!prune() || id != pair.id || instance != epoch || ack !in 0..2_000_000_000L || !permitsOrigin(origin)) return false
        val challenge = pending[client] ?: return false
        if (challenge.origin != origin || challenge.nonce != nonce ||
            !equalProof(pair.requestProof(DurableProof.fetch(id, client, origin, epoch, nonce, ack)), proof)) return false
        pending.remove(client)
        return true
    }
    fun response(client: String, origin: String, nonce: String, body: String) = pair.responseProof(DurableProof.snapshot(pair.id, client, origin, epoch, nonce, body))
    @Synchronized fun close() { closed = true; pending.clear(); seen.clear() }
}
