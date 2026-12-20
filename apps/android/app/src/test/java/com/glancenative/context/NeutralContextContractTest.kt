// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative.context

import org.junit.Assert.*
import org.junit.Test

/**
 * 19D.1.3, case M. INSTRUCTION_STALE was an internal reason (never serialized: ContextHud.json carries no reason) without a
 * producer since 19D.1.2, so it is retired. What crosses the wire is the neutral context (state null, no fields), still produced
 * for CONTEXT_CONTINUITY and still drawn by every plugin ("Esperando indicación", context-hud.test.ts), so app 0.9.0/0.9.1/0.9.2
 * and plugins 0.1.16/0.1.17 and later keep working together.
 */
class NeutralContextContractTest {
    private fun neutral(category: ContextCategory, reason: ContextReason) =
        ContextFinding(category, null, ContextConfidence.MEDIUM, reason, emptySet())

    @Test fun `the retired reason is gone and the neutral layout keeps its templates`() {
        assertTrue(ContextReason.entries.none { it.name == "INSTRUCTION_STALE" })
        assertEquals(HudTemplate.NAVIGATION, neutral(ContextCategory.NAVIGATION, ContextReason.CONTEXT_CONTINUITY).hudTemplate())
        assertEquals(HudTemplate.TRANSIT, neutral(ContextCategory.PUBLIC_TRANSPORT, ContextReason.CONTEXT_CONTINUITY).hudTemplate())
        assertEquals(HudTemplate.WORKOUT, neutral(ContextCategory.WORKOUT, ContextReason.CONTEXT_CONTINUITY).hudTemplate())
        // Any other reason without fields stays on the plain card, as before.
        assertNull(neutral(ContextCategory.NAVIGATION, ContextReason.NO_EVIDENCE).hudTemplate())
    }
}
