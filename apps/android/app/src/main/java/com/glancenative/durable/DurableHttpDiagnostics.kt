package com.glancenative.durable

/** Fixed outcomes only. Never retain an origin, request header, key, proof or notification. */
internal enum class DurableHttpResult(val label: String) {
    NONE("Sin peticiones"),
    PREFLIGHT_OK("Preflight permitido"),
    CHALLENGE_OK("Desafío autenticado"),
    SNAPSHOT_OK("Respuesta firmada enviada"),
    REQUEST_INVALID("Solicitud no válida"),
    HOST_REJECTED("Host no permitido"),
    ROUTE_REJECTED("Ruta no permitida"),
    ORIGIN_MISSING("Origen no recibido"),
    ORIGIN_INVALID("Origen no válido"),
    ORIGIN_CHANGED("Origen distinto del autorizado"),
    ORIGIN_LOCAL_PORT_CHANGED("Puerto local distinto del autorizado"),
    PREFLIGHT_REJECTED("Preflight no permitido"),
    METHOD_REJECTED("Método no permitido"),
    ACCESS_CLOSED("Acceso o canal no disponible"),
    AUTH_REJECTED("Autenticación rechazada"),
    CHALLENGE_REJECTED("Desafío o acuse no válido"),
    DATA_UNAVAILABLE("Estado no disponible"),
    IO_FAILED("Petición incompleta o conexión cerrada"),
    BUSY("Capacidad temporal ocupada"),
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
