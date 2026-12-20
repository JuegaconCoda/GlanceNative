// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative.durable

import com.glancenative.content.*
import com.glancenative.context.ContextFilter
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** The synthetic keys of durable-auth-v1.tsv as an Official (EIO) pairing: the id carries the EIO domain separator. */
private fun officialPair(v: Map<String, String>): DurablePair {
    val keys = v.getValue("request") + v.getValue("response")
    val peer = hex(java.security.MessageDigest.getInstance("SHA-256").digest("com.even.intelligence\n".toByteArray(Charsets.US_ASCII) + unhex(keys))).take(32)
    return DurablePair.parse("EIO.$peer.${v.getValue("request")}.${v.getValue("response")}")
}

class DurableInteropTest {
    @Test fun `production projection and real signed client restore the pinned workout after chat`() {
        val root = File(checkNotNull(System.getProperty("ei.repoRoot")))
        val vector = File(root, "apps/even-hub/test/fixtures/durable-auth-v1.tsv").readLines()
            .filter { it.isNotBlank() && !it.startsWith('#') }.associate { val row = it.split('\t'); row[0] to row[1] }
        val pair = officialPair(vector)
        val workout = "org.example.workout"
        val chat = "org.example.chat"
        val other = "org.example.music"
        val navigation = "org.example.navigation"
        val phase = AtomicInteger()
        var now = 100L
        val policy = AppContentPolicy(ContentLevel.ALL_STANDARD_CONTENT, true)
        val session = LocalContentSession(mapOf(workout to policy.copy(pinned = true), chat to policy), true, { now }, { now },
            habitual = true, mainMode = MainDisplayMode.AUTOMATIC)
        val auth = DurableAuthenticator(pair, { now }, { "null" }, { true })
        fun emit(step: Int, source: String, key: String, removed: Boolean = false, summary: Boolean = false, text: String? = null) {
            session.receive(source, removed, true, { key }, { object : ContentInput {
                override fun contains(field: ContentField) = field == ContentField.TITLE
                override fun read(field: ContentField) = text ?: if (source == workout) "Ejercicio: Sentadilla de prueba" else "Mensaje sintético"
                override fun times() = ContentTimes()
                override fun category(): String? = "workout".takeIf { source == workout }
            } }, { step.toLong() + 1 }, groupSummary = summary, groupKey = "chat-group".takeIf { source == chat })
        }
        DurableServer.openVersioned(auth, { true }, { epoch, ack, protocol ->
            check(protocol == 14)
            when (val step = phase.getAndIncrement()) {
                0 -> emit(step, workout, "training")
                1 -> emit(step, chat, "summary", summary = true)
                2 -> emit(step, chat, "child")
                3 -> now += 5000
                4 -> emit(step, chat, "new child")
                5 -> emit(step, chat, "new child", removed = true)
                6 -> {
                    session.updatePolicy(other, AppContentPolicy(ContentLevel.NOTICE_ONLY, true))
                    emit(step, other, "third source")
                }
                7 -> {
                    session.updatePolicy(workout, AppContentPolicy(ContentLevel.NOTICE_ONLY, true, pinned = true,
                        contextFilters = setOf(ContextFilter.FITNESS)))
                    emit(step, workout, "training")
                }
                8 -> listOf(workout, chat, other).forEach { session.updatePolicy(it, null) }
                9 -> {
                    session.updatePolicy(navigation, policy.copy(pinned = true))
                    emit(step, navigation, "route", text = "Gira a la derecha")
                }
                10 -> session.updatePolicy(navigation, policy.copy(pinned = true,
                    contextFilters = setOf(ContextFilter.NAVIGATION, ContextFilter.FITNESS)))
                11 -> emit(step, navigation, "route", text = "Dirígete a Punto de prueba")
                12 -> emit(step, navigation, "route", text = "Gira a la izquierda en 75 m")
                13 -> emit(step, navigation, "route", text = "Continúa recto")
                14 -> emit(step, navigation, "route", text = "Serie 2/5")
                15 -> emit(step, navigation, "route", text = "Actualización")
                16 -> emit(step, navigation, "route", removed = true)
                17 -> {
                    session.updatePolicy(navigation, AppContentPolicy(ContentLevel.TITLE_AND_TEXT, true, pinned = true,
                        contextFilters = setOf(ContextFilter.NAVIGATION)))
                    emit(step, navigation, "limited", text = "Dirígete a Punto de prueba")
                }
                18 -> emit(step, navigation, "limited", text = "Gira a la derecha")
                19 -> session.updatePolicy(navigation, null)
                20 -> {
                    session.updatePolicy(chat, policy.copy(pinned = true,
                        contextFilters = setOf(ContextFilter.MESSAGES, ContextFilter.PHONE, ContextFilter.EMAIL)))
                    emit(step, chat, "conversation", text = "Nuevo mensaje")
                }
                21 -> emit(step, chat, "conversation", text = "Incoming call")
                22 -> emit(step, chat, "conversation", text = "New email")
                23 -> emit(step, chat, "conversation", text = "Aviso de prueba")
                24 -> emit(step, chat, "conversation", removed = true)
                else -> error("Unexpected synthetic snapshot")
            }
            projectDurableSnapshot(session, epoch, ack, false, protocol,
                appLabel = { if (it.content.source == navigation) "Mapa de Prueba" else null })?.body
        }, 0).use { server ->
            val process = ProcessBuilder("node", "--import", "tsx", File(root, "scripts/durable-interop.mjs").absolutePath,
                server.address.port.toString(), "--presentation").directory(root).redirectErrorStream(true).start()
            if (!process.waitFor(25, TimeUnit.SECONDS)) { process.destroyForcibly(); fail("Synthetic presentation exceeded deadline") }
            val result = process.inputStream.bufferedReader().readText().take(8000)
            assertEquals(result, 0, process.exitValue())
            assertTrue(result.contains("PASS: signed pinned primary"))
            assertTrue(result.contains("PASS: hot policy edits"))
            assertTrue(result.contains("PASS: signed navigation"))
            assertTrue(result.contains("PASS: signed multi-filter icons"))
        }
        session.close()
    }

    @Test fun `Official fresh connections cover opaque and HTTPS CORS with empty created updated removed snapshots`() {
        val root = File(checkNotNull(System.getProperty("ei.repoRoot")))
        val v = File(root, "apps/even-hub/test/fixtures/durable-auth-v1.tsv").readLines().filter { it.isNotBlank() && !it.startsWith('#') }.associate { val row = it.split('\t'); row[0] to row[1] }
        // 19E.4: the plugin accepts only the Official (EIO) pairing family, so every connection uses it.
        for (origin in listOf("null", "https://hub.example.invalid")) {
            val pair = officialPair(v)
            var now = 0L
            val step = AtomicInteger(); val acks = mutableListOf<Long>()
            val session = LocalContentSession(mapOf("com.android.shell" to AppContentPolicy(ContentLevel.TITLE_AND_TEXT, true)), true, { now }, { now }, habitual = true)
            val auth = DurableAuthenticator(pair, { now }, { origin }, { it == origin })
            DurableServer.open(auth, { true }, { epoch, ack ->
                synchronized(acks) { acks.add(ack) }
                val phase = step.getAndIncrement(); check(phase in 0..3); now++
                if (phase != 0) session.receive("com.android.shell", phase == 3, true, { "controlled" }, { object : ContentInput {
                    override fun contains(field: ContentField) = field in setOf(ContentField.TITLE, ContentField.TEXT)
                    override fun read(field: ContentField) = if (field == ContentField.TITLE) "EI-INTEROP" else "Prueba sintética 00$phase"
                    override fun times() = ContentTimes()
                    override fun category(): String? = null
                } }, { now })
                val cards = session.transmittable().joinToString(",") { ContentProjection.frame(it, true) }
                """{"protocol":1,"omitted":0,"gap":false,"content":{"build":"EI-F8B-UNIVERSAL-01","session":"$epoch","sequence":${session.wireRevision()},"cards":[$cards]}}"""
            }, 0).use { server ->
                val process = ProcessBuilder("node", "--import", "tsx", File(root, "scripts/durable-interop.mjs").absolutePath,
                    server.address.port.toString(), "--lifecycle", origin, "official")
                    .directory(root).redirectErrorStream(true).start()
                if (!process.waitFor(25, TimeUnit.SECONDS)) { process.destroyForcibly(); fail("Synthetic lifecycle exceeded deadline") }
                val result = process.inputStream.bufferedReader().readText().take(8000)
                assertEquals(result, 0, process.exitValue()); assertTrue(result.contains("PASS: signed empty v0"))
                assertEquals(listOf(0L, 0L, 1L, 2L), synchronized(acks) { acks.toList() })
                val stats = server.diagnostics()
                assertEquals(16, stats.requests); assertEquals(8, stats.preflights)
                assertEquals(4, stats.challenges); assertEquals(4, stats.snapshots); assertEquals(4, stats.signed)
                assertEquals(DurableHttpResult.SNAPSHOT_OK, stats.result)
            }
            session.close()
        }
    }
    @Test fun `official WebCrypto client interoperates with Kotlin loopback parser MAC and minimized projection`() {
        val root = File(checkNotNull(System.getProperty("ei.repoRoot")))
        val v = File(root, "apps/even-hub/test/fixtures/durable-auth-v1.tsv").readLines().filter { it.isNotBlank() && !it.startsWith('#') }.associate { val row = it.split('\t'); row[0] to row[1] }
        val pair = officialPair(v)
        var now = 0L; val acks = mutableListOf<Long>()
        val session = LocalContentSession(mapOf("com.android.shell" to AppContentPolicy(ContentLevel.TITLE_AND_TEXT, true)), true, { now }, { now }, habitual = true)
        val auth = DurableAuthenticator(pair, { now }, { "null" }, { true })
        DurableServer.open(auth, { true }, { epoch, ack ->
            synchronized(acks) { acks.add(ack) }; now++
            session.receive("com.android.shell", false, true, { "controlled" }, { object : ContentInput {
                override fun contains(field: ContentField) = field in setOf(ContentField.TITLE, ContentField.TEXT)
                override fun read(field: ContentField) = if (field == ContentField.TITLE) "EI-INTEROP" else "Prueba sintética %03d".format(now)
                override fun times() = ContentTimes()
                override fun category(): String? = null
            } }, { now })
            val cards = session.transmittable().joinToString(",") { ContentProjection.frame(it, true) }
            """{"protocol":1,"omitted":0,"gap":false,"content":{"build":"EI-F8B-UNIVERSAL-01","session":"$epoch","sequence":${session.wireRevision()},"cards":[$cards]}}"""
        }, 0).use { server ->
            val process = ProcessBuilder("node", "--import", "tsx", File(root, "scripts/durable-interop.mjs").absolutePath, server.address.port.toString())
                .directory(root).redirectErrorStream(true).start()
            if (!process.waitFor(25, TimeUnit.SECONDS)) { process.destroyForcibly(); fail("Interop child exceeded deadline") }
            val result = process.inputStream.bufferedReader().readText().take(8000)
            assertEquals(result, 0, process.exitValue()); assertTrue(result.contains("PASS: real Kotlin HTTP"))
            assertEquals(listOf(0L, 1L), synchronized(acks) { acks.toList() })
        }
        session.close()
    }
}
