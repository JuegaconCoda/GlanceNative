// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative.context

import com.glancenative.content.ContentFrame
import com.glancenative.content.ContentLevel
import com.glancenative.content.ContentProjection.quote
import com.glancenative.context.ContextField.*
import com.glancenative.R
import androidx.annotation.StringRes

internal enum class HudTemplate(@StringRes val label: Int, vararg val fields: ContextField) {
    WORKOUT(R.string.template_workout, EXERCISE, SET, SET_TOTAL, REPETITIONS, WEIGHT, WEIGHT_UNIT),
    REST(R.string.template_rest, REMAINING_SECONDS),
    NAVIGATION(R.string.template_navigation, MANEUVER, DIRECTION, DISTANCE, INSTRUCTION, NEXT_POINT, DESTINATION),
    TRANSIT(R.string.template_transit, TRANSPORT_MODE, LINE, STOP, INSTRUCTION, DESTINATION),
    TIMER(R.string.template_timer, REMAINING_SECONDS, DURATION_SECONDS),
    MESSAGE(R.string.template_message),
    CALL(R.string.template_call),
    MEDIA(R.string.template_media),
}

internal data class ContextHud(
    val template: HudTemplate,
    val state: ContextState?,
    val fields: Map<ContextField, ContextDatum>,
    val clockTtlMs: Long?,
) {
    fun json(frame: ContentFrame, protocol: Int): String {
        val payload = fields.entries.joinToString(",") { (field, datum) ->
            val value = datum.value.take(120).trimEnd().dropLastWhile { it.isHighSurrogate() }
            "${quote(field.name)}:${quote(value)}"
        }
        val compatibleState = state?.takeUnless { protocol < 7 && it == ContextState.CALL_MISSED }
        return """{"id":${quote(frame.alias)},"version":${frame.wireVersion},"template":${quote(template.name)},"state":${compatibleState?.name?.let(::quote)},"fields":{$payload},"clockTtlMs":$clockTtlMs}"""
    }
    override fun toString() = "ContextHud($template, $state)"
}

internal fun selectContextHud(
    frame: ContentFrame, observation: ContextObservation, clockTtlMs: Long?,
): ContextHud? {
    if (frame.kind == "removed" || frame.content.level < ContentLevel.TITLE_AND_TEXT ||
        frame.occurrence != observation.occurrence || frame.sequence != observation.revision ||
        frame.content.source != observation.source) return null
    val finding = observation.finding
    val template = finding.hudTemplate() ?: return null
    val state = finding.state
    val admitted = finding.fields.filterKeys {
        it in template.fields && (it != REMAINING_SECONDS || clockTtlMs != null &&
            state in setOf(ContextState.REST_ACTIVE, ContextState.TIMER_ACTIVE))
    }
    return ContextHud(template, state, admitted, clockTtlMs?.takeIf { REMAINING_SECONDS in admitted })
}

internal fun ContextFinding.hudTemplate(): HudTemplate? {
    if (confidence != ContextConfidence.MEDIUM && confidence != ContextConfidence.HIGH) return null
    // The neutral layout (state null, no fields) is produced only for CONTEXT_CONTINUITY. 19D.1.3 retired INSTRUCTION_STALE: it was
    // internal (never on the wire) and had no producer since 19D.1.2; plugins keep drawing a neutral context from any app version.
    val neutral = state == null && fields.isEmpty() && reason == ContextReason.CONTEXT_CONTINUITY
    return when (category) {
        ContextCategory.WORKOUT -> HudTemplate.WORKOUT.takeIf {
            neutral || state == ContextState.WORKOUT_ENDED || EXERCISE in fields || SET in fields
        }
        ContextCategory.WORKOUT_REST -> HudTemplate.REST
        ContextCategory.NAVIGATION -> HudTemplate.NAVIGATION.takeIf {
            neutral || state == ContextState.ARRIVED || state == ContextState.NAVIGATING && INSTRUCTION in fields
        }
        ContextCategory.PUBLIC_TRANSPORT -> HudTemplate.TRANSIT.takeIf {
            neutral || LINE in fields || STOP in fields && state == ContextState.ALIGHTING
        }
        ContextCategory.TIMER -> HudTemplate.TIMER
        ContextCategory.MESSAGE -> HudTemplate.MESSAGE
        ContextCategory.CALL -> HudTemplate.CALL
        ContextCategory.MEDIA -> HudTemplate.MEDIA
        else -> null // These categories reuse the basic card with the resolved icon.
    }
}
