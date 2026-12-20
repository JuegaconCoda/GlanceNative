// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative.presentation

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import com.glancenative.R
import androidx.annotation.StringRes

/**
 * 19B.1A: free placement of the HUD elements, the Android side of `apps/even-hub/src/hud-placement.ts`.
 *
 * The Even Hub SDK places every container by absolute integer coordinates on the 576 × 288 G2 canvas, so the title,
 * clock, battery group, icon and text block can all move. The numbers below are the `placement` section of
 * `assets/presentation/hud.json` (read by the plugin); HudPlacementTest checks that both stay identical and replays the
 * shared geometry fixture `apps/even-hub/test/fixtures/placement-cases.json` against this code.
 */
internal object HudPlacement {
    const val W = 576
    const val H = 288
    const val STEP = 2
    const val TOLERANCE = 4
    const val TITLE_MIN = 200; const val TITLE_MAX = 408; const val TITLE_H = 38
    const val PIN_INSET = 22; const val PIN_DY = 9; const val PIN_SIZE = 20
    const val CLOCK_W = 132; const val CLOCK_H = 38
    const val POWER_W = 124; const val POWER_H = 20; const val POWER_TEXT_W = 244; const val POWER_TEXT_H = 40
    const val POWER_TEXT_DX = 120; const val POWER_TEXT_DY = 9; const val POWER_MAX_Y = 248
    const val BODY_MIN_W = 240; const val BODY_MIN_H = 82; const val CAPTION_H = 34
    const val FOOT_X = 22; const val FOOT_COMPACT_Y = 228; const val FOOT_EXPANDED_Y = 245; const val FOOT_W = 400; const val FOOT_H = 40
    /** Default anchors: exactly where the original HUD draws the title, the clock and the battery group (compact). */
    val DEFAULTS = HudAnchors(22, 8, 434, 8, 430, 237)

    fun titleWidth(x: Int) = min(TITLE_MAX, W - x)
    fun foot(expanded: Boolean) = Box(FOOT_X, if (expanded) FOOT_EXPANDED_Y else FOOT_COMPACT_Y, FOOT_W, FOOT_H)

    fun place(layout: HudLayout, pinned: Boolean): Placed {
        val a = layout.anchors ?: DEFAULTS
        val inset = if (pinned) PIN_INSET else 0
        return Placed(
            title = Box(a.titleX + inset, a.titleY, titleWidth(a.titleX) - inset, TITLE_H),
            pin = Box(a.titleX, a.titleY + PIN_DY, PIN_SIZE, PIN_SIZE), titleInset = inset,
            clock = Box(a.clockX, a.clockY, CLOCK_W, CLOCK_H),
            power = Box(a.powerX, a.powerY, POWER_W, POWER_H),
            powerText = Box(max(0, a.powerX - POWER_TEXT_DX), a.powerY - POWER_TEXT_DY, POWER_TEXT_W, POWER_TEXT_H),
            body = Box(layout.x, layout.y, layout.width, layout.height),
            caption = Box(layout.x, layout.y - CAPTION_H, layout.width, CAPTION_H),
            icon = Box(layout.iconX, layout.iconY, layout.iconSize, layout.iconSize),
        )
    }

    /** Same list, order and kinds as `placementIssues` in the plugin. */
    fun issues(layout: HudLayout, captioned: Boolean): List<Issue> {
        val placed = place(layout, false)
        val a = layout.anchors ?: DEFAULTS
        val issues = mutableListOf<Issue>()
        fun bounds(element: String, ok: Boolean) { if (!ok) issues += Issue(IssueKind.BOUNDS, listOf(element)) }
        bounds("text", layout.width >= BODY_MIN_W && layout.height >= BODY_MIN_H && placed.body.inside &&
            (!captioned || !layout.caption || placed.caption.y >= 0))
        bounds("icon", layout.iconSize in HudLayout.sizes && placed.icon.inside)
        bounds("title", titleWidth(a.titleX) >= TITLE_MIN && placed.title.copy(w = titleWidth(a.titleX)).inside && placed.pin.inside)
        bounds("clock", placed.clock.inside)
        bounds("battery", placed.power.inside && a.powerY >= POWER_TEXT_DY && a.powerY <= POWER_MAX_Y && placed.powerText.inside)
        for (expanded in listOf(false, true)) {
            val texts = mutableListOf("title" to placed.title, "text" to placed.body, "clock" to placed.clock, "footer" to foot(expanded))
            if (captioned && layout.caption) texts += "caption" to placed.caption
            for (i in texts.indices) for (j in i + 1 until texts.size) {
                val pair = listOf(texts[i].first, texts[j].first)
                if (texts[i].second.overlaps(texts[j].second) && issues.none { it.kind == IssueKind.CONFLICT && it.elements == pair })
                    issues += Issue(IssueKind.CONFLICT, pair)
            }
            val images = listOf("icon" to placed.icon, "battery" to placed.power)
            for ((image, rect) in images) for ((other, area) in texts + images) {
                val pair = listOf(image, other)
                if (image != other && rect.overlaps(area) && issues.none { it.elements == pair || it.elements == pair.reversed() })
                    issues += Issue(IssueKind.COVERED, pair)
            }
        }
        return issues
    }

    fun drawable(layout: HudLayout, captioned: Boolean) = issues(layout, captioned).none { it.kind != IssueKind.COVERED }

    /** Snap a coordinate to the guides that are within reach: HUD centre, margins and the edges of other elements. */
    fun snap(value: Int, size: Int, guides: List<Int>, reach: Int = 6): Int {
        var best = value; var distance = reach + 1
        for (guide in guides) for (candidate in listOf(guide, guide - size, guide - size / 2)) {
            val d = abs(candidate - value)
            if (d < distance) { distance = d; best = candidate }
        }
        return best
    }
}

internal data class Box(val x: Int, val y: Int, val w: Int, val h: Int) {
    val inside get() = x >= 0 && y >= 0 && x + w <= HudPlacement.W && y + h <= HudPlacement.H
    fun overlaps(o: Box) = min(x + w, o.x + o.w) - max(x, o.x) > HudPlacement.TOLERANCE &&
        min(y + h, o.y + o.h) - max(y, o.y) > HudPlacement.TOLERANCE
}

internal data class Placed(val title: Box, val pin: Box, val titleInset: Int, val clock: Box, val power: Box, val powerText: Box,
    val body: Box, val caption: Box, val icon: Box)

internal enum class IssueKind { BOUNDS, CONFLICT, COVERED }
internal data class Issue(val kind: IssueKind, val elements: List<String>)

/** Anchors of the three elements that design v1 could not move. */
internal data class HudAnchors(val titleX: Int, val titleY: Int, val clockX: Int, val clockY: Int, val powerX: Int, val powerY: Int)

/** The five elements of the "Distribución del HUD" editor. The battery group always moves as one unit. */
internal enum class HudElement(@StringRes val title: Int, val key: String) {
    TEXT(R.string.hud_element_text, "text"), ICON(R.string.hud_element_icon, "icon"), TITLE(R.string.hud_element_title, "title"), CLOCK(R.string.hud_element_clock, "clock"), BATTERY(R.string.hud_element_battery, "battery");

    fun box(layout: HudLayout): Box = HudPlacement.place(layout, false).let {
        when (this) {
            TEXT -> it.body; ICON -> it.icon; TITLE -> it.title.copy(w = HudPlacement.titleWidth((layout.anchors ?: HudPlacement.DEFAULTS).titleX))
            CLOCK -> it.clock; BATTERY -> it.power
        }
    }

    /** Move to a top-left corner, clamped to where the element fits inside the HUD. Rounds to the 2 px editor step. */
    fun move(layout: HudLayout, left: Int, top: Int): HudLayout {
        val x = left - left.mod(HudPlacement.STEP); val y = top - top.mod(HudPlacement.STEP)
        // Any move in this editor makes the template a v2 layout (free placement). An older plugin still receives the
        // v1 part when it fits the original columns (HudLayout.v1OrNull).
        val free = layout.withAnchors(layout.anchors ?: HudPlacement.DEFAULTS)
        return when (this) {
            TEXT -> free.moveBody(x, y)
            ICON -> free.moveIcon(x, y)
            else -> {
                val a = layout.anchors ?: HudPlacement.DEFAULTS
                val placed = layout.withAnchors(a)
                placed.copy(anchors = when (this) {
                    TITLE -> a.copy(titleX = x.coerceIn(0, HudPlacement.W - HudPlacement.TITLE_MIN), titleY = y.coerceIn(0, HudPlacement.H - HudPlacement.TITLE_H))
                    CLOCK -> a.copy(clockX = x.coerceIn(0, HudPlacement.W - HudPlacement.CLOCK_W), clockY = y.coerceIn(0, HudPlacement.H - HudPlacement.CLOCK_H))
                    else -> a.copy(powerX = x.coerceIn(0, HudPlacement.W - HudPlacement.POWER_W), powerY = y.coerceIn(HudPlacement.POWER_TEXT_DY, HudPlacement.POWER_MAX_Y))
                })
            }
        }
    }

    /** Back to the position of the original HUD, leaving the other elements where they are. */
    fun reset(layout: HudLayout): HudLayout {
        val defaults = HudLayout()
        return when (this) {
            TEXT -> if (layout.anchors == null) layout.copy(x = defaults.x, y = defaults.y, width = defaults.width, height = defaults.height)
                else layout.moveBody(defaults.x, defaults.y).resize(defaults.width, defaults.height)
            ICON -> layout.copy(iconX = defaults.iconX, iconY = defaults.iconY, iconSize = defaults.iconSize)
            TITLE -> move(layout, HudPlacement.DEFAULTS.titleX, HudPlacement.DEFAULTS.titleY)
            CLOCK -> move(layout, HudPlacement.DEFAULTS.clockX, HudPlacement.DEFAULTS.clockY)
            BATTERY -> move(layout, HudPlacement.DEFAULTS.powerX, HudPlacement.DEFAULTS.powerY)
        }
    }

    /**
     * Closest position (on the 2 px grid) where this element no longer makes any text unreadable, or null. It prefers a
     * position that also keeps [CLEARANCE] pixels from every other text, so the suggestion is not just legal but tidy.
     */
    fun nearestReadable(layout: HudLayout, captioned: Boolean): HudLayout? {
        val start = box(layout)
        var fallback: HudLayout? = null
        var fallbackRadius = 0
        for (radius in HudPlacement.STEP..HudPlacement.W step HudPlacement.STEP) {
            // A tidy spot is only worth it close to the first readable one; otherwise take the nearest readable.
            if (fallback != null && radius > fallbackRadius + 40) return fallback
            val ring = (-radius..radius step HudPlacement.STEP).flatMap { dy -> listOf(-radius to dy, radius to dy) } +
                (-radius + HudPlacement.STEP until radius step HudPlacement.STEP).flatMap { dx -> listOf(dx to -radius, dx to radius) }
            for ((dx, dy) in ring) {
                val candidate = move(layout, start.x + dx, start.y + dy)
                if (box(candidate).let { it.x != start.x + dx || it.y != start.y + dy } || !HudPlacement.drawable(candidate, captioned)) continue
                if (clear(candidate, captioned)) return candidate
                if (fallback == null) { fallback = candidate; fallbackRadius = radius }
            }
        }
        return fallback
    }

    /** No other text within [CLEARANCE] pixels of this element (texts only; images may sit close). */
    private fun clear(layout: HudLayout, captioned: Boolean): Boolean {
        val own = box(layout).let { Box(it.x - CLEARANCE, it.y - CLEARANCE, it.w + 2 * CLEARANCE, it.h + 2 * CLEARANCE) }
        val placed = HudPlacement.place(layout, false)
        val texts = listOfNotNull(placed.title.takeIf { this != TITLE }, placed.body.takeIf { this != TEXT }, placed.clock.takeIf { this != CLOCK },
            HudPlacement.foot(false), HudPlacement.foot(true), placed.caption.takeIf { captioned && layout.caption && this != TEXT })
        return texts.none { other -> minOf(own.x + own.w, other.x + other.w) > maxOf(own.x, other.x) && minOf(own.y + own.h, other.y + other.h) > maxOf(own.y, other.y) }
    }

    companion object {
        /** Margin a suggested position keeps from other texts (editor only; the plugin rule is [HudPlacement.TOLERANCE]). */
        const val CLEARANCE = 6
        fun of(key: String) = entries.first { it.key == key }
    }
}
