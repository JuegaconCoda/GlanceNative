// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative.durable
import com.glancenative.R
import androidx.annotation.StringRes

/** Fixed outcomes only. Never retain an origin, request header, key, proof or notification. */
internal enum class DurableHttpResult(@StringRes val label: Int) {
    NONE(R.string.http_none),
    PREFLIGHT_OK(R.string.http_preflight_ok),
    CHALLENGE_OK(R.string.http_challenge_ok),
    SNAPSHOT_OK(R.string.http_snapshot_ok),
    REQUEST_INVALID(R.string.http_request_invalid),
    HOST_REJECTED(R.string.http_host_rejected),
    ROUTE_REJECTED(R.string.http_route_rejected),
    ORIGIN_MISSING(R.string.http_origin_missing),
    ORIGIN_INVALID(R.string.http_origin_invalid),
    ORIGIN_CHANGED(R.string.http_origin_changed),
    ORIGIN_LOCAL_PORT_CHANGED(R.string.http_port_changed),
    PREFLIGHT_REJECTED(R.string.http_preflight_rejected),
    METHOD_REJECTED(R.string.http_method_rejected),
    ACCESS_CLOSED(R.string.http_access_closed),
    AUTH_REJECTED(R.string.http_auth_rejected),
    CHALLENGE_REJECTED(R.string.http_challenge_rejected),
    DATA_UNAVAILABLE(R.string.http_data_unavailable),
    IO_FAILED(R.string.http_io_failed),
    BUSY(R.string.http_busy),
}

internal enum class DurableHttpPhase { OTHER, PREFLIGHT, CHALLENGE, SNAPSHOT }
internal data class DurableHttpStats(
    val connections: Int = 0, val requests: Int = 0, val preflights: Int = 0,
    val challenges: Int = 0, val snapshots: Int = 0, val signed: Int = 0,
    val result: DurableHttpResult = DurableHttpResult.NONE, val status: Int = 0,
)
internal data class DurableChannelDiagnostics(val listening: Boolean, val http: DurableHttpStats)

/** Bounded, process-local technical counters; the UI reads them only while visible. */
internal class DurableHttpDiagnostics {
    private var value = DurableHttpStats()
    private var lastSignedAt: Long? = null
    private fun next(n: Int) = if (n < Int.MAX_VALUE) n + 1 else n
    @Synchronized fun connected() { value = value.copy(connections = next(value.connections)) }
    @Synchronized fun requested(phase: DurableHttpPhase) {
        value = value.copy(requests = next(value.requests),
            preflights = if (phase == DurableHttpPhase.PREFLIGHT) next(value.preflights) else value.preflights,
            challenges = if (phase == DurableHttpPhase.CHALLENGE) next(value.challenges) else value.challenges,
            snapshots = if (phase == DurableHttpPhase.SNAPSHOT) next(value.snapshots) else value.snapshots)
    }
    @Synchronized fun completed(status: Int, result: DurableHttpResult) {
        if (result == DurableHttpResult.SNAPSHOT_OK && status == 200) lastSignedAt = System.nanoTime()
        value = value.copy(status = status, result = result,
            signed = if (result == DurableHttpResult.SNAPSHOT_OK && status == 200) next(value.signed) else value.signed)
    }
    @Synchronized fun snapshot() = value
    @Synchronized fun receivingRecently() =
        lastSignedAt?.let { System.nanoTime() - it in 0..12_000_000_000L } == true
}
