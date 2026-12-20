// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative.notifications

/** Rebinding restores the listener only; it never restores consent or message state. */
internal class ListenerRebindBudget(private val elapsedMs: () -> Long) {
    private var window = elapsedMs()
    private var previous = window
    private var total = 0
    private var attempt = 0
    fun connected() { attempt = 0 }
    fun nextDelay(accessGranted: Boolean): Long? {
        if (!accessGranted) return null
        val now = elapsedMs()
        if (now < previous) return null
        previous = now
        if (now - window >= 600_000) { window = now; total = 0 }
        if (attempt >= 3 || total >= 6) return null
        total++
        return longArrayOf(1_000, 4_000, 15_000)[attempt++]
    }
}
