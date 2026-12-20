// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

/** Phase 19E.1: app language model and the protocol 13 environment (decision D18 Q2 and Q3). Pure JVM, no Android. */
class AppLanguageTest {
    @Test fun storedChoiceDefaultsToTheSystemAndRoundTrips() {
        assertEquals(AppLanguage.SYSTEM, AppLanguage.parse(null))
        assertEquals(AppLanguage.SYSTEM, AppLanguage.parse("fr"))
        for (language in AppLanguage.entries) assertEquals(language, AppLanguage.parse(language.storage))
        assertEquals(listOf("system", "es", "en"), AppLanguage.entries.map { it.storage })
        assertEquals(listOf(null, "es", "en"), AppLanguage.entries.map { it.tag })
    }

    @Test fun appCompatAndLocaleManagerTagsMapToTheChoice() {
        assertEquals(AppLanguage.SYSTEM, AppLanguage.fromTags(""))
        assertEquals(AppLanguage.SYSTEM, AppLanguage.fromTags(null))
        assertEquals(AppLanguage.SPANISH, AppLanguage.fromTags("es"))
        assertEquals(AppLanguage.SPANISH, AppLanguage.fromTags("es-ES"))
        assertEquals(AppLanguage.ENGLISH, AppLanguage.fromTags("en-US,es"))
        assertEquals(AppLanguage.SYSTEM, AppLanguage.fromTags("fr-FR"))
    }

    @Test fun primaryLanguageSubtag() {
        assertEquals("es", languageOf("es-419"))
        assertEquals("en", languageOf("EN_us"))
        assertEquals("fr", languageOf(" fr "))
        assertNull(languageOf(""))
        assertNull(languageOf(null))
    }

    @Test fun anExplicitChoiceWinsAndSystemFallsBackToEnglishForOtherLanguages() {
        // Case A: Spanish phone, «System» -> Spanish, as in 0.9.2.
        assertEquals("es", effectiveLocale(AppLanguage.SYSTEM, listOf("es-ES")))
        assertEquals("es", effectiveLocale(AppLanguage.SYSTEM, listOf("es-419", "en-US")))
        assertEquals("en", effectiveLocale(AppLanguage.SYSTEM, listOf("en-GB")))
        // Case C: French phone, «System» -> English (Q2); a Spanish entry later in the list is used, as resource matching does.
        assertEquals("en", effectiveLocale(AppLanguage.SYSTEM, listOf("fr-FR")))
        assertEquals("en", effectiveLocale(AppLanguage.SYSTEM, listOf("ca-ES", "de-DE")))
        assertEquals("es", effectiveLocale(AppLanguage.SYSTEM, listOf("fr-FR", "es-ES")))
        assertEquals("en", effectiveLocale(AppLanguage.SYSTEM, emptyList()))
        // Case B: explicit choice.
        assertEquals("en", effectiveLocale(AppLanguage.ENGLISH, listOf("es-ES")))
        assertEquals("es", effectiveLocale(AppLanguage.SPANISH, listOf("fr-FR")))
    }

    @Test fun protocol13EnvironmentHasClosedValues() {
        assertEquals(""","locale":"es","clock":"24"""", PresentationEnvironment.of("es", true).json())
        assertEquals(""","locale":"en","clock":"12"""", PresentationEnvironment.of("en", false).json())
        assertEquals(PresentationEnvironment("es", "24"), PresentationEnvironment.FALLBACK)
        for ((locale, clock) in listOf("fr" to "24", "ES" to "24", "es" to "12h", "" to "", "es-ES" to "24"))
            assertThrows(IllegalArgumentException::class.java) { PresentationEnvironment(locale, clock) }
    }
}
