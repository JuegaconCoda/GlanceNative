// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative.presentation

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.glancenative.InlineNote
import com.glancenative.SettingToggle
import com.glancenative.Tone
import com.glancenative.Visual
import kotlin.math.roundToInt
import androidx.compose.ui.res.stringResource
import com.glancenative.R

/**
 * Entry shared by the pencil button of Sesión and Ajustes → Personalización (19B.1A): HUD customisation, and the filter
 * rules. The advanced rule editor belongs to the next phase, so "Reglas de filtros" opens the per-app filters that
 * already exist in Aplicaciones and says so.
 */
@Composable
internal fun HudCustomizationHome(close: () -> Unit, openEditor: () -> Unit, openFilters: () -> Unit) {
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        BackHandler(enabled = true) { close() }
        Surface(Modifier.fillMaxSize(), color = Visual.background) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.hud_personalization), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f).semantics { heading() })
                    TextButton(onClick = close) { Text(stringResource(R.string.action_close)) }
                }
                HomeEntry(Icons.Outlined.Edit, stringResource(R.string.hud_home_editor),
                    stringResource(R.string.hud_home_editor_text), openEditor)
                HomeEntry(Icons.AutoMirrored.Outlined.List, stringResource(R.string.rules_title),
                    stringResource(R.string.hud_home_rules_text), openFilters)
            }
        }
    }
}

@Composable
private fun HomeEntry(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, description: String, open: () -> Unit) {
    Surface(Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = stringResource(R.string.entry_open, title), onClick = open),
        shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(Modifier.padding(16.dp).heightIn(min = 48.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(description, color = Visual.muted, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

/** Readable name of an element key used by [HudPlacement.issues]. */
@Composable
internal fun elementName(key: String): String = when (key) {
    "text" -> R.string.hud_name_text; "icon" -> R.string.hud_name_icon; "title" -> R.string.hud_name_title; "clock" -> R.string.hud_name_clock
    "battery" -> R.string.hud_name_battery; "footer" -> R.string.hud_name_footer; "caption" -> R.string.hud_name_caption; else -> null
}?.let { stringResource(it) } ?: key

/** Plain-language report of the problems of a layout. Covered images are a warning; text over text blocks saving. */
@Composable
internal fun issueText(issue: Issue): String = when (issue.kind) {
    IssueKind.BOUNDS -> stringResource(R.string.hud_issue_bounds, elementName(issue.elements[0]).replaceFirstChar(Char::uppercase))
    IssueKind.CONFLICT -> stringResource(R.string.hud_issue_conflict, elementName(issue.elements[0]).replaceFirstChar(Char::uppercase), elementName(issue.elements[1]))
    IssueKind.COVERED -> stringResource(R.string.hud_issue_covered, elementName(issue.elements[0]).replaceFirstChar(Char::uppercase), elementName(issue.elements[1]))
}

/**
 * "Distribución del HUD" (19B.1A): select, drag or nudge the five elements over a 576 × 288 preview drawn with the same
 * rectangles the plugin uses ([HudPlacement.place]). Edits stay local until the template is saved and applied.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PlacementEditor(category: HudCategory, layout: HudLayout, pixels: String, history: HudHistory<HudLayout>,
    change: (HudLayout) -> Unit, readOnly: Boolean = false, replace: (HudHistory<HudLayout>) -> Unit) {
    var selectedKey by rememberSaveable { mutableStateOf(HudElement.TEXT.key) }
    val selected = HudElement.of(selectedKey)
    var guides by rememberSaveable { mutableStateOf(true) }
    var snap by rememberSaveable { mutableStateOf(true) }
    var expanded by rememberSaveable { mutableStateOf(false) }
    var pinned by rememberSaveable { mutableStateOf(false) }
    var drag by remember { mutableStateOf<HudLayout?>(null) }
    val currentLayout by rememberUpdatedState(layout)
    val commit by rememberUpdatedState(change)
    val snapping by rememberUpdatedState(snap)
    val preview = drag ?: layout
    val captioned = category != HudCategory.GENERIC
    val issues = remember(preview, captioned) { HudPlacement.issues(preview, captioned) }
    val flagged = issues.filter { it.kind != IssueKind.COVERED }.flatMap { it.elements }.toSet()
    val placed = HudPlacement.place(preview, pinned)
    val rounded = RoundedCornerShape(14.dp)
    fun guidesFor(element: HudElement, value: HudLayout, horizontal: Boolean): List<Int> {
        val others = HudElement.entries.filter { it != element }.map { it.box(value) }
        return if (horizontal) listOf(8, HudPlacement.W / 2, HudPlacement.W - 8) + others.flatMap { listOf(it.x, it.x + it.w) }
            else listOf(8, HudPlacement.H / 2, HudPlacement.H - 8) + others.flatMap { listOf(it.y, it.y + it.h) }
    }
    fun moveTo(element: HudElement, value: HudLayout, left: Int, top: Int, snapped: Boolean): HudLayout {
        val box = element.box(value)
        val x = if (snapped) HudPlacement.snap(left, box.w, guidesFor(element, value, true)) else left
        val y = if (snapped) HudPlacement.snap(top, box.h, guidesFor(element, value, false)) else top
        return element.move(value, x, y)
    }

    Text(stringResource(R.string.hud_layout_title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
    Text(if (readOnly) stringResource(R.string.hud_layout_readonly) else
        stringResource(R.string.hud_layout_help),
        color = Visual.muted, style = MaterialTheme.typography.bodySmall)
    val previewLabel = stringResource(R.string.hud_preview_label, stringResource(selected.title))
    // Capped width: in landscape a full-width 2:1 preview would be taller than the visible area and hard to drag in.
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
    BoxWithConstraints(Modifier.widthIn(max = 440.dp).fillMaxWidth().aspectRatio(2f).background(Visual.display.lens, rounded).border(1.dp, Visual.display.grid, rounded)
        .semantics { contentDescription = previewLabel }) {
        val scale = maxWidth.value / HudPlacement.W
        // Read-only (a category on Original, 19B.1A.1): no gestures, the preview only shows the inherited General layout.
        Canvas(Modifier.matchParentSize().pointerInput(readOnly) { if (readOnly) return@pointerInput
            var start = HudLayout(); var element = HudElement.TEXT; var dx = 0f; var dy = 0f
            detectDragGestures(onDragStart = { point ->
                val factor = size.width / HudPlacement.W.toFloat()
                val x = (point.x / factor).roundToInt(); val y = (point.y / factor).roundToInt()
                start = currentLayout; dx = 0f; dy = 0f
                // Small elements first, and a touch area of at least 48 HUD pixels around each one.
                val hit = listOf(HudElement.CLOCK, HudElement.BATTERY, HudElement.ICON, HudElement.TITLE, HudElement.TEXT).firstOrNull { item ->
                    val b = item.box(start); val padX = maxOf(0, (48 - b.w) / 2); val padY = maxOf(0, (48 - b.h) / 2)
                    x in (b.x - padX)..(b.x + b.w + padX) && y in (b.y - padY)..(b.y + b.h + padY)
                }
                if (hit != null) { element = hit; selectedKey = hit.key; drag = start }
            }, onDragEnd = { drag?.let(commit); drag = null }, onDragCancel = { drag = null }) { event, delta ->
                if (drag != null) {
                    event.consume(); dx += delta.x; dy += delta.y
                    val factor = size.width / HudPlacement.W.toFloat()
                    val box = element.box(start)
                    drag = moveTo(element, start, box.x + (dx / factor).roundToInt(), box.y + (dy / factor).roundToInt(), snapping)
                }
            }
        }) {
            val s = size.width / HudPlacement.W
            if (guides) {
                val dash = PathEffect.dashPathEffect(floatArrayOf(6f, 6f))
                drawLine(Visual.display.grid, Offset(HudPlacement.W / 2 * s, 0f), Offset(HudPlacement.W / 2 * s, size.height), 1f, pathEffect = dash)
                drawLine(Visual.display.grid, Offset(0f, HudPlacement.H / 2 * s), Offset(size.width, HudPlacement.H / 2 * s), 1f, pathEffect = dash)
                drawRect(Visual.display.grid, Offset(8 * s, 8 * s), Size((HudPlacement.W - 16) * s, (HudPlacement.H - 16) * s), style = Stroke(1f, pathEffect = dash))
            }
            drawPixelIcon(pixels, Offset(placed.icon.x * s, placed.icon.y * s), placed.icon.w * s)
            if (pinned) drawRect(Visual.display.ink, Offset(placed.pin.x * s, (placed.pin.y + 4) * s), Size(12 * s, 12 * s))
            // Battery group: three short gauges, like the plugin image (glasses, ring, phone).
            for (index in 0 until 3) for (bar in 0 until 4) {
                val x = placed.power.x + 4 + index * 40 + 14 + bar * 5
                drawRect(Visual.display.ink.copy(alpha = if (bar < 3) 1f else .3f), Offset(x * s, (placed.power.y + 5) * s), Size(3 * s, 10 * s))
            }
            for (element in HudElement.entries) {
                val b = element.box(preview)
                val color = when {
                    element.key in flagged -> Color(0xFFE5484D)
                    element == selected -> Visual.display.ink
                    else -> Color.Transparent
                }
                if (color != Color.Transparent) drawRect(color, Offset(b.x * s, b.y * s), Size(b.w * s, b.h * s), style = Stroke(if (element == selected) 2.5f else 1.5f))
            }
        }
        val ink = Visual.display.ink
        // The glasses clock follows the app language and the phone's 12/24 h setting (Q3); so does the preview. The
        // environment's locale is the app language, so the 12 h sample comes from the same resources as the rest.
        val context = androidx.compose.ui.platform.LocalContext.current
        val hours24 = remember(context) { com.glancenative.LanguagePreference.environment(context).clock == "24" }
        val sampleClock = stringResource(if (hours24) R.string.hud_sample_clock_24 else R.string.hud_sample_clock_12)
        Text(if (pinned) stringResource(R.string.hud_sample_pinned) else stringResource(R.string.hud_sample), Modifier.offset((placed.title.x * scale).dp, ((placed.title.y + 6) * scale).dp),
            color = ink, fontSize = (17 * scale).sp, maxLines = 1)
        Text(sampleClock, Modifier.offset(((placed.clock.x + 4) * scale).dp, ((placed.clock.y + 6) * scale).dp), color = ink, fontSize = (17 * scale).sp)
        if (preview.caption && captioned) Text(if (category == HudCategory.GENERAL) stringResource(R.string.hud_caption) else stringResource(category.caption), Modifier.offset((placed.caption.x * scale).dp, ((placed.caption.y + 6) * scale).dp),
            color = ink, fontSize = (16 * scale).sp, maxLines = 1)
        Box(Modifier.offset((placed.body.x * scale).dp, (placed.body.y * scale).dp)
            .size((placed.body.w * scale).dp, (placed.body.h * scale).dp).border(1.dp, ink.copy(alpha = .6f), RoundedCornerShape(4.dp))
            .padding((10 * scale).dp)) {
            val lines = ((preview.height - 16) / 28).coerceIn(2, if (expanded) 4 else 3)
            Text(stringResource(category.sample), color = ink.copy(alpha = preview.brightness / 4f), fontSize = (22 * scale).sp,
                lineHeight = (28 * scale).sp, fontFamily = FontFamily.Monospace, maxLines = lines, overflow = TextOverflow.Ellipsis)
        }
        val foot = HudPlacement.foot(expanded)
        Text(stringResource(R.string.hud_sample_footer), Modifier.offset((foot.x * scale).dp, ((foot.y + 8) * scale).dp), color = ink.copy(alpha = .7f), fontSize = (16 * scale).sp)
    }
    }
    if (readOnly) return
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        HudElement.entries.forEach { element ->
            val selectLabel = stringResource(R.string.hud_select_element, stringResource(element.title))
            FilterChip(element == selected, { selectedKey = element.key }, { Text(stringResource(element.title)) },
                modifier = Modifier.semantics { contentDescription = selectLabel })
        }
    }
    val box = selected.box(layout)
    val step = HudPlacement.STEP
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.hud_position, stringResource(selected.title), box.x, box.y), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Nudge(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, stringResource(R.string.hud_move_left, stringResource(selected.title))) { change(selected.move(layout, box.x - step, box.y)) }
        Nudge(Icons.Outlined.KeyboardArrowUp, stringResource(R.string.hud_move_up, stringResource(selected.title))) { change(selected.move(layout, box.x, box.y - step)) }
        Nudge(Icons.Outlined.KeyboardArrowDown, stringResource(R.string.hud_move_down, stringResource(selected.title))) { change(selected.move(layout, box.x, box.y + step)) }
        Nudge(Icons.AutoMirrored.Outlined.KeyboardArrowRight, stringResource(R.string.hud_move_right, stringResource(selected.title))) { change(selected.move(layout, box.x + step, box.y)) }
    }
    Text(stringResource(R.string.hud_step_note, step, HudPlacement.W, HudPlacement.H),
        color = Visual.muted, style = MaterialTheme.typography.bodySmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(guides, { guides = !guides }, { Text(stringResource(R.string.hud_guides)) })
        FilterChip(snap, { snap = !snap }, { Text(stringResource(R.string.hud_snap)) })
        FilterChip(expanded, { expanded = !expanded }, { Text(if (expanded) stringResource(R.string.hud_view_expanded) else stringResource(R.string.hud_view_compact)) })
        FilterChip(pinned, { pinned = !pinned }, { Text(stringResource(R.string.hud_pinned_card)) })
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        TextButton(onClick = { change(moveTo(selected, layout, (HudPlacement.W - box.w) / 2, box.y, false)) }) { Text(stringResource(R.string.hud_center)) }
        TextButton(onClick = { change(selected.reset(layout)) }) { Text(stringResource(R.string.hud_reset_position)) }
    }
    when (selected) {
        HudElement.TEXT -> {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PlacementNumber(stringResource(R.string.hud_width), layout.width, Modifier.weight(1f)) { change(layout.resize(it, layout.height)) }
                PlacementNumber(stringResource(R.string.hud_height), layout.height, Modifier.weight(1f)) { change(layout.resize(layout.width, it)) }
            }
            PlacementChoice(stringResource(R.string.hud_text_brightness), layout.brightness.toString(), listOf(2, 3, 4), { it.toString() }) { change(layout.copy(brightness = it)) }
            if (captioned) SettingToggle(stringResource(R.string.hud_show_caption), layout.caption) { change(layout.copy(caption = it).let { next ->
                if (next.anchors != null && it && next.y < HudPlacement.CAPTION_H) next.moveBody(next.x, HudPlacement.CAPTION_H) else next }) }
        }
        HudElement.ICON -> PlacementChoice(stringResource(R.string.hud_size), "${layout.iconSize} px", HudLayout.sizes, { "$it px" }) { change(layout.resizeIcon(it)) }
        HudElement.BATTERY -> Text(stringResource(R.string.hud_battery_note),
            color = Visual.muted, style = MaterialTheme.typography.bodySmall)
        HudElement.TITLE -> Text(stringResource(R.string.hud_title_note),
            color = Visual.muted, style = MaterialTheme.typography.bodySmall)
        HudElement.CLOCK -> Text(stringResource(R.string.hud_clock_note), color = Visual.muted, style = MaterialTheme.typography.bodySmall)
    }
    issues.forEach { issue -> InlineNote(issueText(issue), if (issue.kind == IssueKind.COVERED) Tone.Warning else Tone.Error) }
    if (issues.any { it.kind != IssueKind.COVERED }) {
        val culprit = issues.first { it.kind != IssueKind.COVERED }.elements.firstOrNull { key -> HudElement.entries.any { it.key == key } && key == selected.key }
            ?: issues.first { it.kind != IssueKind.COVERED }.elements.firstOrNull { key -> HudElement.entries.any { it.key == key } }
        val fix = culprit?.let { HudElement.of(it).nearestReadable(layout, captioned) }
        if (fix != null) OutlinedButton(onClick = { change(fix) }, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.hud_move_readable, elementName(culprit)))
        }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        TextButton(onClick = { replace(history.undo()) }, enabled = history.canUndo) { Text(stringResource(R.string.hud_undo)) }
        TextButton(onClick = { replace(history.redo()) }, enabled = history.canRedo) { Text(stringResource(R.string.hud_redo)) }
        TextButton(onClick = { change(HudLayout()) }) { Text(stringResource(R.string.hud_reset_layout)) }
    }
}

@Composable
private fun Nudge(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, action: () -> Unit) {
    FilledTonalIconButton(onClick = action, modifier = Modifier.size(48.dp)) { Icon(icon, contentDescription = label) }
}

@Composable
private fun PlacementNumber(label: String, value: Int, modifier: Modifier, change: (Int) -> Unit) {
    var input by rememberSaveable(value, label) { mutableStateOf(value.toString()) }
    Column(modifier) {
        OutlinedTextField(input, { input = it.filter(Char::isDigit).take(3) }, label = { Text(label) }, singleLine = true,
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number))
        if (input != value.toString()) TextButton(onClick = { input.toIntOrNull()?.let(change); input = value.toString() }, enabled = input.isNotEmpty()) { Text(stringResource(R.string.hud_adjust)) }
    }
}

@Composable
private fun <T> PlacementChoice(title: String, current: String, items: List<T>, name: (T) -> String, pick: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        com.glancenative.SelectorRow(title, current) { open = true }
        DropdownMenu(open, { open = false }) {
            items.forEach { item -> DropdownMenuItem(text = { Text(name(item)) }, onClick = { open = false; pick(item) }) }
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawPixelIcon(pixels: String, origin: Offset, side: Float) {
    val cell = side / 12f
    pixels.forEachIndexed { index, pixel ->
        val intensity = pixel.digitToInt(16)
        if (intensity > 0) drawRect(Visual.display.ink.copy(alpha = intensity / 15f), origin + Offset(index % 12 * cell, index / 12 * cell), Size(cell, cell))
    }
}
