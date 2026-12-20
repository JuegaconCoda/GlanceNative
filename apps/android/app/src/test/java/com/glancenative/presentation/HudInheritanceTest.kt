// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative.presentation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * 19B.1A.1: General → Original is the master layout; every category on Original inherits it; a category with its own
 * template keeps it. "Original" is the absence of an applied template id, never a name. Synthetic data only.
 */
class HudInheritanceTest {
    private val root = File(checkNotNull(System.getProperty("ei.repoRoot")))
    private val v2 = HudLayout().withAnchors(HudPlacement.DEFAULTS)
    private val master = HudElement.CLOCK.move(HudElement.TITLE.move(v2, 140, 8), 4, 8)
    private val master2 = HudElement.BATTERY.move(master, 300, 14)
    private val own = HudElement.BATTERY.move(v2, 4, 248)
    private fun id(n: Int) = "00000000-0000-4000-8000-00000000000$n"

    @Test fun `the category list starts with General then Notificaciones, and hud json lists the notification categories`() {
        assertEquals(listOf("General", "Notificaciones", "Entrenamiento", "Descanso", "Navegación", "Transporte", "Temporizador",
            "Mensajes", "Llamadas", "Multimedia"), HudCategory.entries.map { com.glancenative.TestStrings.es(it.title) })
        val json = File(root, "apps/android/app/src/main/assets/presentation/hud.json").readText()
        assertTrue(json.contains("\"categories\":[${notificationCategories.joinToString(",") { "\"${it.name}\"" }}]"))
        assertFalse(HudCategory.GENERAL in notificationCategories)
    }

    @Test fun `matrix - Original inherits the master in every category, an own template stays independent`() {
        val transit = SavedLayout(id(1), "Mi transporte", HudCategory.TRANSIT, own)
        val chat = SavedLayout(id(2), "Mis mensajes", HudCategory.MESSAGE, own)
        val library = HudLibrary(templates = listOf(transit, chat), applied = mapOf(HudCategory.TRANSIT to transit.id, HudCategory.MESSAGE to chat.id),
            master = master)
        library.validate(emptySet())
        assertEquals(master, library.effectiveLayout(HudCategory.GENERAL))
        for (category in notificationCategories) {
            val expected = if (category == HudCategory.TRANSIT || category == HudCategory.MESSAGE) own else master
            assertEquals(category.name, expected, library.effectiveLayout(category))
        }
        // Editing General again changes only the inheriting categories.
        val edited = library.copy(master = master2)
        for (category in notificationCategories)
            assertEquals(category.name, if (category == HudCategory.TRANSIT || category == HudCategory.MESSAGE) own else master2, edited.effectiveLayout(category))
        // Back to Original in TRANSIT: the current master.
        assertEquals(master2, edited.copy(applied = edited.applied - HudCategory.TRANSIT).effectiveLayout(HudCategory.TRANSIT))
        // No master: the original positions, as before 19B.1A.1.
        assertEquals(HudLayout(), HudLibrary().effectiveLayout(HudCategory.REST))
    }

    @Test fun `a copy of Original is independent whatever its name, and General has no templates of its own`() {
        // A copy named exactly like the system template is still a template with its own id: it does not follow General.
        val copy = SavedLayout(id(3), "Original", HudCategory.REST, master)
        val library = HudLibrary(templates = listOf(copy), applied = mapOf(HudCategory.REST to copy.id), master = master)
        library.validate(emptySet())
        assertEquals(master, library.copy(master = master2).effectiveLayout(HudCategory.REST))
        val renamed = library.copy(templates = listOf(copy.copy(name = "Renombrada")))
        assertEquals(master2, renamed.copy(master = master2, applied = emptyMap()).effectiveLayout(HudCategory.REST))
        for (bad in listOf(HudLibrary(templates = listOf(SavedLayout(id(4), "G", HudCategory.GENERAL, v2))),
            HudLibrary(templates = listOf(copy), applied = mapOf(HudCategory.GENERAL to copy.id))))
            assertTrue(runCatching { bad.validate(emptySet()) }.isFailure)
        // The master applies to contextual categories too, so it must be readable with their caption.
        val high = v2.copy(y = 10, caption = true)
        assertTrue(runCatching { HudLibrary(master = high).validate(emptySet()) }.isFailure)
    }

    @Test fun `migration from 0_2_1 keeps every template and selection and promotes nothing`() {
        // What 0.2.1 stored after editing "General": a copy applied to GENERIC (now shown as Notificaciones).
        val former = SavedLayout(id(5), "Mi diseño · General", HudCategory.GENERIC, master)
        val rest = SavedLayout(id(6), "Descanso", HudCategory.REST, own)
        val migrated = HudLibrary(templates = listOf(former, rest), applied = mapOf(HudCategory.GENERIC to former.id, HudCategory.REST to rest.id))
        migrated.validate(emptySet())
        assertNull("no template becomes the master on its own", migrated.master)
        assertEquals(master, migrated.effectiveLayout(HudCategory.GENERIC))
        assertEquals(own, migrated.effectiveLayout(HudCategory.REST))
        assertEquals(HudLayout(), migrated.effectiveLayout(HudCategory.MESSAGE))
        // Idempotent: deriving the wire again (as every restart does) gives the same designs.
        assertEquals(HudDesignStore.wireDesigns(migrated), HudDesignStore.wireDesigns(migrated.copy()))
    }

    @Test fun `wire - v3 carries the master and only own templates, 11 and 10 receive every category already resolved`() {
        val transit = SavedLayout(id(7), "Mi transporte", HudCategory.TRANSIT, own)
        val library = HudLibrary(templates = listOf(transit), applied = mapOf(HudCategory.TRANSIT to transit.id), master = master)
        val (v1, v2wire, v3) = HudDesignStore.wireDesigns(library)
        val values = { layout: HudLayout -> layout.values().joinToString(",", "[", "]") }
        assertEquals("{\"v\":3,\"master\":${values(master)},\"layouts\":{\"TRANSIT\":${values(own)}},\"icons\":{}}", v3)
        for (category in notificationCategories)
            assertTrue(category.name, v2wire!!.contains("\"${category.name}\":${values(if (category == HudCategory.TRANSIT) own else master)}"))
        // Protocol 10 gets the part each resolved layout can draw in v1 (text block and icon of the master and of TRANSIT).
        for (category in notificationCategories) assertTrue(category.name, v1!!.contains("\"${category.name}\":${values(master.v1OrNull()!!)}"))
        assertNull(HudDesignStore.wireDesigns(HudLibrary()).v3)
        // A v1 master (no anchors) still reaches protocol 10 in every category.
        val classic = HudLayout(x = 104, y = 100, width = 440)
        assertTrue(HudDesignStore.wireDesigns(HudLibrary(master = classic)).v1!!.contains("\"REST\":${values(classic)}"))
        // The production plugin parser accepts each version only in its own protocol.
        val rows = listOf(Triple("v3-at-12", 12, v3!!), Triple("v3-at-11", 11, v3), Triple("v2-at-11", 11, v2wire!!), Triple("v1-at-10", 10, v1!!))
            .joinToString(",", "[", "]") { (name, protocol, design) -> "{\"name\":\"$name\",\"protocol\":$protocol,\"design\":\"${design.replace("\"", "\\\"")}\"}" }
        val file = File.createTempFile("ei-inheritance", ".json").apply { deleteOnExit(); writeText(rows) }
        val process = ProcessBuilder("node", "--import", "tsx", File(root, "apps/even-hub/test/placement-check.ts").absolutePath, "design", file.absolutePath)
            .directory(root).redirectErrorStream(true).start()
        if (!process.waitFor(30, TimeUnit.SECONDS)) { process.destroyForcibly(); fail("placement-check exceeded its deadline") }
        val output = process.inputStream.bufferedReader().readText().take(4000)
        assertEquals(output, 0, process.exitValue())
        assertTrue(output, output.contains("PASS: design v3-at-12 TRANSIT:15 master:15"))
        assertTrue(output, output.contains("REJECT: design v3-at-11"))
        assertTrue(output, output.contains("PASS: design v2-at-11 CALL:15,GENERIC:15,MEDIA:15,MESSAGE:15,NAVIGATION:15,REST:15,TIMER:15,TRANSIT:15,WORKOUT:15"))
        assertTrue(output, output.contains("PASS: design v1-at-10"))
    }
}
