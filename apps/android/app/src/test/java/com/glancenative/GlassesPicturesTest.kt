// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Phase 19A: the app ships no product picture; the user's own pictures are optional and local. Validation: PictureImportTest. */
class GlassesPicturesTest {
    @Test fun noPictureByDefaultAndMissingSlotsFallBackToTheClosestOne() {
        for (state in ConnectionPicture.entries) assertNull(GlassesPictures.resolve(emptySet(), state))
        val all = GlassesSlot.entries.toSet()
        assertEquals(GlassesSlot.CLOSED, GlassesPictures.resolve(all, ConnectionPicture.CLOSED))
        assertEquals(GlassesSlot.OPENING, GlassesPictures.resolve(all, ConnectionPicture.OPENING))
        assertEquals(GlassesSlot.OPEN, GlassesPictures.resolve(all, ConnectionPicture.OPEN))
        val onlyOpen = setOf(GlassesSlot.OPEN)
        assertEquals(GlassesSlot.OPEN, GlassesPictures.resolve(onlyOpen, ConnectionPicture.CLOSED))
        assertEquals(GlassesSlot.OPEN, GlassesPictures.resolve(onlyOpen, ConnectionPicture.OPENING))
        assertEquals(GlassesSlot.CLOSED, GlassesPictures.resolve(setOf(GlassesSlot.CLOSED), ConnectionPicture.OPEN))
        assertNull("an opening animation alone never replays as a still", GlassesPictures.resolve(setOf(GlassesSlot.OPENING), ConnectionPicture.OPEN))
    }
}
