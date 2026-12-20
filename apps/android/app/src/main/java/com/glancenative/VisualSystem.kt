// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.res.stringResource

/**
 * GlanceNative visual system (phase 18.5B-UI).
 *
 * One quiet neutral palette tinted toward the green of the G2 display, in a light and a dark scheme that follow the
 * system. Colour carries meaning only through [Tone], and every tone is paired with a glyph and a word, never colour
 * alone. Surfaces are flat tonal fills (no borders, gradients or shadows); hierarchy comes from type and spacing.
 *
 * The colour accessors resolve from the current Material scheme, so they are only valid in a composable context.
 * [display] is the exception: it paints the simulated monochrome G2 lens and must look the same in both themes.
 */
internal object Visual {
    val background: Color @Composable get() = MaterialTheme.colorScheme.background
    val panel: Color @Composable get() = MaterialTheme.colorScheme.surfaceContainerLow
    val surface: Color @Composable get() = MaterialTheme.colorScheme.surfaceContainer
    val line: Color @Composable get() = MaterialTheme.colorScheme.outlineVariant
    val ink: Color @Composable get() = MaterialTheme.colorScheme.onBackground
    val muted: Color @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
    /** Accent for text and glyphs on a panel: deep green in light, mint in dark. Both pass 4.5:1 on [panel]. */
    val light: Color @Composable get() = MaterialTheme.colorScheme.primary
    val green: Color @Composable get() = MaterialTheme.colorScheme.primary

    // Spacing scale (4 dp base): 4 · 8 · 12 · 16 · 24 · 32.
    val gap = 12.dp
    val gutter = 16.dp
    val section = 24.dp
    val radius = 20.dp
    val inset = RoundedCornerShape(14.dp)
    /** Minimum touch target. */
    val touch = 48.dp

    /** Simulated G2 lens. Fixed on purpose: the real display is monochrome green on black in any app theme. */
    object display {
        val lens = Color(0xFF09110D)
        val ink = Color(0xFF83E7AB)
        val grid = Color(0xFF354B3C)
        val frame = Color(0xFF59836A)
    }
}

internal enum class Tone { Ok, Warning, Error, Info, Neutral }

private val Warning = Color(0xFF8A5300) to Color(0xFFF2B866)
private val WarningContainer = Color(0xFFFFE9C7) to Color(0xFF3F2C0A)

@Composable
internal fun Tone.color(): Color = when (this) {
    Tone.Ok, Tone.Info -> MaterialTheme.colorScheme.primary
    Tone.Warning -> if (LocalDarkTheme.current) Warning.second else Warning.first
    Tone.Error -> MaterialTheme.colorScheme.error
    Tone.Neutral -> MaterialTheme.colorScheme.onSurfaceVariant
}

@Composable
internal fun Tone.container(): Color = when (this) {
    Tone.Ok, Tone.Info -> MaterialTheme.colorScheme.primaryContainer
    Tone.Warning -> if (LocalDarkTheme.current) WarningContainer.second else WarningContainer.first
    Tone.Error -> MaterialTheme.colorScheme.errorContainer
    Tone.Neutral -> MaterialTheme.colorScheme.surfaceContainerHigh
}

private val lightScheme = lightColorScheme(
    primary = Color(0xFF16643F), onPrimary = Color.White,
    primaryContainer = Color(0xFFD3EEDC), onPrimaryContainer = Color(0xFF0B3A22),
    secondary = Color(0xFF4A6354), onSecondary = Color.White,
    secondaryContainer = Color(0xFFDCE8E0), onSecondaryContainer = Color(0xFF1B2D22),
    tertiary = Color(0xFF3D6470), onTertiary = Color.White,
    background = Color(0xFFF3F6F2), onBackground = Color(0xFF131A15),
    surface = Color(0xFFF3F6F2), onSurface = Color(0xFF131A15),
    surfaceVariant = Color(0xFFE3EBE5), onSurfaceVariant = Color(0xFF4E5B53),
    surfaceTint = Color(0xFF16643F),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color.White,
    surfaceContainer = Color(0xFFEAF0EB), surfaceContainerHigh = Color(0xFFE1E9E3), surfaceContainerHighest = Color(0xFFD8E2DB),
    outline = Color(0xFF6C7A71), outlineVariant = Color(0xFFD3DDD6),
    error = Color(0xFFB3261E), onError = Color.White, errorContainer = Color(0xFFFADAD6), onErrorContainer = Color(0xFF410E0B),
)

private val darkScheme = darkColorScheme(
    primary = Color(0xFF7FDBA6), onPrimary = Color(0xFF003920),
    primaryContainer = Color(0xFF14432B), onPrimaryContainer = Color(0xFFC6F0D5),
    secondary = Color(0xFFB4CCBB), onSecondary = Color(0xFF203428),
    secondaryContainer = Color(0xFF2B3F32), onSecondaryContainer = Color(0xFFD0E8D8),
    tertiary = Color(0xFF9FCAD6), onTertiary = Color(0xFF003642),
    background = Color(0xFF0E1310), onBackground = Color(0xFFE4EBE6),
    surface = Color(0xFF0E1310), onSurface = Color(0xFFE4EBE6),
    surfaceVariant = Color(0xFF26302A), onSurfaceVariant = Color(0xFFA3B0A8),
    surfaceTint = Color(0xFF7FDBA6),
    surfaceContainerLowest = Color(0xFF0A0E0B), surfaceContainerLow = Color(0xFF161D18),
    surfaceContainer = Color(0xFF1D2620), surfaceContainerHigh = Color(0xFF26312A), surfaceContainerHighest = Color(0xFF2F3B34),
    outline = Color(0xFF7D8B83), outlineVariant = Color(0xFF2F3B34),
    error = Color(0xFFFFB4AB), onError = Color(0xFF690005), errorContainer = Color(0xFF5C1511), onErrorContainer = Color(0xFFFFDAD6),
)

private val eiType = Typography(
    headlineMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 28.sp, lineHeight = 34.sp, letterSpacing = (-.3).sp),
    headlineSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 22.sp, lineHeight = 28.sp),
    titleLarge = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 20.sp, lineHeight = 26.sp),
    titleMedium = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 22.sp),
    titleSmall = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 21.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 18.sp),
    labelLarge = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp),
    labelMedium = TextStyle(fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp),
)

/** Whether the app is drawn dark (19A.1: may differ from the system when the user picks Light or Dark). */
internal val LocalDarkTheme = androidx.compose.runtime.staticCompositionLocalOf { false }

@Composable
internal fun ThemeMode.isDark(): Boolean = when (this) {
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
}

/** Same green palettes as always; only the choice between the light and dark scheme follows the user's setting. */
@Composable
internal fun IntelligenceTheme(mode: ThemeMode = ThemeMode.SYSTEM, content: @Composable () -> Unit) {
    val dark = mode.isDark()
    androidx.compose.runtime.CompositionLocalProvider(LocalDarkTheme provides dark) {
    MaterialTheme(
        colorScheme = if (dark) darkScheme else lightScheme, typography = eiType,
        shapes = Shapes(small = RoundedCornerShape(8.dp), medium = Visual.inset, large = RoundedCornerShape(Visual.radius),
            extraLarge = RoundedCornerShape(28.dp)),
        content = content,
    )
    }
}

/** Flat tonal container. Use one per task, not one per item: list rows live inside it. */
@Composable
internal fun Panel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = Visual.panel) {
        Column(Modifier.fillMaxWidth().padding(Visual.gutter), verticalArrangement = Arrangement.spacedBy(Visual.gap), content = content)
    }
}

@Composable
internal fun PageHeading(title: String, description: String? = null) {
    Column(Modifier.padding(top = 8.dp, bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
        description?.let { Text(it, color = Visual.muted, style = MaterialTheme.typography.bodyMedium) }
    }
}

@Composable
internal fun SectionTitle(title: String, modifier: Modifier = Modifier) {
    Text(title, modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
}

/** Small state glyph. Shape differs per tone, so the state never depends on colour alone. */
@Composable
internal fun ToneGlyph(tone: Tone, modifier: Modifier = Modifier, size: androidx.compose.ui.unit.Dp = 18.dp) {
    val ink = tone.color()
    Canvas(modifier.size(size)) {
        val u = this.size.width / 24
        val w = 2f * u
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) = drawLine(ink, Offset(x1 * u, y1 * u), Offset(x2 * u, y2 * u), w, StrokeCap.Round)
        when (tone) {
            Tone.Ok -> { drawCircle(ink, 9.5f * u, Offset(12 * u, 12 * u), style = Stroke(w)); line(8f, 12.5f, 11f, 15.5f); line(11f, 15.5f, 16.5f, 9f) }
            Tone.Warning -> drawPath(Path().apply { moveTo(12 * u, 3 * u); lineTo(22 * u, 20 * u); lineTo(2 * u, 20 * u); close() }, ink,
                style = Stroke(w, join = StrokeJoin.Round))
            Tone.Error -> { drawCircle(ink, 9.5f * u, Offset(12 * u, 12 * u), style = Stroke(w)); line(8.5f, 8.5f, 15.5f, 15.5f); line(15.5f, 8.5f, 8.5f, 15.5f) }
            Tone.Info -> { drawCircle(ink, 9.5f * u, Offset(12 * u, 12 * u), style = Stroke(w)); line(12f, 11f, 12f, 16.5f); line(12f, 7.6f, 12f, 7.8f) }
            Tone.Neutral -> drawCircle(ink, 8 * u, Offset(12 * u, 12 * u), style = Stroke(w))
        }
    }
}

/** State chip: glyph + words. */
@Composable
internal fun StatusChip(label: String, tone: Tone, modifier: Modifier = Modifier) {
    Surface(modifier, shape = CircleShape, color = tone.container()) {
        Row(Modifier.padding(start = 8.dp, end = 12.dp, top = 5.dp, bottom = 5.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ToneGlyph(tone, size = 16.dp)
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface)
        }
    }
}

/** Compatibility wrapper: active → Ok, inactive → Neutral. */
@Composable
internal fun StatusPill(label: String, active: Boolean) = StatusChip(label, if (active) Tone.Ok else Tone.Neutral)

/** Inline note with a tone glyph, for guidance, warnings and errors next to the control they explain. */
@Composable
internal fun InlineNote(text: String, tone: Tone = Tone.Neutral, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        ToneGlyph(tone, Modifier.padding(top = 2.dp))
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall,
            color = if (tone == Tone.Neutral || tone == Tone.Info || tone == Tone.Ok) Visual.muted else tone.color())
    }
}

@Composable
internal fun EmptyState(title: String, text: String, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(vertical = 20.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(text, color = Visual.muted, style = MaterialTheme.typography.bodyMedium, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

/** Whole-row toggle: label, optional explanation, switch. The row is the touch target and announces its state. */
@Composable
internal fun SettingToggle(title: String, checked: Boolean, enabled: Boolean = true, supporting: String? = null, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = Visual.touch).toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)
        .padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge,
                color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = .5f))
            supporting?.let { Text(it, color = Visual.muted, style = MaterialTheme.typography.bodySmall) }
        }
        Switch(checked, onCheckedChange = null, enabled = enabled)
    }
}

/** Single-choice segmented control. [labels] are short; the selected index is announced by the control itself. */
@Composable
internal fun Segmented(labels: List<String>, selected: Int, enabled: Boolean = true, onSelect: (Int) -> Unit) {
    // 18.8 (defect D5): with large text the check mark takes the width of the label and splits it. Above 130 % the
    // selected segment is shown by its fill alone; TalkBack still announces the selected state.
    val largeText = androidx.compose.ui.platform.LocalDensity.current.fontScale >= 1.3f
    // Equal height for every segment, so a label that wraps never leaves its neighbours misaligned.
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().height(androidx.compose.foundation.layout.IntrinsicSize.Min)) {
        labels.forEachIndexed { index, label ->
            SegmentedButton(selected == index, { onSelect(index) }, SegmentedButtonDefaults.itemShape(index, labels.size),
                modifier = Modifier.fillMaxHeight(),
                icon = { if (!largeText) SegmentedButtonDefaults.Icon(selected == index) },
                enabled = enabled, colors = SegmentedButtonDefaults.colors(
                    activeContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                    inactiveContainerColor = Color.Transparent,
                    inactiveBorderColor = MaterialTheme.colorScheme.outlineVariant,
                    activeBorderColor = MaterialTheme.colorScheme.outlineVariant),
                label = { Text(label, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center) })
        }
    }
}

/** Row that opens a choice list: title on the left, current value and chevron on the right. Distinct from [Segmented], which switches modes. */
@Composable
internal fun SelectorRow(title: String, value: String, onClick: () -> Unit) {
    Surface(Modifier.fillMaxWidth(), shape = Visual.inset, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(Modifier.fillMaxWidth().heightIn(min = Visual.touch).clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            // A long value never squeezes the title: each gets at most half the row (19B.1B).
            Text(value, Modifier.weight(1f, fill = false), color = Visual.muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium)
            val ink = Visual.muted
            Canvas(Modifier.size(16.dp)) {
                val u = size.width / 24
                drawLine(ink, Offset(6 * u, 9 * u), Offset(12 * u, 15 * u), 2f * u, StrokeCap.Round)
                drawLine(ink, Offset(12 * u, 15 * u), Offset(18 * u, 9 * u), 2f * u, StrokeCap.Round)
            }
        }
    }
}

@Composable
internal fun Disclosure(title: String, summary: String? = null, content: @Composable ColumnScope.() -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val state = if (expanded) stringResource(R.string.disclosure_expanded) else stringResource(R.string.disclosure_collapsed)
    Panel {
        Row(Modifier.fillMaxWidth().heightIn(min = Visual.touch)
            .toggleable(expanded, role = Role.Button, onValueChange = { expanded = it })
            .semantics { stateDescription = state },
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
                Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                if (summary != null && !expanded) Text(summary, color = Visual.muted, style = MaterialTheme.typography.bodySmall)
            }
            val ink = Visual.muted
            Canvas(Modifier.size(20.dp)) {
                val u = size.width / 24
                rotate(if (expanded) 180f else 0f) {
                    drawLine(ink, Offset(6 * u, 9 * u), Offset(12 * u, 15 * u), 2f * u, StrokeCap.Round)
                    drawLine(ink, Offset(12 * u, 15 * u), Offset(18 * u, 9 * u), 2f * u, StrokeCap.Round)
                }
            }
        }
        if (expanded) content()
    }
}

@Composable
internal fun NavigationGlyph(index: Int) {
    val ink = LocalContentColor.current
    Canvas(Modifier.size(24.dp)) {
        val u = size.width / 24
        fun line(x1: Int, y1: Int, x2: Int, y2: Int) =
            drawLine(ink, Offset(x1 * u, y1 * u), Offset(x2 * u, y2 * u), 1.7f * u, StrokeCap.Round)
        fun box(x: Int, y: Int, w: Int, h: Int) = drawRoundRect(ink, Offset(x * u, y * u),
            Size(w * u, h * u), CornerRadius(2 * u), style = Stroke(1.6f * u))
        when (index) {
            0 -> {
                line(3, 11, 12, 4); line(12, 4, 21, 11)
                box(6, 10, 12, 10)
            }
            1 -> for (x in listOf(4, 13)) for (y in listOf(4, 13)) box(x, y, 7, 7)
            2 -> { line(4, 8, 20, 8); line(16, 4, 20, 8); line(20, 8, 16, 12)
                line(20, 16, 4, 16); line(8, 12, 4, 16); line(4, 16, 8, 20) }
            else -> { line(4, 20, 20, 20); line(6, 15, 6, 9); line(12, 15, 12, 5); line(18, 15, 18, 11) }
        }
    }
}

/** Pin glyph shared by the applications list and any future pinned-state UI. */
@Composable
internal fun PinGlyph(pinned: Boolean, tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.size(20.dp)) {
        val unit = size.width / 24
        val head = Path().apply {
            moveTo(8 * unit, 4 * unit); lineTo(16 * unit, 4 * unit); lineTo(15 * unit, 10 * unit); lineTo(18 * unit, 13 * unit)
            lineTo(18 * unit, 15 * unit); lineTo(6 * unit, 15 * unit); lineTo(6 * unit, 13 * unit); lineTo(9 * unit, 10 * unit); close()
        }
        rotate(35f) {
            if (pinned) drawPath(head, tint)
            drawPath(head, tint, style = Stroke(1.7f * unit, join = StrokeJoin.Round))
            drawLine(tint, Offset(12 * unit, 15 * unit), Offset(12 * unit, 21 * unit), 1.7f * unit, StrokeCap.Round)
        }
    }
}

@Composable
internal fun GlassesPreview(
    source: String, title: String, body: String?, simulated: Boolean,
    modifier: Modifier = Modifier, expandedBody: String? = body,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(if (simulated) stringResource(R.string.preview_simulated) else stringResource(R.string.preview_real),
            color = Visual.muted, style = MaterialTheme.typography.labelMedium)
        Segmented(listOf(stringResource(R.string.detail_compact), stringResource(R.string.detail_expanded)), if (expanded) 1 else 0) { expanded = it == 1 }
        Surface(shape = Visual.inset, color = Visual.display.lens, contentColor = Visual.display.ink) {
            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(if (expanded) 4.dp else 10.dp)) {
                Text(source.substringAfterLast('.'), color = Visual.display.ink.copy(alpha = .7f), style = MaterialTheme.typography.labelMedium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 8.dp))
                Surface(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = if (expanded) 0.dp else 8.dp),
                    shape = if (expanded) RoundedCornerShape(0.dp) else RoundedCornerShape(8.dp),
                    color = Visual.display.lens, contentColor = Visual.display.ink,
                    border = BorderStroke(if (expanded) 1.dp else 2.dp, if (expanded) Visual.display.grid else Visual.display.frame),
                ) {
                    Column(Modifier.heightIn(min = if (expanded) 110.dp else 82.dp).padding(if (expanded) 8.dp else 12.dp)) {
                        if (title.isNotBlank()) Text(title, style = MaterialTheme.typography.bodyMedium,
                            maxLines = if (expanded) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis)
                        val text = if (expanded) expandedBody else body
                        if (!text.isNullOrBlank()) Text(text, style = MaterialTheme.typography.bodyMedium,
                            maxLines = if (expanded) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis)
                    }
                }
                Text(if (expanded) stringResource(R.string.preview_footer_detail) else stringResource(R.string.preview_footer_compact), color = Visual.display.ink.copy(alpha = .7f),
                    style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 8.dp))
            }
        }
        Text(stringResource(R.string.preview_note),
            color = Visual.muted, style = MaterialTheme.typography.bodySmall)
    }
}
