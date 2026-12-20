// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative.presentation

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.semantics.heading
import com.glancenative.InlineNote
import com.glancenative.Panel
import com.glancenative.SectionTitle
import com.glancenative.SelectorRow
import com.glancenative.Segmented
import com.glancenative.SettingToggle
import com.glancenative.StatusChip
import com.glancenative.Tone
import com.glancenative.Visual
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import androidx.compose.ui.res.stringResource
import com.glancenative.R
import androidx.annotation.StringRes


/**
 * The one HUD editor (layouts per category and pixel-art icons). Since 19B.1A both the pencil button of Sesión and
 * Ajustes → Personalización open [HudCustomizationHome] first, which leads here; there is still one dialog and one
 * stored library. "Distribución" moves the five HUD elements (see [PlacementEditor]).
 */
@Composable
internal fun HudEditor(startIcon: String? = null, close: () -> Unit) {
    val context = LocalContext.current.applicationContext
    // 19E.2: texts made outside composition (default names) use the activity's resources, which follow the app language.
    val ui = LocalContext.current
    val scope = rememberCoroutineScope()
    var library by remember { mutableStateOf<HudLibrary?>(null) }
    var originals by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    // 19D.1.2: the icon menu offers the icons of the chosen category; "Ver todos los iconos" shows the whole catalog (a view filter only).
    var groups by remember { mutableStateOf(HudIconGroups.NONE) }
    var iconMenu by rememberSaveable(stateSaver = iconMenuSaver) { mutableStateOf(IconMenuState()) }
    var error by remember { mutableStateOf(false) }
    // 19E.2: the message is a resource id (0 = none); errors are recognised by id, not by their wording.
    var feedback by remember { mutableIntStateOf(0) }
    var saving by remember { mutableStateOf(false) }
    // 19B.1A.1: opens on General, the master layout that every category with Original inherits.
    // 19B.1B: a custom filter opens the icon tab of Notificaciones on its glyph (the slot the G2 use for it).
    var categoryId by rememberSaveable { mutableStateOf(if (startIcon != null) HudCategory.GENERIC.name else HudCategory.GENERAL.name) }
    val category = HudCategory.valueOf(categoryId)
    val isMaster = category == HudCategory.GENERAL
    var editingIcon by rememberSaveable { mutableStateOf(startIcon != null) }
    var templateId by rememberSaveable { mutableStateOf("") }
    var variantId by rememberSaveable { mutableStateOf("") }
    var base by rememberSaveable { mutableStateOf(startIcon ?: category.icon) }
    var draftLayout by rememberSaveable { mutableStateOf(HudLayout().values().joinToString(",")) }
    var draftPixels by rememberSaveable { mutableStateOf("") }
    var templateName by rememberSaveable { mutableStateOf("") }
    var variantName by rememberSaveable { mutableStateOf("") }
    val original = originals[base].orEmpty()
    val selectedLayout = library?.templates?.find { it.id == templateId }
    val selectedIcon = library?.variants?.find { it.id == variantId }
    val layout = remember(draftLayout) { HudLayout.from(draftLayout.split(',').map(String::toInt)) }
    val pixels = draftPixels.ifEmpty { original }
    // Original of a specific category is not editable: it shows (and inherits) the General master.
    val inherits = !isMaster && selectedLayout == null
    val masterLayout = library?.master ?: HudLayout()
    val templateDirty = when {
        isMaster -> layout != masterLayout
        inherits -> false
        else -> layout != selectedLayout!!.layout || templateName != selectedLayout.name
    }
    val iconDirty = pixels != (selectedIcon?.pixels ?: original) || variantName != selectedIcon?.name.orEmpty()
    val dirty = templateDirty || iconDirty
    val slot = "${category.name}/$base"
    var layoutHistory by remember(category, templateId) { mutableStateOf(HudHistory(layout)) }
    var iconHistory by remember(base, variantId, original) { mutableStateOf(HudHistory(pixels)) }
    val delivered by HudDesignStore.delivery.collectAsState()
    val readable = layout.validFor(category)
    var confirmation by remember { mutableStateOf<(() -> Unit)?>(null) }
    var confirmationText by remember { mutableIntStateOf(0) }
    fun confirm(@StringRes message: Int, action: () -> Unit) { confirmationText = message; confirmation = action }
    fun discard(action: () -> Unit) { if (dirty) confirm(R.string.hud_discard_confirm, action) else action() }
    fun changeLayout(next: HudLayout) { layoutHistory = layoutHistory.edit(next); draftLayout = next.values().joinToString(",") }
    fun changeIcon(next: String) { iconHistory = iconHistory.edit(next); draftPixels = next }
    fun selectTemplate(item: SavedLayout?) {
        templateId = item?.id.orEmpty(); templateName = item?.name.orEmpty()
        // Original (no template id) shows the master, for General and for every category that inherits it.
        val next = item?.layout ?: library?.master ?: HudLayout(); layoutHistory = HudHistory(next); draftLayout = next.values().joinToString(",")
    }
    fun selectIcon(item: SavedIcon?) {
        variantId = item?.id.orEmpty(); variantName = item?.name.orEmpty()
        draftPixels = item?.pixels.orEmpty(); iconHistory = HudHistory(item?.pixels ?: original)
    }
    fun persist(next: HudLibrary, @StringRes message: Int, after: () -> Unit = {}) {
        val before = library ?: return
        if (saving) return
        saving = true
        scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { HudDesignStore.save(context, before, next) } }
            if (result.isSuccess) { library = next; feedback = message; after() }
            else feedback = R.string.hud_save_failed
            saving = false
        }
    }
    fun saveIcon(items: HudLibrary, copy: Boolean) {
        val id = if (copy || selectedIcon == null || (pixels != selectedIcon.pixels && selectedIcon.id in items.icons.values))
            HudLibrary.newId() else selectedIcon.id
        val icon = SavedIcon(id, variantName.trim().ifEmpty { ui.getString(R.string.hud_variant_default, (iconNameRes(base)?.let(ui::getString) ?: base).lowercase()) }, base, pixels)
        if (id != selectedIcon?.id && items.variants.size >= HudLibrary.LIMIT) { feedback = R.string.hud_limit_variants; return }
        persist(items.copy(variants = items.variants.filterNot { it.id == id } + icon), R.string.hud_variant_saved) { selectIcon(icon) }
    }
    fun saveTemplate(items: HudLibrary, copy: Boolean) {
        val id = if (copy || selectedLayout == null || (layout != selectedLayout.layout && selectedLayout.id in items.applied.values))
            HudLibrary.newId() else selectedLayout.id
        val item = SavedLayout(id, templateName.trim().ifEmpty { ui.getString(R.string.hud_template_default, ui.getString(category.title)) }, category, layout)
        if (id != selectedLayout?.id && items.templates.size >= HudLibrary.LIMIT) { feedback = R.string.hud_limit_templates; return }
        persist(items.copy(templates = items.templates.filterNot { it.id == id } + item), R.string.hud_template_saved) { selectTemplate(item) }
    }
    fun saveMaster(items: HudLibrary) {
        // The original positions are stored as "no master", so General → Original can always go back to them.
        persist(items.copy(master = layout.takeIf { it != HudLayout() }),
            R.string.hud_master_saved) { selectTemplate(null) }
    }
    fun customCopy(items: HudLibrary) {
        if (items.templates.size >= HudLibrary.LIMIT) { feedback = R.string.hud_limit_templates; return }
        val item = SavedLayout(HudLibrary.newId(), ui.getString(R.string.hud_template_default, ui.getString(category.title)), category, items.master ?: HudLayout())
        persist(items.copy(templates = items.templates + item), R.string.hud_copy_created) { selectTemplate(item) }
    }
    LaunchedEffect(context) {
        val result = withContext(Dispatchers.IO) { runCatching { HudDesignStore.read(context) to HudDesignStore.originals(context) } }
        result.onSuccess { (items, icons) ->
            library = items; originals = icons
            groups = runCatching { HudIconGroups.load(context) }.getOrDefault(HudIconGroups.NONE)
            // Reopen on what is applied to the glasses, not on "Original" (18.8, defect D4 of 18.5C).
            if (templateId.isEmpty()) selectTemplate(items.appliedTemplate(category))
            if (variantId.isEmpty()) items.appliedVariant(category, base)?.let(::selectIcon)
        }
        error = result.isFailure
    }
    val requestClose = { if (!saving) discard(close) }
    Dialog(onDismissRequest = requestClose, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)) {
        BackHandler(enabled = true) { requestClose() }
        Surface(Modifier.fillMaxSize(), color = Visual.background) {
            Column(Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.hud_editor_title), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f).semantics { heading() })
                    TextButton(onClick = requestClose, enabled = !saving) { Text(stringResource(R.string.action_close)) }
                }
                val items = library
                when {
                    error -> Text(stringResource(R.string.hud_library_read_failed))
                    items == null -> CircularProgressIndicator(Modifier.padding(20.dp).size(28.dp))
                    else -> Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Segmented(listOf(stringResource(R.string.hud_tab_layout), stringResource(R.string.hud_tab_icons)), if (editingIcon) 1 else 0) { tab ->
                            iconMenu = iconMenu.dismissed()
                            // Icons belong to the kinds of notification; General has none of its own.
                            if (tab == 1 && isMaster) discard { categoryId = HudCategory.GENERIC.name; base = HudCategory.GENERIC.icon
                                selectTemplate(items.appliedTemplate(HudCategory.GENERIC)); selectIcon(items.appliedVariant(HudCategory.GENERIC, base)); editingIcon = true }
                            else editingIcon = tab == 1
                        }
                        Choice(stringResource(R.string.hud_category), stringResource(category.title), if (editingIcon) notificationCategories else HudCategory.entries, { ui.getString(it.title) }) { next ->
                            if (next != category) discard {
                                // The icon the category currently has assigned, not the one of the previous category.
                                val assigned = items.assignedBase(next)
                                categoryId = next.name; base = assigned; iconMenu = IconMenuState(); selectTemplate(items.appliedTemplate(next))
                                selectIcon(items.appliedVariant(next, assigned)); feedback = 0
                            }
                        }
                        if (editingIcon) {
                            // A user filter (opened from Filtros) has no icon set of its own: it sees the whole catalog, grouped.
                            val choices = iconChoices(groups, originals.keys, category, base, items.assignedBases(category), iconMenu.showAll,
                                custom = startIcon != null && category == HudCategory.GENERIC)
                            IconChoiceMenu(base, choices, iconMenu, { iconMenu = it }) { next ->
                                if (next != base) discard { base = next; selectIcon(items.appliedVariant(category, next)); feedback = 0 }
                            }
                            val variants = items.variants.filter { it.base == base }
                            Choice(stringResource(R.string.hud_variant), selectedIcon?.name ?: "Original", listOf<SavedIcon?>(null) + variants, { it?.name ?: "Original" }) { next ->
                                if (next?.id != selectedIcon?.id) discard { selectIcon(next); feedback = 0 }
                            }
                            Text(items.variants.find { it.id == items.icons[slot] }?.let { stringResource(R.string.hud_on_glasses, it.name) } ?: stringResource(R.string.hud_on_glasses_original_icon), color = Visual.muted)
                            PixelEditor(pixels, original, iconHistory, ::changeIcon) { next -> iconHistory = next; draftPixels = next.value }
                            OutlinedTextField(variantName, { variantName = it.take(40) }, label = { Text(stringResource(R.string.hud_variant_name)) },
                                singleLine = true, modifier = Modifier.fillMaxWidth())
                            LibraryActions(saving, validOptionalName(variantName), selectedIcon != null, items.icons.containsKey(slot),
                                { saveIcon(items, true) },
                                { persist(items.copy(icons = items.icons - slot), R.string.hud_icon_original_applied) },
                                { selectedIcon?.let { item -> confirm(R.string.hud_delete_variant_confirm) { persist(items.withoutIcon(item.id), R.string.hud_variant_deleted) { selectIcon(null) } } } })
                        } else {
                            val templates = items.templates.filter { it.category == category }
                            if (isMaster) {
                                Text(stringResource(R.string.hud_template_original), style = MaterialTheme.typography.titleSmall)
                                InlineNote(stringResource(R.string.hud_master_note), Tone.Info)
                                // 0.2.1 had no editable General → Original: its "General" templates now belong to Notificaciones.
                                // Nothing is promoted automatically; this only offers to start from one, which must be saved explicitly.
                                val former = items.appliedTemplate(HudCategory.GENERIC)
                                if (items.master == null && former != null && layout != former.layout) {
                                    InlineNote(stringResource(R.string.hud_former_note, former.name), Tone.Info)
                                    OutlinedButton(onClick = { changeLayout(former.layout) }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.hud_start_from, former.name)) }
                                }
                            } else {
                                Choice(stringResource(R.string.hud_template), selectedLayout?.name ?: stringResource(R.string.hud_original_general), listOf<SavedLayout?>(null) + templates,
                                    { it?.name ?: ui.getString(R.string.hud_original_general) }) { next ->
                                    if (next?.id != selectedLayout?.id) discard { selectTemplate(next); feedback = 0 }
                                }
                                Text(templates.find { it.id == items.applied[category] }?.let { stringResource(R.string.hud_on_glasses, it.name) }
                                    ?: stringResource(R.string.hud_on_glasses_original), color = Visual.muted)
                            }
                            if (inherits) {
                                InlineNote(stringResource(R.string.hud_uses_general), Tone.Info)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(onClick = { discard { categoryId = HudCategory.GENERAL.name; selectTemplate(null); feedback = 0 } },
                                        enabled = !saving, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.hud_edit_general)) }
                                    FilledTonalButton(onClick = { customCopy(items) }, enabled = !saving, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.hud_create_copy)) }
                                }
                            }
                            // What can honestly be said about the applied design: Android does not see the glasses themselves.
                            val state = remember(delivered, library) { HudDesignStore.deliveryState() }
                            when (state) {
                                DesignDeliveryState.PENDING -> InlineNote(stringResource(R.string.hud_delivery_pending), Tone.Info)
                                DesignDeliveryState.SENT -> InlineNote(stringResource(R.string.hud_delivery_sent), Tone.Ok)
                                DesignDeliveryState.SENT_PARTIAL -> InlineNote(stringResource(R.string.hud_delivery_partial), Tone.Warning)
                                DesignDeliveryState.PLUGIN_TOO_OLD -> InlineNote(stringResource(R.string.hud_delivery_old), Tone.Warning)
                                DesignDeliveryState.SENT_WITHOUT_NEW_ICONS -> InlineNote(stringResource(R.string.hud_delivery_icons), Tone.Warning)
                                DesignDeliveryState.ORIGINAL -> Unit
                            }
                            val categoryPixels = items.variants.find { it.id == items.icons["${category.name}/${category.icon}"] }?.pixels
                                ?: originals[category.icon].orEmpty()
                            PlacementEditor(category, layout, categoryPixels, layoutHistory, ::changeLayout, readOnly = inherits) { next ->
                                layoutHistory = next; draftLayout = next.value.values().joinToString(",")
                            }
                            if (selectedLayout != null) OutlinedTextField(templateName, { templateName = it.take(40) }, label = { Text(stringResource(R.string.hud_template_name)) },
                                singleLine = true, modifier = Modifier.fillMaxWidth())
                            if (!isMaster) LibraryActions(saving, validOptionalName(templateName), selectedLayout != null, items.applied.containsKey(category),
                                { saveTemplate(items, true) },
                                { persist(items.copy(applied = items.applied - category), R.string.hud_original_applied) { selectTemplate(null) } },
                                { selectedLayout?.let { item -> confirm(R.string.hud_delete_template_confirm) { persist(items.withoutTemplate(item.id), R.string.hud_template_deleted) { selectTemplate(null) } } } })
                        }
                        Spacer(Modifier.height(12.dp))
                    }
                }
                if (items != null) {
                    HorizontalDivider(color = Visual.line)
                    Spacer(Modifier.height(8.dp))
                    // Kept short (19B.1A): the fixed footer must leave room for the preview on small screens and at 160 % text.
                    val blocked = !editingIcon && !readable
                    if (blocked) StatusChip(stringResource(R.string.hud_fix_overlaps), Tone.Error)
                    else if (dirty) StatusChip(stringResource(R.string.hud_unsaved), Tone.Warning)
                    if (feedback != 0) InlineNote(stringResource(feedback), if (feedback in hudErrors) Tone.Error else Tone.Ok)
                    val hasCopy = if (editingIcon) selectedIcon != null else selectedLayout != null
                    val currentDirty = if (editingIcon) iconDirty else templateDirty
                    val canSave = if (editingIcon) validOptionalName(variantName) && HudLibrary.validPixels(pixels) else validOptionalName(templateName) && readable
                    if (!editingIcon && isMaster) {
                        // General → Original: one step, since the master is always the one applied.
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (currentDirty) TextButton(onClick = { selectTemplate(null); feedback = R.string.hud_changes_discarded }, enabled = !saving) { Text(stringResource(R.string.action_cancel)) }
                            Button(onClick = { saveMaster(items) }, enabled = !saving && currentDirty && readable, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.hud_save_apply)) }
                        }
                    } else if (!editingIcon && inherits) {
                        // Original of a category: applying it means "use the General layout here" (removes an own template).
                        FilledTonalButton(onClick = { persist(items.copy(applied = items.applied - category), R.string.hud_original_applied) },
                            enabled = !saving && items.applied.containsKey(category), modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.hud_apply_original)) }
                    } else {
                    if (!saving && !blocked && !(hasCopy && !currentDirty)) InlineNote(
                        if (!hasCopy) stringResource(R.string.hud_save_copy_first) else stringResource(R.string.hud_save_changes_first), Tone.Info)
                    Spacer(Modifier.height(4.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (currentDirty) TextButton(onClick = { if (editingIcon) selectIcon(selectedIcon) else selectTemplate(selectedLayout); feedback = R.string.hud_changes_discarded },
                            enabled = !saving) { Text(stringResource(R.string.action_cancel)) }
                        Button(onClick = { if (editingIcon) saveIcon(items, false) else saveTemplate(items, false) },
                            enabled = !saving && canSave && (!hasCopy || currentDirty), modifier = Modifier.weight(1f)) {
                            Text(if (hasCopy) stringResource(R.string.action_save) else stringResource(R.string.hud_save_copy))
                        }
                        FilledTonalButton(onClick = {
                            if (editingIcon) selectedIcon?.let { persist(items.copy(icons = items.icons + (slot to it.id)), R.string.hud_icon_applied) }
                            else selectedLayout?.let { persist(items.copy(applied = items.applied + (category to it.id)), R.string.hud_template_applied) }
                        }, enabled = !saving && hasCopy && !currentDirty && (editingIcon || readable), modifier = Modifier.weight(1f)) { Text(stringResource(R.string.hud_apply_g2)) }
                    }
                    }
                }
            }
        }
    }
    confirmation?.let { action -> AlertDialog(onDismissRequest = { confirmation = null }, title = { Text(stringResource(confirmationText)) },
        dismissButton = { TextButton(onClick = { confirmation = null }) { Text(stringResource(R.string.action_cancel)) } },
        confirmButton = { Button(onClick = { confirmation = null; action() }) { Text(stringResource(R.string.hud_confirm)) } }) }
}

/** Messages shown as errors (they were recognised by their Spanish wording before 19E.2). */
private val hudErrors = setOf(R.string.hud_save_failed, R.string.hud_limit_variants, R.string.hud_limit_templates)

private fun validOptionalName(name: String) = name.isBlank() || HudLibrary.validName(name.trim())

@StringRes internal fun iconNameRes(key: String): Int? = when (key) {
    "weight" -> R.string.icon_weight; "rest" -> R.string.icon_rest; "clock" -> R.string.icon_clock; "check" -> R.string.icon_check
    "straight" -> R.string.icon_straight; "left" -> R.string.icon_left; "right" -> R.string.icon_right; "uturn" -> R.string.icon_uturn
    "exit" -> R.string.icon_exit; "roundabout" -> R.string.icon_roundabout; "merge" -> R.string.icon_merge
    "arrival" -> R.string.icon_arrival; "bus" -> R.string.icon_bus; "train" -> R.string.icon_train; "metro" -> R.string.icon_metro; "stop" -> R.string.icon_stop
    "message" -> R.string.icon_message; "call" -> R.string.icon_call; "timer" -> R.string.icon_timer; "media" -> R.string.icon_media
    "notice" -> R.string.icon_notice; "bank" -> R.string.icon_bank; "calendar" -> R.string.icon_calendar; "tasks" -> R.string.icon_tasks; "car" -> R.string.icon_car
    "home" -> R.string.icon_home; "parcel" -> R.string.icon_parcel; "weather" -> R.string.icon_weather; "download" -> R.string.icon_download
    "transfer" -> R.string.icon_transfer; "shield" -> R.string.icon_shield; "email" -> R.string.icon_email; "sports" -> R.string.icon_sports
    else -> null
}

@Composable
private fun iconName(key: String): String = iconNameRes(key)?.let { stringResource(it) } ?: key

// Only the list filter survives recreation; an open menu is not reopened by itself.
private val iconMenuSaver = listSaver<IconMenuState, Boolean>({ listOf(it.showAll) }, { IconMenuState(showAll = it[0]) })

@Composable
private fun IconChoiceMenu(current: String, choices: List<IconChoice>, state: IconMenuState, change: (IconMenuState) -> Unit,
    pick: (String) -> Unit) {
    val selectedText = stringResource(R.string.hud_selected)
    Box {
        SelectorRow(stringResource(R.string.hud_icon_original), iconName(current)) { change(state.opened()) }
        DropdownMenu(state.expanded, { change(state.dismissed()) }) {
            choices.forEach { choice ->
                when (choice) {
                    is IconChoice.Heading -> DropdownMenuItem(text = { Text(stringResource(choice.title), style = MaterialTheme.typography.labelLarge, color = Visual.muted) },
                        onClick = {}, enabled = false)
                    is IconChoice.Icon -> DropdownMenuItem(
                        text = { Text(iconName(choice.key) + if (choice.foreign) stringResource(R.string.hud_foreign) else "",
                            fontWeight = if (choice.key == current) FontWeight.Bold else null) },
                        modifier = Modifier.semantics { if (choice.key == current) stateDescription = selectedText },
                        onClick = { change(state.picked()); pick(choice.key) })
                    // These two swap the list in place, so the menu stays open.
                    IconChoice.ShowAll -> DropdownMenuItem(text = { Text(stringResource(R.string.hud_show_all)) }, onClick = { change(state.showingAll(true)) })
                    is IconChoice.OnlyCategory -> DropdownMenuItem(text = { Text(stringResource(R.string.hud_only_icons, stringResource(choice.title))) },
                        onClick = { change(state.showingAll(false)) })
                }
            }
        }
    }
}

@Composable
private fun <T> Choice(title: String, current: String, items: List<T>, name: (T) -> String, pick: (T) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        SelectorRow(title, current) { expanded = true }
        DropdownMenu(expanded, { expanded = false }) {
            items.forEach { item -> DropdownMenuItem(text = { Text(name(item)) }, onClick = { expanded = false; pick(item) }) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LibraryActions(busy: Boolean, canSave: Boolean, hasCopy: Boolean, canRestore: Boolean,
    duplicate: () -> Unit, restore: () -> Unit, remove: () -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        if (hasCopy) TextButton(onClick = duplicate, enabled = !busy && canSave) { Text(stringResource(R.string.hud_duplicate)) }
        if (canRestore) TextButton(onClick = restore, enabled = !busy) { Text(stringResource(R.string.hud_use_original)) }
        if (hasCopy) TextButton(onClick = remove, enabled = !busy) { Text(stringResource(R.string.action_delete)) }
    }
}

@Composable
private fun NumberField(label: String, value: Int, modifier: Modifier, change: (Int) -> Unit) {
    var input by rememberSaveable(value, label) { mutableStateOf(value.toString()) }
    Column(modifier) {
        OutlinedTextField(input, { input = it.filter(Char::isDigit).take(3) }, label = { Text(label) }, singleLine = true,
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number))
        if (input != value.toString()) TextButton(onClick = { input.toIntOrNull()?.let(change); input = value.toString() }, enabled = input.isNotEmpty()) { Text(stringResource(R.string.hud_adjust)) }
    }
}

@Composable
private fun PixelEditor(pixels: String, original: String, history: HudHistory<String>, change: (String) -> Unit,
    replace: (HudHistory<String>) -> Unit) {
    var intensity by rememberSaveable { mutableIntStateOf(15) }
    var eraser by rememberSaveable { mutableStateOf(false) }
    var row by rememberSaveable { mutableIntStateOf(1) }
    var column by rememberSaveable { mutableIntStateOf(1) }
    val current by rememberUpdatedState(pixels)
    val currentInk by rememberUpdatedState(if (eraser) '0' else intensity.toString(16).single())
    val paint by rememberUpdatedState(change)
    fun colorAt(index: Int, ink: Char) { if (current.length == 144) paint(current.replaceRange(index, index + 1, ink.toString())) }
    val gridLabel = stringResource(R.string.hud_grid_label)
    val iconLabel = stringResource(R.string.hud_icon_label)
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
        Canvas(Modifier.widthIn(max = 360.dp).fillMaxWidth().aspectRatio(1f).background(Visual.display.lens, RoundedCornerShape(10.dp))
            .semantics { contentDescription = gridLabel }
            .pointerInput(Unit) { detectTapGestures { point ->
                column = (point.x * 12 / size.width).toInt().coerceIn(0, 11) + 1
                row = (point.y * 12 / size.height).toInt().coerceIn(0, 11) + 1
                colorAt((row - 1) * 12 + column - 1, currentInk)
            } }) { drawPixels(pixels, Offset.Zero, size.width, true) }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Canvas(Modifier.size(48.dp).background(Visual.display.lens).semantics { contentDescription = iconLabel }) {
                drawPixels(pixels, Offset.Zero, size.width, false)
            }
            Text(stringResource(R.string.hud_scale_view), color = Visual.muted, style = MaterialTheme.typography.bodySmall)
        }
    }
    Segmented(listOf(stringResource(R.string.hud_draw), stringResource(R.string.hud_erase)), if (eraser) 1 else 0) { eraser = it == 1 }
    Choice(stringResource(R.string.hud_intensity), "$intensity / 15", (1..15).toList(), Int::toString) { intensity = it; eraser = false }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        NumberField(stringResource(R.string.hud_row), row, Modifier.weight(1f)) { row = it.coerceIn(1, 12) }
        NumberField(stringResource(R.string.hud_column), column, Modifier.weight(1f)) { column = it.coerceIn(1, 12) }
    }
    TextButton(onClick = { colorAt((row - 1) * 12 + column - 1, currentInk) }) { Text(stringResource(R.string.hud_paint_cell)) }
    HistoryActions(history, { replace(history.undo()) }, { replace(history.redo()) }, { change(original) })
    TextButton(onClick = { change("0".repeat(144)) }) { Text(stringResource(R.string.hud_clear_grid)) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> HistoryActions(history: HudHistory<T>, undo: () -> Unit, redo: () -> Unit, restore: () -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        TextButton(onClick = undo, enabled = history.canUndo) { Text(stringResource(R.string.hud_undo)) }
        TextButton(onClick = redo, enabled = history.canRedo) { Text(stringResource(R.string.hud_redo)) }
        TextButton(onClick = restore) { Text(stringResource(R.string.hud_restore_edit)) }
    }
}

private fun DrawScope.drawPixels(pixels: String, origin: Offset, side: Float, grid: Boolean) {
    val cell = side / 12f
    pixels.forEachIndexed { index, pixel ->
        val intensity = pixel.digitToInt(16)
        if (intensity > 0) drawRect(Visual.display.ink.copy(alpha = intensity / 15f),
            origin + Offset(index % 12 * cell, index / 12 * cell), Size(cell, cell))
    }
    if (grid) for (line in 0..12) {
        drawLine(Visual.display.grid, origin + Offset(line * cell, 0f), origin + Offset(line * cell, side), 1f)
        drawLine(Visual.display.grid, origin + Offset(0f, line * cell), origin + Offset(side, line * cell), 1f)
    }
}
