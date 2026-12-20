// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative

import com.glancenative.content.AppContentPolicy
import com.glancenative.content.ContentLevel
import org.junit.Assert.*
import org.junit.Test

/** 19C: the first-run guide follows real state, step by step, and never marks a permission Android has not granted. */
class SetupGuideTest {
    private val shown = AppContentPolicy(ContentLevel.TITLE_AND_TEXT, transmit = true)

    @Test fun `a clean install starts with the requirements and Android access is not assumed`() {
        val fresh = setupProgress(SetupInput(false, emptyList(), false, false, false))
        assertEquals("The first actionable step is Android access", SetupStep.ACCESS, fresh.current)
        assertFalse(SetupStep.REQUIREMENTS in setupChecks)
        assertTrue(fresh.done.isEmpty())
        assertFalse(fresh.complete)
    }

    @Test fun `each real change completes its own step in order`() {
        val access = setupProgress(SetupInput(true, emptyList(), false, false, false))
        assertEquals(setOf(SetupStep.ACCESS), access.done)
        assertEquals(SetupStep.APPS, access.current)
        // An app without "Mostrar en las G2" or at L0 does not count.
        for (policy in listOf(AppContentPolicy(ContentLevel.TITLE_AND_TEXT, transmit = false), AppContentPolicy(ContentLevel.DISABLED)))
            assertEquals(SetupStep.APPS, setupProgress(SetupInput(true, listOf(policy), false, false, false)).current)
        assertEquals(SetupStep.PAIR, setupProgress(SetupInput(true, listOf(shown), false, false, false)).current)
        assertEquals(SetupStep.CONNECT, setupProgress(SetupInput(true, listOf(shown), true, false, false)).current)
        assertEquals(SetupStep.FIRST_NOTICE, setupProgress(SetupInput(true, listOf(shown), true, true, false)).current)
        assertTrue(setupProgress(SetupInput(true, listOf(shown), true, true, true)).complete)
    }

    @Test fun `revoking Android access brings the guide back to that step`() {
        val revoked = setupProgress(SetupInput(false, listOf(shown), true, false, false))
        assertEquals(SetupStep.ACCESS, revoked.current)
        assertFalse(revoked.complete)
    }

    @Test fun `troubleshooting covers every offline state of the phase`() {
        // 19E.2: titles and answers are resources (their Spanish is checked against 0.9.3 by AppStringsTest).
        val titles = troubleshooting.map { it.first }
        for (topic in listOf(R.string.trouble_even_closed, R.string.trouble_no_plugin, R.string.trouble_glasses_off,
            R.string.trouble_access_removed, R.string.trouble_port, R.string.trouble_pairing_invalid, R.string.trouble_restart))
            assertTrue("$topic", topic in titles)
        assertEquals(troubleshooting.size, troubleshooting.map { it.second }.toSet().size)
    }
}
