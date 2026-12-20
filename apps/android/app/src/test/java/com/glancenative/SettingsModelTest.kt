// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Phase 19A.1: Settings order, theme defaults and the exact external links. */
class SettingsModelTest {
    @Test fun settingsSectionsKeepTheMandatoryOrder() {
        // 19E.1: LANGUAGE is new, right after PERSONALIZATION; the rest keeps the 19A.1 order. Titles are resources
        // now (AppLanguageResourcesTest checks that their Spanish text is the 0.9.2 one).
        assertEquals(listOf("PERSONALIZATION", "LANGUAGE", "NOTIFICATIONS", "DEVICES", "PRIVACY", "DIAGNOSTICS", "REPORT", "ABOUT"),
            SettingsSection.entries.map { it.name })
        assertEquals(SettingsSection.entries.size, SettingsSection.entries.map { it.title }.toSet().size)
        assertEquals(SettingsSection.entries.size, SettingsSection.entries.map { it.description }.toSet().size)
        assertFalse("the report is a direct link, not a page", SettingsSection.REPORT.page)
        assertTrue(SettingsSection.entries.filter { it != SettingsSection.REPORT }.all { it.page })
    }

    @Test fun onlyRealPagesCanBeRestoredAndBackReturnsToTheList() {
        assertEquals(SettingsSection.DIAGNOSTICS, SettingsSection.parse("DIAGNOSTICS"))
        assertNull(SettingsSection.parse("REPORT"))
        assertNull(SettingsSection.parse("MISSING"))
        assertNull(SettingsSection.parse(null))
        assertNull(settingsBack(SettingsSection.PRIVACY))
        assertNull(settingsBack(null))
    }

    @Test fun themeDefaultsToTheSystemAndRoundTrips() {
        assertEquals(ThemeMode.SYSTEM, ThemeMode.parse(null))
        assertEquals(ThemeMode.SYSTEM, ThemeMode.parse("purple"))
        for (mode in ThemeMode.entries) assertEquals(mode, ThemeMode.parse(mode.storage))
        assertEquals(listOf(R.string.theme_system, R.string.theme_light, R.string.theme_dark), ThemeMode.entries.map { it.label })
    }

    @Test fun externalLinksAreExactAndNeverCrashWithoutABrowser() {
        assertEquals("https://docs.google.com/forms/d/e/1FAIpQLScm2mD9zT83xO_x-bN5mTavqEZsrNEkXUIpwGjGo9g6tmKu7A/viewform?usp=header",
            ExternalLinks.REPORT_PROBLEM)
        assertEquals("https://ko-fi.com/coda31641yt", ExternalLinks.SUPPORT_PROJECT)
        var opened: String? = null
        assertTrue(ExternalLinks.open(ExternalLinks.SUPPORT_PROJECT) { opened = it })
        assertEquals(ExternalLinks.SUPPORT_PROJECT, opened)
        assertFalse(ExternalLinks.open(ExternalLinks.REPORT_PROBLEM) { throw IllegalStateException("no browser") })
    }
}
