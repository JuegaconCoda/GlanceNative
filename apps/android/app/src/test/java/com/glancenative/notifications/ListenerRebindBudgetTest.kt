// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative.notifications

import org.junit.Assert.*
import org.junit.Test

class ListenerRebindBudgetTest {
    @Test fun `no grant means no rebind and each disconnection has three attempts`() {
        val budget = ListenerRebindBudget { 0 }
        assertNull(budget.nextDelay(false))
        assertEquals(listOf(1_000L, 4_000L, 15_000L, null), List(4) { budget.nextDelay(true) })
    }
    @Test fun `repeated reconnect disconnect cannot request endlessly`() {
        val budget = ListenerRebindBudget { 0 }
        repeat(6) { assertEquals(1_000L, budget.nextDelay(true)); budget.connected() }
        assertNull(budget.nextDelay(true))
    }
    @Test fun `window may recover later but backwards time never issues a request`() {
        var now = 10L
        val budget = ListenerRebindBudget { now }
        repeat(6) { budget.nextDelay(true); budget.connected() }
        now += 600_000
        assertEquals(1_000L, budget.nextDelay(true))
        budget.connected(); now--
        assertNull(budget.nextDelay(true))
    }
}
