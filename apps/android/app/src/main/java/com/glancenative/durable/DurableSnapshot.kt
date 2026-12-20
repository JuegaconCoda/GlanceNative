// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative.durable

import com.glancenative.content.ContentProjection
import com.glancenative.content.ContentFrame
import com.glancenative.content.ContentLevel
import com.glancenative.content.LocalContentSession
import com.glancenative.content.MainDisplayMode
import com.glancenative.content.validLegacyContentPackage

internal data class DurableSnapshot(val body: String, val omitted: Long) {
    override fun toString() = "DurableSnapshot(content withheld)"
}

internal data class SnapshotTrace(val protocol: Int, val revision: Long, val ack: Long, val omitted: Long,
    val gap: Boolean, val cards: List<String>, val contexts: List<String>, val projectedMs: Long)

internal fun optedInPhoneBattery(protocol: Int, enabled: Boolean, read: () -> Int?): Int? =
    if (protocol >= 4 && enabled) read() else null

/** Called under the runtime monitor, after rechecking the current notification policy. */
internal fun projectDurableSnapshot(session: LocalContentSession, epoch: String, ack: Long, gap: Boolean, protocol: Int,
    phoneBattery: Int? = null, trace: ((SnapshotTrace) -> Unit)? = null,
    appLabel: (ContentFrame) -> String? = { null }, design: String? = null,
    environment: com.glancenative.PresentationEnvironment? = null): DurableSnapshot? {
    val presentation = session.presentation()
    val revision = session.wireRevision()
    if (ack > revision) return null
    val hideLegacyFallback = protocol < 4 && presentation.mode != null && presentation.primary == null
    val active = if (hideLegacyFallback) emptyList() else session.transmittable()
    val cards = active.filter { protocol >= 9 || validLegacyContentPackage(it.content.source) }
        .map { it to it.habitualJson }.toMutableList()
    var omitted = session.displaced
    omitted += active.size - cards.size
    fun content() = """{"build":"EI-F8B-UNIVERSAL-01","session":"$epoch","sequence":$revision,"cards":[${cards.joinToString(",") { it.second }}]}"""
    var serialized = content()
    while (cards.isNotEmpty() && serialized.toByteArray(Charsets.UTF_8).size > 12512) {
        val retire = cards.indexOfFirst {
            val occurrence = it.first.occurrence
            occurrence != presentation.primary && occurrence !in presentation.pages && occurrence != presentation.bubble?.notice
        }.takeIf { it >= 0 } ?: cards.indexOfLast { it.first.occurrence != presentation.primary }.coerceAtLeast(0)
        cards.removeAt(retire)
        omitted++
        serialized = content()
    }
    val omittedCount = omitted.coerceAtMost(2_000_000_000L)
    fun record(contexts: List<String> = emptyList()) {
        trace?.invoke(SnapshotTrace(protocol, revision, ack, omitted, gap,
            cards.map { (frame) -> "${frame.alias}/v${frame.wireVersion} L${frame.content.level.ordinal} ${frame.kind}" },
            contexts, session.traceElapsedMs()))
    }
    val prefix = """{"protocol":$protocol,"omitted":$omittedCount,"gap":$gap,"content":$serialized"""
    if (protocol == 1) { record(); return DurableSnapshot("$prefix}", omitted) }
    val visible = cards.mapNotNull { it.first.takeIf { card -> card.kind != "removed" }?.occurrence }.toSet()
    val pages = presentation.pages.filter { it in visible }
    val pin = if (protocol >= 4 && presentation.mode != null) pages.firstOrNull() else presentation.pin?.takeIf { it in visible }
    val pinJson = pin?.let { """"${it.alias}"""" } ?: "null"
    val primary = if (protocol < 3 || presentation.mode == MainDisplayMode.PINNED_ONLY) pin
        else pin ?: presentation.primary?.takeIf { it in visible }
    val primaryJson = primary?.let { """"${it.alias}"""" } ?: "null"
    val primaryField = if (protocol >= 3) ""","primary":$primaryJson""" else ""
    val bubble = presentation.bubble?.takeIf {
        (protocol >= 4 || primary != null) && it.notice in visible && it.notice !in pages && it.remainingMs > 0
    }?.let { session.offerBubble(it.ticket) }
    val bubbleJson = bubble?.let { """{"id":"${it.notice.alias}","ticket":${it.ticket},"remainingMs":${it.remainingMs}}""" } ?: "null"
    val queued = if (protocol >= 4 || primary != null) presentation.queued else 0
    val display = if (protocol >= 4) {
        val mode = if (presentation.mode == MainDisplayMode.PINNED_ONLY) "pinned" else "automatic"
        val aliases = pages.joinToString(",") { """"${it.alias}"""" }
        // 19E.1: protocol 13 adds the app language and Android's 12/24 h setting; 12 and older never carry them.
        val language = if (protocol >= 13) (environment ?: com.glancenative.PresentationEnvironment.FALLBACK).json() else ""
        ""","mode":"$mode","pages":[$aliases],"phoneBattery":${phoneBattery?.takeIf { it in 0..100 }}$language"""
    } else ""
    val suffix = ""","presentation":{"pin":$pinJson,"bubble":$bubbleJson,"queued":$queued,"arrival":${presentation.arrival}$primaryField$display}"""
    if (protocol < 5) { record(); return DurableSnapshot("$prefix$suffix}", omitted) }
    val contextual = listOfNotNull(primary, bubble?.notice) + pages
    val selected = mutableListOf<String>()
    val contextTrace = trace?.let { mutableListOf<String>() }
    val presented = contextual.distinct().mapNotNull { id -> cards.find { it.first.occurrence == id }?.first }
    val icons = if (protocol >= 6) presented.mapNotNull { frame ->
        val icon = session.configuredIcon(frame, resolveContext = protocol >= 7)
            ?.takeIf { protocol >= 7 || it in LEGACY_CONFIGURED_ICONS }
        icon?.let { """{"id":"${frame.alias}","version":${frame.wireVersion},"icon":"$it"}""" }
    }.joinToString(",", prefix = ""","icons":[""", postfix = "]") else ""
    val base = """$prefix$suffix$icons,"contexts":["""
    val labelsPrefix = if (protocol >= 8) ""","labels":[""" else ""
    var remaining = 16_000 - base.toByteArray(Charsets.UTF_8).size - 2 -
        if (protocol >= 8) labelsPrefix.length + 1 else 0
    if (protocol >= 10) remaining -= 14 // ,"design":null
    val labels = if (protocol < 8) "" else {
        val entries = mutableListOf<String>()
        for (frame in presented) {
            val label = appLabel(frame) ?: continue
            val entry = """{"id":"${frame.alias}","version":${frame.wireVersion},"name":${ContentProjection.quote(label)}}"""
            val bytes = entry.toByteArray(Charsets.UTF_8).size + if (entries.isEmpty()) 0 else 1
            if (bytes <= remaining) {
                entries.add(entry)
                remaining -= bytes
            }
        }
        entries.joinToString(",", prefix = labelsPrefix, postfix = "]")
    }
    for (frame in presented) {
        if (protocol == 5 && frame.content.level != ContentLevel.ALL_STANDARD_CONTENT) continue
        val hud = session.contextHud(frame) ?: continue
        val entry = hud.json(frame, protocol)
        val bytes = entry.toByteArray(Charsets.UTF_8).size + if (selected.isEmpty()) 0 else 1
        if (bytes <= remaining) {
            selected.add(entry)
            contextTrace?.add("${frame.alias}/v${frame.wireVersion} ${hud.template.name} ${hud.fields.keys.joinToString("/")}")
            remaining -= bytes
        }
    }
    record(contextTrace.orEmpty())
    val designField = if (protocol < 10) "" else {
        val fits = design?.takeIf { it.toByteArray(Charsets.UTF_8).size <= remaining + 4 }
        ""","design":${fits ?: "null"}"""
    }
    return DurableSnapshot(base + selected.joinToString(",") + "]" + labels + designField + "}", omitted)
}

private val LEGACY_CONFIGURED_ICONS = setOf("stop", "weight", "call", "message", "timer", "media", "bank")
