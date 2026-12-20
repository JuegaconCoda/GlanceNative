// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative.presentation

import java.io.File
import org.junit.Assert.*
import org.junit.Test

/**
 * 19D.1.3, cases K and L. The JVM suite has no Compose UI test runtime (and the instrumented suite needs the emulator), so the
 * menu's view state is a plain class driven here exactly as the screen drives it, plus a source check that the menu cannot
 * reach the store.
 */
class HudIconMenuTest {
    private val assets = File(System.getProperty("ei.repoRoot"), "apps/android/app/src/main/assets/presentation")
    private val catalog = Regex(""""(\w+)":\[([0-9,]+)]""").findAll(File(assets, "hud.json").readText()
        .substringAfter("\"glyphs\":{").substringBefore("}")).map { it.groupValues[1] }.toSet()
    private val groups = HudIconGroups.of(Regex(""""([A-Z]+)":\[([a-z",]+)]""")
        .findAll(File(assets, "hud-icon-groups.json").readText().substringAfter("\"categories\":"))
        .associate { it.groupValues[1] to it.groupValues[2].split(',').map { name -> name.trim('"') } })
    private fun choices(state: IconMenuState, selected: String) =
        iconChoices(groups, catalog, HudCategory.NAVIGATION, selected, emptyList(), state.showAll, custom = false)

    @Test fun `case K picking from show all returns to the category view with the choice selected and marked`() {
        var state = IconMenuState().opened().showingAll(true)
        assertTrue(choices(state, "straight").first() is IconChoice.OnlyCategory)
        // The user picks "bus" (Transporte) from the full catalog.
        state = state.picked()
        assertFalse(state.expanded)
        assertFalse(state.showAll)
        val list = choices(state, "bus")
        assertEquals(IconChoice.ShowAll, list.last())
        assertTrue(IconChoice.Icon("bus", foreign = true) in list)
        assertTrue(IconChoice.Icon("straight") in list)
        // A pick of the category's own icon is listed plainly.
        assertTrue(IconChoice.Icon("left") in choices(IconMenuState().opened().showingAll(true).picked(), "left"))
    }

    @Test fun `case L opening swapping and closing the menu leave no trace and cannot write`() {
        val closed = IconMenuState()
        assertEquals(closed, closed.opened().dismissed())
        assertEquals(closed, closed.opened().showingAll(true).showingAll(false).dismissed())
        // The menu code holds only this view state and a pick callback; the store is reached only by the editor's Save.
        val source = File(System.getProperty("ei.repoRoot"),
            "apps/android/app/src/main/java/com/glancenative/presentation/HudEditor.kt").readText().replace("\r\n", "\n")
        val menu = source.substringAfter("private fun IconChoiceMenu(").substringBefore("\n}\n")
        for (forbidden in listOf("HudDesignStore", "save(", "write(", "SharedPreferences", "selectIcon", "context"))
            assertFalse("the menu must not reach $forbidden", menu.contains(forbidden))
        assertEquals(1, Regex("""HudDesignStore\.save\(""").findAll(source).count())
    }
}
