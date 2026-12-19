package com.glancenative.presentation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 19E.4: the exit, roundabout and merge glyphs are new in plugin 1.0.0. A plugin up to 0.1.20 refuses a whole design that
 * names a glyph it does not know, so their icon slots travel only in protocol 14; every older protocol gets the rest.
 */
class HudGlyphsSince14Test {
    private val pixels = "f".repeat(144)
    private fun library(vararg slots: String): HudLibrary {
        val variants = slots.map { SavedIcon(HudLibrary.newId(), "Copia ${it.substringAfter('/')}", it.substringAfter('/'), pixels) }
        return HudLibrary(variants = variants, icons = slots.zip(variants).associate { (slot, variant) -> slot to variant.id })
    }

    @Test fun `protocol 14 carries the new icon slots and every older design leaves them out`() {
        val wire = HudDesignStore.wireDesigns(library("NAVIGATION/right", "NAVIGATION/exit", "NAVIGATION/roundabout", "NAVIGATION/merge"))
        for (older in listOf(wire.v1, wire.v2, wire.v3)) {
            assertTrue(checkNotNull(older).contains("\"NAVIGATION/right\""))
            for (glyph in GLYPHS_SINCE_14) assertFalse("$glyph below 14", older.contains("\"NAVIGATION/$glyph\""))
        }
        val current = checkNotNull(wire.v4)
        assertTrue(current.contains("\"NAVIGATION/right\""))
        for (glyph in GLYPHS_SINCE_14) assertTrue("$glyph at 14", current.contains("\"NAVIGATION/$glyph\""))
        assertEquals(wire.v3, current.replace(Regex(""",?"NAVIGATION/(exit|roundabout|merge)":"f{144}""""), "").replace("{,", "{"))
    }

    @Test fun `a design made only of new icons is no design at all below protocol 14`() {
        val wire = HudDesignStore.wireDesigns(library("NAVIGATION/exit"))
        assertNull(wire.v1); assertNull(wire.v2); assertNull(wire.v3)
        assertTrue(checkNotNull(wire.v4).contains("\"NAVIGATION/exit\""))
    }

    @Test fun `without new icons protocols 13 and 14 receive the same design`() {
        val wire = HudDesignStore.wireDesigns(library("NAVIGATION/right", "REST/clock"))
        assertEquals(wire.v3, wire.v4)
    }
}
