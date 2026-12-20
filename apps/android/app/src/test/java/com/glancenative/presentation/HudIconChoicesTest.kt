// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative.presentation

import java.io.File
import java.security.MessageDigest
import org.junit.Assert.*
import org.junit.Test

/** 19D.1.2: the icon menu is a view filter over the shared catalog, and the "Sigue recto" glyph has no stray pixels. */
class HudIconChoicesTest {
    private val assets = File(System.getProperty("ei.repoRoot"), "apps/android/app/src/main/assets/presentation")
    // org.json is not available in JVM unit tests: the two small data files are read with patterns.
    private val hud = File(assets, "hud.json").readText()
    private val glyphs: Map<String, List<Int>> = Regex(""""(\w+)":\[([0-9,]+)]""").findAll(hud.substringAfter("\"glyphs\":{").substringBefore("}"))
        .associate { it.groupValues[1] to it.groupValues[2].split(',').map(String::toInt) }
    private val catalog = glyphs.keys
    private val fileLists: Map<String, List<String>> = Regex(""""([A-Z]+)":\[([a-z",]+)]""")
        .findAll(File(assets, "hud-icon-groups.json").readText().substringAfter("\"categories\":"))
        .associate { it.groupValues[1] to it.groupValues[2].split(',').map { name -> name.trim('"') } }
    private val groups = HudIconGroups.of(fileLists)
    private fun keys(choices: List<IconChoice>) = choices.filterIsInstance<IconChoice.Icon>().map { it.key }
    private fun choices(category: HudCategory, selected: String = category.icon, assigned: Collection<String> = emptyList(),
        all: Boolean = false, custom: Boolean = false) = iconChoices(groups, catalog, category, selected, assigned, all, custom)

    @Test fun `the data names only real icons and real categories and leaves no icon out of the full view`() {
        val listed = notificationCategories.flatMap { groups.offered(it, catalog) }.toSet()
        for (category in notificationCategories) assertTrue("$category offers something", groups.offered(category, catalog).isNotEmpty())
        assertEquals(notificationCategories.map { it.name }.toSet(), fileLists.keys)
        for ((name, icons) in fileLists) for (icon in icons) assertTrue("$name lists a missing icon $icon", icon in catalog)
        val full = groups.grouped(catalog)
        assertEquals("every icon exactly once", catalog.sorted(), full.flatMap { it.second }.sorted())
        assertEquals(catalog, listed + (full.firstOrNull { it.first == HudIconGroups.GENERAL_GROUP }?.second.orEmpty()))
    }

    @Test fun `case A navigation offers only navigation icons and ends with show all`() {
        val list = choices(HudCategory.NAVIGATION)
        assertEquals(listOf("straight", "left", "right", "uturn", "exit", "roundabout", "merge", "arrival", "stop"), keys(list))
        assertTrue(list.none { it is IconChoice.Icon && it.foreign })
        assertEquals(IconChoice.ShowAll, list.last())
    }

    @Test fun `case B workout offers only its own icons`() {
        assertEquals(listOf("weight", "check"), keys(choices(HudCategory.WORKOUT)))
        assertEquals(listOf("message", "email"), keys(choices(HudCategory.MESSAGE)))
        assertEquals(listOf("call"), keys(choices(HudCategory.CALL)))
    }

    @Test fun `case C changing category opens on the icon assigned to the new category`() {
        val library = HudLibrary()
        assertEquals("weight", library.assignedBase(HudCategory.WORKOUT))
        assertEquals("right", library.assignedBase(HudCategory.NAVIGATION))
        // An icon applied in the category on a base that is not its default is the one it opens on (read only).
        val withBus = HudLibrary(icons = mapOf("NAVIGATION/bus" to "x"))
        assertEquals("bus", withBus.assignedBase(HudCategory.NAVIGATION))
        assertEquals("weight", withBus.assignedBase(HudCategory.WORKOUT))
        assertEquals(HudLibrary(icons = mapOf("NAVIGATION/bus" to "x")), withBus)
    }

    @Test fun `case D an icon of another category that is assigned stays listed, selected and marked`() {
        val list = choices(HudCategory.NAVIGATION, selected = "bus", assigned = listOf("bus"))
        assertEquals(IconChoice.Icon("bus", foreign = true), list.filterIsInstance<IconChoice.Icon>().last())
        assertEquals(1, list.count { it is IconChoice.Icon && it.foreign })
        assertEquals(listOf("straight", "left", "right", "uturn", "exit", "roundabout", "merge", "arrival", "stop", "bus"), keys(list))
        // a selected foreign icon that is not assigned is shown too: the view filter never hides what is in use
        assertTrue("weight" in keys(choices(HudCategory.NAVIGATION, selected = "weight")))
    }

    @Test fun `case E show all lists the full catalog grouped and can go back`() {
        val list = choices(HudCategory.NAVIGATION, all = true)
        assertEquals(IconChoice.OnlyCategory(com.glancenative.R.string.hud_cat_navigation), list.first())
        assertEquals(catalog.sorted(), keys(list).sorted())
        assertTrue(list.filterIsInstance<IconChoice.Heading>().map { com.glancenative.TestStrings.es(it.title) }.containsAll(listOf("Notificaciones", "Entrenamiento", "Navegación")))
        assertTrue(list.none { it == IconChoice.ShowAll })
    }

    @Test fun `case F a custom filter sees the full grouped catalog without a toggle`() {
        val list = choices(HudCategory.GENERIC, selected = "bank", custom = true)
        assertEquals(catalog.sorted(), keys(list).sorted())
        assertTrue(list.none { it == IconChoice.ShowAll || it is IconChoice.OnlyCategory })
        assertTrue(list.first() is IconChoice.Heading)
    }

    @Test fun `without the data file the menu falls back to the whole catalog`() {
        assertEquals(catalog.sorted(), keys(iconChoices(HudIconGroups.NONE, catalog, HudCategory.NAVIGATION, "right", emptyList(), false, false)).sorted())
    }

    @Test fun `case G straight has no stray pixels and the other icons did not change`() {
        fun rows(key: String) = List(12) { y -> (0 until 12).joinToString("") { x -> if (glyphs.getValue(key)[y] and (1 shl (11 - x)) != 0) "#" else "." } }
        assertEquals(listOf(
            ".....##.....", "....####....", "...######...", "..########..", ".##########.",
            ".....##.....", ".....##.....", ".....##.....", ".....##.....", ".....##.....", ".....##.....", "............"), rows("straight"))
        assertEquals("row 6, columns 2 and 3", "..", rows("straight")[5].substring(1, 3))
        // 19E.4: exit, roundabout and merge are new (case F below); every icon that existed before keeps its pixels.
        val others = catalog.filter { it != "straight" && it !in GLYPHS_SINCE_14 }.sorted().joinToString("") { key -> "$key:${(0 until 12).joinToString(",") { glyphs.getValue(key)[it].toString() }};" }
        assertEquals("d56965863fb7856e5de265af11e1ebc6e8d4974c90f92adf55512b382655847b",
            MessageDigest.getInstance("SHA-256").digest(others.toByteArray()).joinToString("") { "%02x".format(it) })
    }

    // 19E.4: own icons for exit, roundabout and merge, drawn on the same 12 x 12 grid with 2-pixel strokes.
    @Test fun `case F 19E4 exit roundabout and merge have their own icons, offered under Navigation`() {
        fun rows(key: String) = List(12) { y -> (0 until 12).joinToString("") { x -> if (glyphs.getValue(key)[y] and (1 shl (11 - x)) != 0) "#" else "." } }
        assertEquals(listOf("..##..#####.", "..##..#####.", "..##...####.", "..##..##.##.", "..##.##.....", "..####......",
            "..##........", "..##........", "..##........", "..##........", "..##........", "............"), rows("exit"))
        assertEquals(listOf(".....##.....", "....####....", "...######...", ".....##.....", "...######...", "..##....##..",
            ".##......##.", ".##......##.", ".##......##.", "..##....##..", "...######...", "............"), rows("roundabout"))
        assertEquals(listOf("......##....", ".....####...", "....######..", "......##....", "......##....", "......##....",
            "....####....", "...##.##....", "..##..##....", ".##...##....", "##....##....", "............"), rows("merge"))
        assertTrue(keys(choices(HudCategory.NAVIGATION)).containsAll(GLYPHS_SINCE_14))
        for (key in GLYPHS_SINCE_14) assertTrue("$key has a name", com.glancenative.TestStrings.es(checkNotNull(iconNameRes(key))).isNotBlank())
    }

    @Test fun `case H a copy saved from the old straight icon is the user's and stays valid and untouched`() {
        val old = listOf(96, 240, 504, 1020, 2046, 1632, 96, 96, 96, 96, 96, 0)   // the 0.9.0 matrix, with the two stray pixels
        val pixels = old.joinToString("") { row -> (0 until 12).joinToString("") { x -> if (row and (1 shl (11 - x)) != 0) "f" else "0" } }
        val copy = SavedIcon(HudLibrary.newId(), "Mi flecha", "straight", pixels)
        val library = HudLibrary(variants = listOf(copy), icons = mapOf("NAVIGATION/straight" to copy.id))
        library.validate(catalog)
        assertEquals(copy, library.appliedVariant(HudCategory.NAVIGATION, "straight"))
        assertEquals("f", pixels.substring(5 * 12 + 1, 5 * 12 + 2))   // row 6, column 2: still the user's pixel
        assertEquals("straight", library.assignedBase(HudCategory.NAVIGATION))
    }
}
