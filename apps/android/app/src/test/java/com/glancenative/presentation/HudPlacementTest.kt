// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative.presentation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * 19B.1A: free placement of the HUD elements. The Android model must produce exactly the rectangles and verdicts of the
 * plugin model, and every design it sends must be accepted by the production plugin parser. Synthetic data only.
 */
class HudPlacementTest {
    private val root = File(checkNotNull(System.getProperty("ei.repoRoot")))
    private val v2 = HudLayout().withAnchors(HudPlacement.DEFAULTS)

    private fun node(script: String, mode: String, json: String): String {
        val file = File.createTempFile("ei-placement", ".json").apply { deleteOnExit(); writeText(json) }
        val process = ProcessBuilder("node", "--import", "tsx", File(root, script).absolutePath, mode, file.absolutePath)
            .directory(root).redirectErrorStream(true).start()
        if (!process.waitFor(30, TimeUnit.SECONDS)) { process.destroyForcibly(); fail("$script exceeded its deadline") }
        val output = process.inputStream.bufferedReader().readText().take(6000)
        assertEquals(output, 0, process.exitValue())
        return output
    }

    private fun box(b: Box) = """{"x":${b.x},"y":${b.y},"w":${b.w},"h":${b.h}}"""

    @Test fun `constants are the placement section of the shared hud json`() {
        val json = File(root, "apps/android/app/src/main/assets/presentation/hud.json").readText()
        val p = HudPlacement
        val expected = """"placement":{"step":${p.STEP},"defaults":[22,8,434,8,430,237],""" +
            """"head":[${p.TITLE_MIN},${p.TITLE_MAX},${p.TITLE_H},${p.PIN_INSET},${p.PIN_DY},${p.PIN_SIZE}],"clock":[${p.CLOCK_W},${p.CLOCK_H}],""" +
            """"power":[${p.POWER_W},${p.POWER_H},${p.POWER_TEXT_W},${p.POWER_TEXT_H},${p.POWER_TEXT_DX},${p.POWER_TEXT_DY},${p.POWER_MAX_Y}],""" +
            """"freeBody":[${p.BODY_MIN_W},${p.BODY_MIN_H},${p.CAPTION_H}],"foot":[${p.FOOT_X},${p.FOOT_COMPACT_Y},${p.FOOT_EXPANDED_Y},${p.FOOT_W},${p.FOOT_H}],""" +
            """"tolerance":${p.TOLERANCE}}"""
        assertTrue(json.contains(expected))
        val d = HudPlacement.DEFAULTS
        assertEquals(listOf(22, 8, 434, 8, 430, 237), listOf(d.titleX, d.titleY, d.clockX, d.clockY, d.powerX, d.powerY))
    }

    @Test fun `every case of the shared fixture gives the same rectangles and verdicts as the plugin`() {
        val fixture = File(root, "apps/even-hub/test/fixtures/placement-cases.json").readText()
        val cases = Regex(""""name": "([^"]+)",\s*"layout": \[([^\]]*)],\s*"captioned": (true|false),\s*"pinned": (true|false)""").findAll(fixture).toList()
        assertTrue(cases.size >= 12)
        val rows = cases.joinToString(",", "[", "]") { match ->
            val (name, values, captioned, pinned) = match.destructured
            // Built directly: the fixture also holds invalid layouts, which HudLayout.from rejects on purpose.
            val v = values.split(',').map { it.trim().toInt() }
            val layout = HudLayout(v[0], v[1], v[2], v[3], v[4], v[5], v[6], v[7] == 1, v[8], HudAnchors(v[9], v[10], v[11], v[12], v[13], v[14]))
            val placed = HudPlacement.place(layout, pinned.toBoolean())
            val issues = HudPlacement.issues(layout, captioned.toBoolean()).joinToString(",", "[", "]") { issue ->
                """{"kind":"${issue.kind.name.lowercase()}","elements":[${issue.elements.joinToString(",") { "\"$it\"" }}]}"""
            }
            """{"name":"$name","placed":{"title":${box(placed.title)},"pin":${box(placed.pin)},"titleInset":${placed.titleInset},""" +
                """"clock":${box(placed.clock)},"power":${box(placed.power)},"powerText":${box(placed.powerText)},"body":${box(placed.body)},""" +
                """"caption":${box(placed.caption)},"icon":${box(placed.icon)}},"issues":$issues,""" +
                """"valid":${HudPlacement.drawable(layout, captioned.toBoolean())}}"""
        }
        val output = node("apps/even-hub/test/placement-check.ts", "placement", rows)
        assertEquals(cases.size, Regex("PASS: placement").findAll(output).count())
    }

    @Test fun `v1 templates keep their nine values and original ranges, anchors make a fifteen value v2 layout`() {
        assertEquals(9, HudLayout().values().size)
        assertEquals(HudLayout(), HudLayout.from(HudLayout().values()))
        assertEquals(15, v2.values().size)
        assertEquals(v2, HudLayout.from(v2.values()))
        assertEquals(HudLayout(), v2.v1OrNull())
        // A text block moved outside the original columns has no v1 equivalent: an older plugin keeps the original.
        assertNull(HudElement.TEXT.move(v2, 0, 40).v1OrNull())
        assertTrue(runCatching { HudLayout.from(HudLayout().values() + listOf(22, 8)) }.isFailure)
    }

    @Test fun `each element moves alone, on the 2 px grid and never outside the HUD`() {
        for (element in HudElement.entries) {
            val far = element.move(v2, 9999, 9999); val near = element.move(v2, -9999, -9999)
            for (layout in listOf(far, near)) assertTrue("$element stays inside", layout.valid)
            assertTrue(element.box(far).let { it.x + it.w <= HudPlacement.W && it.y + it.h <= HudPlacement.H })
            val odd = element.move(v2, 101, 61)
            assertEquals(0, element.box(odd).x % 2); assertEquals(0, element.box(odd).y % 2)
            // Other elements do not move.
            for (other in HudElement.entries - element) assertEquals("$element moved $other", other.box(v2), other.box(odd))
        }
        assertEquals(HudPlacement.DEFAULTS, HudElement.CLOCK.reset(HudElement.CLOCK.move(v2, 10, 200)).anchors)
    }

    @Test fun `the battery group moves as one unit, image and text fallback together`() {
        val moved = HudElement.BATTERY.move(v2, 300, 14)
        val placed = HudPlacement.place(moved, false)
        assertEquals(Box(300, 14, 124, 20), placed.power)
        assertEquals(Box(180, 5, 244, 40), placed.powerText)
        assertEquals(HudPlacement.POWER_MAX_Y, HudElement.BATTERY.box(HudElement.BATTERY.move(v2, 0, 999)).y)
    }

    @Test fun `unreadable overlaps block saving, covered images only warn, and a readable position is proposed`() {
        val overText = HudElement.TITLE.move(v2, 60, 120)
        assertFalse(overText.validFor(HudCategory.MESSAGE))
        assertTrue(HudPlacement.issues(overText, true).any { it.kind == IssueKind.CONFLICT && it.elements == listOf("title", "text") })
        val fix = HudElement.TITLE.nearestReadable(overText, true)
        assertNotNull(fix)
        assertTrue(fix!!.validFor(HudCategory.MESSAGE))
        // The suggestion keeps a clear margin, not just the 4 px tolerance (the clock dragged onto the title).
        val clockOnTitle = HudElement.CLOCK.move(v2, 74, 8)
        val clockFix = HudElement.CLOCK.nearestReadable(clockOnTitle, true)!!
        val clock = HudElement.CLOCK.box(clockFix); val title = HudElement.TITLE.box(clockFix)
        assertTrue("clock $clock vs title $title", clock.y >= title.y + title.h + HudElement.CLEARANCE || clock.x >= title.x + title.w + HudElement.CLEARANCE ||
            clock.x + clock.w + HudElement.CLEARANCE <= title.x)
        val coveredIcon = HudElement.ICON.move(v2, 100, 110)
        assertTrue(coveredIcon.validFor(HudCategory.MESSAGE))
        assertTrue(HudPlacement.issues(coveredIcon, true).single().kind == IssueKind.COVERED)
        // The caption only counts for contextual categories, like the plugin.
        val high = v2.copy(y = 10)
        assertTrue(HudPlacement.issues(high, true).contains(Issue(IssueKind.BOUNDS, listOf("text"))))
        assertTrue(HudPlacement.issues(high, false).none { it.kind == IssueKind.BOUNDS })
    }

    @Test fun `the plugin parser accepts what Android sends, v1 for protocol 10 and v2 for protocol 11`() {
        val id = { n: Int -> "00000000-0000-4000-8000-00000000000$n" }
        val classic = SavedLayout(id(1), "Clásica", HudCategory.REST, HudLayout(x = 104, y = 100, width = 440))
        val free = SavedLayout(id(2), "Libre", HudCategory.MESSAGE, HudElement.CLOCK.move(HudElement.BATTERY.move(v2, 300, 14), 434, 8))
        val outside = SavedLayout(id(3), "Fuera", HudCategory.GENERIC, HudElement.TEXT.move(v2, 0, 50))
        val library = HudLibrary(templates = listOf(classic, free, outside),
            applied = mapOf(HudCategory.REST to classic.id, HudCategory.MESSAGE to free.id, HudCategory.GENERIC to outside.id))
        library.validate(setOf("notice"))
        val (v1, v2wire, _) = HudDesignStore.wireDesigns(library)
        assertEquals("""{"v":1,"layouts":{"REST":[104,100,440,118,26,68,48,1,4],"MESSAGE":[84,96,464,118,26,68,48,1,4]},"icons":{}}""", v1)
        assertTrue(v2wire!!.startsWith("{\"v\":2,\"layouts\":{\"GENERIC\":[0,50,"))
        val rows = listOf("v1-at-10" to 10 to v1!!, "v1-at-11" to 11 to v1, "v2-at-11" to 11 to v2wire, "v2-at-10" to 10 to v2wire)
            .joinToString(",", "[", "]") { (head, design) -> """{"name":"${head.first}","protocol":${head.second},"design":"${design.replace("\"", "\\\"")}"}""" }
        val output = node("apps/even-hub/test/placement-check.ts", "design", rows)
        assertTrue(output, output.contains("PASS: design v1-at-10 MESSAGE:9,REST:9"))
        assertTrue(output, output.contains("PASS: design v1-at-11 MESSAGE:9,REST:9"))
        assertTrue(output, output.contains("PASS: design v2-at-11 GENERIC:15,MESSAGE:15,REST:9"))
        assertTrue(output, output.contains("REJECT: design v2-at-10"))
        // Nothing custom: no design at all, as before.
        assertEquals(WireDesigns(null, null, null, null), HudDesignStore.wireDesigns(HudLibrary()))
    }

    @Test fun `a library with an unreadable v2 template cannot be validated (and so never saved)`() {
        val bad = SavedLayout("00000000-0000-4000-8000-000000000009", "Mala", HudCategory.MESSAGE, HudElement.TITLE.move(v2, 60, 120))
        assertTrue(runCatching { HudLibrary(templates = listOf(bad)).validate(emptySet()) }.isFailure)
    }
}
