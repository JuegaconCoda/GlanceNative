// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative.content

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test

class AppLabelsTest {
    @Test fun officialCaseAndLocalizedLettersSurvive() {
        listOf("Komoot", "Hevy", "WhatsApp", "Organic Maps", "Reloj & Música").forEach {
            assertEquals(it, normalizeAppLabel(it))
        }
    }

    @Test fun normalizesWhitespaceAndDropsControlCharacters() {
        assertEquals("Ruta & mapa", normalizeAppLabel(" \u202eRuta\t&\nmapa\u0000 "))
        assertNull(normalizeAppLabel(" \u202e\u0000 "))
    }

    @Test fun boundingDoesNotSplitSurrogates() {
        assertEquals("a".repeat(63), normalizeAppLabel("a".repeat(63) + "🗺️"))
    }

    @Test fun applicationLabelTakesPriorityAndMissingLabelsUseAnUnambiguousLauncher() {
        val source = "net.freshinstall.n7"
        assertEquals("旅の記録", chooseAppLabel(source, "旅の記録") { error("No launcher lookup for a named app") })
        assertEquals("My Signal", chooseAppLabel(source, source) { listOf(" My Signal ", "My Signal", source) })
        assertNull(chooseAppLabel(source, null) { listOf("Personal", "Business") })
        assertNull(chooseAppLabel(source, " ") { emptyList() })
    }

    @Test fun platformAndLongInstalledPackageNamesAreSupportedOnlyByTheNewProjection() {
        val longest = "org." + "a".repeat(MAX_CONTENT_PACKAGE_LENGTH - 4)
        for (source in listOf("android", longest)) {
            assertTrue(validContentPackage(source))
            assertFalse(validLegacyContentPackage(source))
        }
        assertFalse(validContentPackage(longest + "z"))
        assertFalse(validContentPackage("not-a-package"))
    }
}
