// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative.presentation

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class HudDesignTest {
    @Test fun sharedCatalogAgreesWithAndroidDimensionsAndCategories() {
        val json = File(System.getProperty("ei.repoRoot"), "apps/android/app/src/main/assets/presentation/hud.json").readText()
        assertTrue(json.contains("\"screen\":[576,288]"))
        assertTrue(json.contains("\"defaults\":[${HudLayout().values().joinToString(",")}]"))
        assertTrue(json.contains("\"sizes\":[${HudLayout.sizes.joinToString(",")}]"))
        assertTrue(json.contains("\"categories\":[${notificationCategories.joinToString(",") { "\"${it.name}\"" }}]"))
    }

    @Test fun dragAndResizeCannotCoverReservedRegions() {
        val small = HudLayout().resize(20, 20).moveBody(900, 900)
        assertEquals(listOf(320, 144, 240, 82), small.values().take(4))
        val moved = small.moveBody(-999, -999).resize(999, 999).resizeIcon(24).moveIcon(999, 999)
        assertEquals(listOf(84, 96, 476, 130, 58, 202, 24), moved.values().take(7))
        assertTrue(moved.valid)
        assertTrue(moved.resizeIcon(48).valid)
        assertThrows(IllegalArgumentException::class.java) { HudLayout.from(moved.values().toMutableList().apply { this[0] = 70 }) }
    }

    @Test fun historyCommitsOnlyEditsAndDropsRedoAfterNewEdit() {
        val start = HudHistory(HudLayout())
        val moved = start.value.moveBody(90, 105)
        val changed = start.edit(moved)
        assertEquals(start.value, changed.undo().value)
        assertEquals(moved, changed.undo().redo().value)
        assertFalse(changed.undo().edit(HudLayout(brightness = 3)).canRedo)
        assertSame(changed, changed.edit(changed.value))
    }

    @Test fun deletingAPersonalCopyRestoresTheOriginalWithoutTouchingOtherCategories() {
        val layout = SavedLayout(HudLibrary.newId(), "Mapa", HudCategory.NAVIGATION, HudLayout())
        val message = SavedLayout(HudLibrary.newId(), "Mensajes", HudCategory.MESSAGE, HudLayout())
        val icon = SavedIcon(HudLibrary.newId(), "Mi giro", "right", "a".repeat(144))
        val library = HudLibrary(listOf(layout, message), listOf(icon), mapOf(HudCategory.NAVIGATION to layout.id, HudCategory.MESSAGE to message.id),
            mapOf("NAVIGATION/right" to icon.id))
        library.validate(setOf("right"))
        assertEquals(mapOf(HudCategory.MESSAGE to message.id), library.withoutTemplate(layout.id).applied)
        assertTrue(library.withoutIcon(icon.id).icons.isEmpty())
        assertThrows(IllegalArgumentException::class.java) { library.copy(icons = mapOf("NAVIGATION/left" to icon.id)).validate(setOf("right")) }
        assertThrows(IllegalArgumentException::class.java) { library.copy(variants = listOf(icon.copy(pixels = "F".repeat(144)))).validate(setOf("right")) }
    }

    @Test fun editorReopensOnTheAppliedTemplateAndVariantInsteadOfOriginal() {
        val mine = SavedLayout("t1", "Mi navegación", HudCategory.NAVIGATION, HudLayout())
        val other = SavedLayout("t2", "Otra", HudCategory.NAVIGATION, HudLayout())
        val icon = SavedIcon("v1", "Mi flecha", "right", "")
        val library = HudLibrary(listOf(mine, other), listOf(icon), mapOf(HudCategory.NAVIGATION to "t1"), mapOf("NAVIGATION/right" to "v1"))
        assertEquals(mine, library.appliedTemplate(HudCategory.NAVIGATION))
        assertEquals(icon, library.appliedVariant(HudCategory.NAVIGATION, "right"))
        // Nothing applied: the editor keeps showing "Original".
        assertNull(library.appliedTemplate(HudCategory.MESSAGE))
        assertNull(library.appliedVariant(HudCategory.NAVIGATION, "left"))
        assertNull(library.appliedVariant(HudCategory.MESSAGE, "right"))
    }
}
