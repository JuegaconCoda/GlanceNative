// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative.context

import com.glancenative.context.ContextCategory.*
import java.text.Normalizer
import java.util.Locale

/** Match bounded, authorized lines. Localized phrases are data, separate from conflict resolution. */
internal object AdditionalContextRules {
    private val marks = Regex("\\p{M}+")
    private val spacing = Regex("[\\s\\p{Z}]+")
    private val labelEnding = """(?:[.!]?| *[:·–-] *.{1,120})"""
    private fun heading(prefix: String) = Regex("(?:$prefix)$labelEnding")
    private fun normalize(text: String) = Normalizer.normalize(text, Normalizer.Form.NFD)
        .replace(marks, "").replace(spacing, " ").trim().lowercase(Locale.ROOT)

    private data class Rule(val category: ContextCategory, val pattern: Regex, val needsProgress: Boolean = false)

    private val headings = listOf(
        Rule(CALENDAR, heading("evento de calendario|proximo evento del calendario|calendar event|upcoming calendar event")),
        Rule(REMINDER, heading("recordatorio|recordatorio de tarea|task reminder|reminder")),
        Rule(RIDE, heading("tu conductor ha llegado|tu viaje ha sido confirmado|your driver has arrived|your ride is confirmed")),
        Rule(HOME, heading("automatizacion ejecutada|dispositivo domotico desconectado|automation triggered|smart home device offline")),
        Rule(PARCEL, heading("pedido enviado|pedido entregado|paquete entregado|paquete en reparto|order shipped|order delivered|package delivered|out for delivery")),
        Rule(WEATHER, heading("alerta meteorologica|aviso meteorologico|weather alert|weather warning")),
        Rule(DOWNLOAD, heading("descarga completada|descarga finalizada|download complete|download completed")),
        Rule(DOWNLOAD, heading("descargando|downloading"), needsProgress = true),
        Rule(TRANSFER, heading("transferencia de archivos completada|copia de seguridad completada|file transfer complete|backup complete|backup completed")),
        Rule(TRANSFER, heading("transfiriendo archivos|copia de seguridad en curso|transferring files|backup in progress"), needsProgress = true),
        Rule(SECURITY, heading("alerta de seguridad|inicio de sesion sospechoso|security alert|suspicious sign-in")),
        Rule(EMAIL, heading("nuevo correo|nuevo correo electronico|new email|new mail")),
        Rule(SPORTS, heading("marcador en directo|resultado final del partido|live score|full-time score")),
        Rule(BANKING, heading("movimiento bancario|pago con tarjeta|bank transaction|card payment")),
    )
    private val sharing = heading("compartir ubicacion|ubicacion compartida|compartiendo (?:tu )?ubicacion|location sharing|sharing (?:your )?location|shared location")

    fun blocksManeuver(lines: List<ContextLine>) = lines.any { it.isHeading && sharing.matches(normalize(it.text)) }

    fun find(input: ContextRuleInput): List<ContextFinding> {
        val titles = input.lines.filter { it.isHeading }.map { it.origin to normalize(it.text) }
        return headings.mapNotNull { rule ->
            if (rule.needsProgress && !input.signals.progress) return@mapNotNull null
            val origins = titles.filter { (_, text) -> rule.pattern.matches(text) }.map { it.first }.toSet()
            if (origins.isEmpty()) return@mapNotNull null
            ContextFinding(rule.category, null, ContextConfidence.MEDIUM, ContextReason.LABELED_FIELDS,
                if (rule.needsProgress) origins + ContextOrigin.ANDROID_PROGRESS else origins)
        }
    }

    private val ContextLine.isHeading get() = origin == ContextOrigin.TITLE || origin == ContextOrigin.BIG_TITLE
}
