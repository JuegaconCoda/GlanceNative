// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative.presentation

import android.content.Context
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import com.glancenative.R
import androidx.annotation.StringRes

/**
 * Categories of the HUD editor. [GENERAL] (19B.1A.1) is not a kind of notification: its Original template is the master
 * layout that every category without its own template inherits. [GENERIC] is shown as "Notificaciones": the fallback
 * classification for notices that match no contextual filter (it was called "General" up to 0.2.1; the stored name is
 * unchanged, so its templates and selection carry over).
 */
// 19E.3 (case K): [sample] and [caption] are what the plugin draws for that sample (body lines and the caption beside the
// icon), in the app language; apps/even-hub/test/hud-preview-parity.test.ts checks them against the plugin's own views.
internal enum class HudCategory(@StringRes val title: Int, val icon: String, @StringRes val sample: Int, @StringRes val caption: Int = title) {
    GENERAL(R.string.hud_cat_general, "notice", R.string.hud_sample_notice),
    GENERIC(R.string.hud_cat_generic, "notice", R.string.hud_sample_notice),
    WORKOUT(R.string.hud_cat_workout, "weight", R.string.hud_sample_workout),
    REST(R.string.hud_cat_rest, "rest", R.string.hud_sample_rest),
    NAVIGATION(R.string.hud_cat_navigation, "right", R.string.hud_sample_navigation, R.string.hud_sample_caption_navigation),
    TRANSIT(R.string.hud_cat_transit, "bus", R.string.hud_sample_transit, R.string.hud_sample_caption_transit),
    TIMER(R.string.hud_cat_timer, "timer", R.string.hud_sample_timer),
    MESSAGE(R.string.hud_cat_message, "message", R.string.hud_sample_message),
    CALL(R.string.hud_cat_call, "call", R.string.hud_sample_call),
    MEDIA(R.string.hud_cat_media, "media", R.string.hud_sample_media),
}

/**
 * A template of the HUD. Without [anchors] it is the design v1 of Fase 16 (text block and icon inside their original
 * columns; 9 values). With anchors it is design v2 (19B.1A, 15 values): the title, the clock and the battery group also
 * move, and the text block and the icon may go anywhere inside the HUD. See [HudPlacement].
 */
internal data class HudLayout(
    val x: Int = 84, val y: Int = 96, val width: Int = 464, val height: Int = 118,
    val iconX: Int = 26, val iconY: Int = 68, val iconSize: Int = 48,
    val caption: Boolean = true, val brightness: Int = 4,
    val anchors: HudAnchors? = null,
) {
    private val v1Valid: Boolean get() = x in 84..320 && y in 96..144 && width in 240..(560 - x) && height in 82..(226 - y) &&
        iconSize in sizes && iconX in 18..(82 - iconSize) && iconY in 50..(226 - iconSize) && brightness in 2..4

    /** Drawable geometry. A v2 draft may still have overlapping texts while it is being edited (see [validFor]). */
    val valid: Boolean get() = if (anchors == null) v1Valid else brightness in 2..4 &&
        HudPlacement.issues(this, false).none { it.kind == IssueKind.BOUNDS }

    /** What can be saved and sent: inside the HUD and, for v2, no text drawn over another (same rule as the plugin). */
    fun validFor(category: HudCategory) = valid && (anchors == null || HudPlacement.drawable(this, category != HudCategory.GENERIC))

    /** The part an older plugin (protocol 10, design v1) can draw, or null when the v2 positions do not fit v1. */
    fun v1OrNull(): HudLayout? = copy(anchors = null).takeIf { it.v1Valid }

    fun withAnchors(value: HudAnchors) = copy(anchors = value)
    private val captionTop get() = if (caption) HudPlacement.CAPTION_H else 0

    fun moveBody(left: Int, top: Int) = if (anchors == null) copy(x = left.coerceIn(84, 560 - width), y = top.coerceIn(96, 226 - height))
        else copy(x = left.coerceIn(0, HudPlacement.W - width), y = top.coerceIn(captionTop, HudPlacement.H - height))
    fun moveIcon(left: Int, top: Int) = if (anchors == null) copy(iconX = left.coerceIn(18, 82 - iconSize), iconY = top.coerceIn(50, 226 - iconSize))
        else copy(iconX = left.coerceIn(0, HudPlacement.W - iconSize), iconY = top.coerceIn(0, HudPlacement.H - iconSize))
    fun resize(w: Int, h: Int) = if (anchors == null) copy(width = w.coerceIn(240, 560 - x), height = h.coerceIn(82, 226 - y))
        else copy(width = w.coerceIn(HudPlacement.BODY_MIN_W, HudPlacement.W - x), height = h.coerceIn(HudPlacement.BODY_MIN_H, HudPlacement.H - y))
    fun resizeIcon(size: Int): HudLayout {
        require(size in sizes)
        return if (anchors == null) copy(iconSize = size, iconX = iconX.coerceAtMost(82 - size), iconY = iconY.coerceAtMost(226 - size))
            else copy(iconSize = size, iconX = iconX.coerceAtMost(HudPlacement.W - size), iconY = iconY.coerceAtMost(HudPlacement.H - size))
    }

    fun values(): List<Int> = listOf(x, y, width, height, iconX, iconY, iconSize, if (caption) 1 else 0, brightness) +
        (anchors?.let { listOf(it.titleX, it.titleY, it.clockX, it.clockY, it.powerX, it.powerY) } ?: emptyList())

    companion object {
        val sizes = listOf(24, 36, 48)
        fun from(values: List<Int>): HudLayout {
            require((values.size == 9 || values.size == 15) && values[7] in 0..1)
            val anchors = if (values.size == 15) HudAnchors(values[9], values[10], values[11], values[12], values[13], values[14]) else null
            return HudLayout(values[0], values[1], values[2], values[3], values[4], values[5], values[6],
                values[7] == 1, values[8], anchors).also { require(it.valid) }
        }
    }
}

internal data class SavedLayout(val id: String, val name: String, val category: HudCategory, val layout: HudLayout)
internal data class SavedIcon(val id: String, val name: String, val base: String, val pixels: String)
/** Categories a notification can be classified in (every one but [HudCategory.GENERAL]); same list as hud.json. */
internal val notificationCategories = HudCategory.entries - HudCategory.GENERAL

/**
 * The layout a category really uses (19B.1A.1): its own template when one is applied, otherwise the General → Original
 * master, otherwise the original HUD. "Original" is not a stored template: it is the absence of an applied template id,
 * so a copy of it (a template with its own UUID), whatever its name, is always independent.
 */
internal fun HudLibrary.effectiveLayout(category: HudCategory): HudLayout =
    if (category == HudCategory.GENERAL) master ?: HudLayout() else appliedTemplate(category)?.layout ?: master ?: HudLayout()

/** What the glasses use for a category / icon slot, so the editor opens on it instead of "Original" (18.8, D4). */
internal fun HudLibrary.appliedTemplate(category: HudCategory): SavedLayout? = templates.find { it.id == applied[category] }
internal fun HudLibrary.appliedVariant(category: HudCategory, base: String): SavedIcon? =
    variants.find { it.id == icons["${category.name}/$base"] }
internal data class HudLibrary(
    val templates: List<SavedLayout> = emptyList(), val variants: List<SavedIcon> = emptyList(),
    val applied: Map<HudCategory, String> = emptyMap(), val icons: Map<String, String> = emptyMap(),
    /** Layout of General → Original (19B.1A.1); null keeps the original HUD positions. */
    val master: HudLayout? = null,
) {
    fun validate(bases: Set<String>) {
        // General has no templates of its own: only its Original, the master, readable for every category.
        require(master == null || master.validFor(HudCategory.GENERAL))
        require(templates.none { it.category == HudCategory.GENERAL } && HudCategory.GENERAL !in applied)
        require(templates.size <= LIMIT && variants.size <= LIMIT && icons.size <= LIMIT)
        require(templates.map { it.id }.distinct().size == templates.size && variants.map { it.id }.distinct().size == variants.size)
        require(templates.all { validId(it.id) && validName(it.name) && it.layout.validFor(it.category) })
        require(variants.all { validId(it.id) && validName(it.name) && it.base in bases && validPixels(it.pixels) })
        require(applied.all { (category, id) -> templates.any { it.id == id && it.category == category } })
        require(icons.all { (slot, id) ->
            val parts = slot.split('/')
            parts.size == 2 && notificationCategories.any { it.name == parts[0] } && variants.any { it.id == id && it.base == parts[1] }
        })
    }

    fun withoutTemplate(id: String) = copy(templates = templates.filterNot { it.id == id }, applied = applied.filterValues { it != id })
    fun withoutIcon(id: String) = copy(variants = variants.filterNot { it.id == id }, icons = icons.filterValues { it != id })

    companion object {
        const val LIMIT = 12
        fun newId() = UUID.randomUUID().toString()
        private fun validId(id: String) = id.length == 36 && runCatching { UUID.fromString(id).toString() == id }.getOrDefault(false)
        fun validName(name: String) = name.isNotBlank() && name.length <= 40 && name == name.trim() && name.none { it.isISOControl() }
        fun validPixels(pixels: String) = pixels.length == 144 && pixels.all { it in '0'..'9' || it in 'a'..'f' }
    }
}

internal class HudHistory<T>(val value: T, private val past: List<T> = emptyList(), private val future: List<T> = emptyList()) {
    val canUndo get() = past.isNotEmpty()
    val canRedo get() = future.isNotEmpty()
    fun edit(next: T) = if (value == next) this else HudHistory(next, (past + value).takeLast(32))
    fun undo() = if (!canUndo) this else HudHistory(past.last(), past.dropLast(1), future + value)
    fun redo() = if (!canRedo) this else HudHistory(future.last(), past + value, future.dropLast(1))
}

internal object HudDesignStore {
    private const val MAX_FILE = 12_288L
    private var stored: HudLibrary? = null
    private var catalog: Map<String, String>? = null
    private var signedDesign: String? = null
    private var placedDesign: String? = null
    private var masterDesign: String? = null
    private var currentDesign: String? = null
    private var iconsSince14 = false
    private var partialAt11 = false
    private val served = kotlinx.coroutines.flow.MutableStateFlow<DesignDelivery?>(null)
    /** Last design actually included in a signed snapshot for the plugin, and the protocol that carried it. */
    val delivery: kotlinx.coroutines.flow.StateFlow<DesignDelivery?> get() = served
    private var failedLoad = false

    @Synchronized fun originals(context: Context): Map<String, String> = catalog ?: run {
        val rows = context.assets.open("presentation/hud.json").bufferedReader().use { JSONObject(it.readText()).getJSONObject("glyphs") }
        rows.keys().asSequence().associateWith { icon ->
            val glyph = rows.getJSONArray(icon)
            buildString { repeat(12) { y -> repeat(12) { x -> append(if (glyph.getInt(y) and (1 shl (11 - x)) != 0) 'f' else '0') } } }
        }.also { catalog = it }
    }

    private fun file(context: Context) = AtomicFile(File(context.noBackupFilesDir, "hud-designs.json"))

    @Synchronized fun read(context: Context): HudLibrary = stored ?: run {
        val source = file(context)
        val bytes = try { source.openRead().use { input ->
            val buffer = ByteArray(MAX_FILE.toInt() + 1)
            var used = 0
            while (used < buffer.size) {
                val count = input.read(buffer, used, buffer.size - used)
                if (count < 0) break
                used += count
            }
            buffer.copyOf(used)
        } }
        catch (_: java.io.FileNotFoundException) {
            if (source.baseFile.exists()) error("hud-read")
            null
        }
        require(bytes == null || bytes.size <= MAX_FILE)
        val library = if (bytes == null) HudLibrary() else decode(JSONObject(bytes.toString(Charsets.UTF_8)))
        library.validate(originals(context).keys)
        updateCache(library)
        library
    }

    @Synchronized fun save(context: Context, expected: HudLibrary, next: HudLibrary) {
        check(read(context) == expected)
        next.validate(originals(context).keys)
        val bytes = encode(next).toString().toByteArray(Charsets.UTF_8)
        require(bytes.size <= MAX_FILE)
        val target = file(context)
        val out = target.startWrite()
        try {
            out.write(bytes)
            target.finishWrite(out)
            check(target.readFully().contentEquals(bytes))
        } catch (error: Exception) { target.failWrite(out); throw error }
        updateCache(next)
    }

    /**
     * Design v1 for protocol 10, v2 for 11 (19B.1A), v3 with the General master for 12 and 13 (19B.1A.1), and the same v3
     * with the icon slots of [GLYPHS_SINCE_14] for 14 or later (19E.4). A plugin up to 0.1.20 refuses a whole design that
     * names a glyph it does not know, so those slots never travel below protocol 14.
     */
    @Synchronized fun wire(context: Context, protocol: Int = 10): String? {
        if (stored == null && !failedLoad) runCatching { read(context) }.onFailure { failedLoad = true }
        return wireFor(protocol)
    }
    private fun wireFor(protocol: Int) = WireDesigns(signedDesign, placedDesign, masterDesign, currentDesign).at(protocol)

    /**
     * Records that [design] travelled to the plugin inside a signed snapshot of [protocol]. 19E.4: null means the snapshot
     * carried no design because none applies at that protocol (a design made only of icons new in protocol 14).
     */
    @Synchronized fun markServed(design: String?, protocol: Int) {
        // The design applied at that moment travels with the record: a later design never inherits this delivery.
        val next = DesignDelivery(design, protocol, currentDesign)
        if (served.value != next) served.value = next
    }

    /** What the editor can honestly say about the design applied now. */
    @Synchronized fun deliveryState(): DesignDeliveryState =
        deliveryStateOf(WireDesigns(signedDesign, placedDesign, masterDesign, currentDesign), iconsSince14, partialAt11, served.value)

    /** Pure form of [deliveryState], for tests. */
    internal fun deliveryStateOf(wire: WireDesigns, iconsSince14: Boolean, partialAt11: Boolean, last: DesignDelivery?): DesignDeliveryState {
        if (wire.v4 == null) return DesignDeliveryState.ORIGINAL
        return when {
            // Only the exact design this protocol expects counts: anything older is still pending.
            last == null || last.applied != wire.v4 || last.design != wire.at(last.protocol) -> DesignDeliveryState.PENDING
            last.protocol >= 14 -> DesignDeliveryState.SENT
            last.protocol == 11 && partialAt11 -> DesignDeliveryState.SENT_PARTIAL
            last.protocol <= 10 && wire.v2 != wire.v1 -> DesignDeliveryState.PLUGIN_TOO_OLD
            iconsSince14 -> DesignDeliveryState.SENT_WITHOUT_NEW_ICONS
            else -> DesignDeliveryState.SENT
        }
    }

    private fun updateCache(library: HudLibrary) {
        val (v1, v2, v3, v4) = wireDesigns(library)
        signedDesign = v1; placedDesign = v2; masterDesign = v3; currentDesign = v4
        iconsSince14 = library.icons.keys.any { it.substringAfter('/') in GLYPHS_SINCE_14 }
        // Protocol 11 has no master: its empty HUD uses the GENERIC entry, which differs when Notificaciones has its own template.
        partialAt11 = library.master != null && HudCategory.GENERIC in library.applied
        stored = library
    }

    /**
     * The applied design as the plugin receives it: (v1 for protocol 10, v2 for 11, v3 for 12). Built without org.json
     * (only integers, enum names and hex pixels) so JVM tests can feed it to the real plugin parser.
     *
     * v3 carries the General master and only the categories with their own template; the plugin resolves the rest.
     * Older plugins do not know the master, so for 11 and 10 Android resolves it itself: every category gets its own
     * template or the master ("materialised"). v1 keeps only what fits the original columns.
     */
    internal fun wireDesigns(library: HudLibrary): WireDesigns {
        val every = library.icons.toSortedMap().map { (slot, id) -> slot to "\"$slot\":\"${library.variants.first { it.id == id }.pixels}\"" }
        val all = every.map { it.second }
        // 19E.4: below protocol 14 the slots of the glyphs added in 1.0.0 are left out (see wire()).
        val icons = every.filter { it.first.substringAfter('/') !in GLYPHS_SINCE_14 }.map { it.second }
        val own = library.applied.toSortedMap().map { (category, id) -> category to library.templates.first { it.id == id }.layout }
        val resolved = notificationCategories.mapNotNull { category ->
            (own.firstOrNull { it.first == category }?.second ?: library.master)?.let { category to it } }
        fun layouts(items: List<Pair<HudCategory, HudLayout>>) =
            items.joinToString(",") { (category, layout) -> "\"${category.name}\":[${layout.values().joinToString(",")}]" }
        fun design(version: Int, items: List<Pair<HudCategory, HudLayout>>): String? =
            if (items.isEmpty() && icons.isEmpty()) null else
                "{\"v\":$version,\"layouts\":{" + layouts(items) + "},\"icons\":{" + icons.joinToString(",") + "}}"
        val v1 = design(1, resolved.mapNotNull { (category, layout) -> layout.v1OrNull()?.let { category to it } })
        val v2 = if (resolved.none { it.second.anchors != null }) v1 else design(2, resolved)
        fun v3(slots: List<String>) = if (library.master == null && own.isEmpty() && slots.isEmpty()) null else
            "{\"v\":3,\"master\":" + (library.master?.values()?.joinToString(",", "[", "]") ?: "null") +
                ",\"layouts\":{" + layouts(own) + "},\"icons\":{" + slots.joinToString(",") + "}}"
        return WireDesigns(v1, v2, v3(icons), v3(all))
    }

    // The file stays v1 (readable by 0.2.0) until a template uses free placement (v2); a General master makes it v3 (19B.1A.1).
    internal fun encode(value: HudLibrary) = JSONObject()
        .put("v", if (value.master != null) 3 else if (value.templates.any { it.layout.anchors != null }) 2 else 1)
        .also { json -> value.master?.let { json.put("master", JSONArray(it.values())) } }
        .put("templates", JSONArray(value.templates.map { JSONObject().put("id", it.id).put("name", it.name)
            .put("category", it.category.name).put("layout", JSONArray(it.layout.values())) }))
        .put("variants", JSONArray(value.variants.map { JSONObject().put("id", it.id).put("name", it.name).put("base", it.base).put("pixels", it.pixels) }))
        .put("applied", JSONObject(value.applied.mapKeys { it.key.name })).put("icons", JSONObject(value.icons))

    internal fun decode(json: JSONObject): HudLibrary {
        val version = json.get("v")
        require((version == 1 || version == 2 || version == 3) && json.keys().asSequence().toSet() ==
            setOf("v", "templates", "variants", "applied", "icons") + if (version == 3) setOf("master") else emptySet())
        fun entries(key: String): List<JSONObject> = json.getJSONArray(key).let { list ->
            require(list.length() <= HudLibrary.LIMIT); List(list.length()) { list.getJSONObject(it) }
        }
        fun mappings(key: String) = json.getJSONObject(key).let { values ->
            require(values.length() <= HudLibrary.LIMIT); values.keys().asSequence().associateWith { values.get(it) as String }
        }
        val templates = entries("templates").map {
            val layout = it.getJSONArray("layout")
            require(layout.length() == 9 || layout.length() == 15 && version != 1)
            SavedLayout(it.get("id") as String, it.get("name") as String, HudCategory.valueOf(it.get("category") as String),
                HudLayout.from(List(layout.length()) { index -> layout.get(index) as Int }))
        }
        val variants = entries("variants").map { SavedIcon(it.get("id") as String, it.get("name") as String, it.get("base") as String, it.get("pixels") as String) }
        // 0.2.1 files (v1/v2) have no master: General → Original keeps the original positions and the old "General"
        // templates stay where they were, now shown as Notificaciones (same stored name). Nothing is moved or renamed.
        val master = if (version == 3) json.getJSONArray("master").let { values -> HudLayout.from(List(values.length()) { values.get(it) as Int }) } else null
        return HudLibrary(templates, variants, mappings("applied").mapKeys { HudCategory.valueOf(it.key) }, mappings("icons"), master)
    }
}

internal data class DesignDelivery(val design: String?, val protocol: Int, val applied: String? = null)
internal enum class DesignDeliveryState { ORIGINAL, PENDING, SENT, SENT_PARTIAL, PLUGIN_TOO_OLD, SENT_WITHOUT_NEW_ICONS }

/** Icons of the catalog that only plugin 1.0.0 (protocol 14) knows: their own exit, roundabout and merge arrows. */
internal val GLYPHS_SINCE_14 = setOf("exit", "roundabout", "merge")

/** The applied design for protocols 10, 11, 12-13 and 14 (see HudDesignStore.wire). */
internal data class WireDesigns(val v1: String?, val v2: String?, val v3: String?, val v4: String?) {
    /** The design a snapshot of [protocol] carries. */
    fun at(protocol: Int) = when { protocol >= 14 -> v4; protocol >= 12 -> v3; protocol == 11 -> v2; else -> v1 }
}
