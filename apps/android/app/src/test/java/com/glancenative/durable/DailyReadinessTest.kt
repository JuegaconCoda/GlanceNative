// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative.durable

import com.glancenative.content.AppContentPolicy
import com.glancenative.content.ContentLevel
import org.junit.Assert.*
import org.junit.Test

class DailyReadinessTest {
    private val ready = DailyReadinessInput(
        storageError = false, accessGranted = true, listenerConnected = true,
        policies = listOf(AppContentPolicy(ContentLevel.TITLE_AND_TEXT, true)),
        paired = true, observeWanted = true, transmitWanted = true,
        channelActive = true, listening = true,
    )

    @Test fun `every missing prerequisite blocks readiness even with a listening channel`() {
        val cases = listOf(
            ready.copy(storageError = true) to DailyReadinessStep.STORAGE_ERROR,
            ready.copy(accessGranted = false) to DailyReadinessStep.ANDROID_ACCESS,
            ready.copy(listenerConnected = false) to DailyReadinessStep.LISTENER,
            ready.copy(policies = emptyList()) to DailyReadinessStep.SOURCE,
            ready.copy(policies = listOf(AppContentPolicy(ContentLevel.TITLE_AND_TEXT, false))) to DailyReadinessStep.SOURCE_TRANSMISSION,
            ready.copy(paired = false) to DailyReadinessStep.PAIR,
            ready.copy(observeWanted = false) to DailyReadinessStep.LOCAL_CONSENT,
            ready.copy(transmitWanted = false) to DailyReadinessStep.TRANSMISSION_CONSENT,
        )
        cases.forEach { (input, expected) -> assertEquals(expected, dailyReadiness(input).step) }
    }

    @Test fun `guidance shows the first missing step rather than later activation details`() {
        var input = ready.copy(storageError = true, accessGranted = false, listenerConnected = false,
            policies = emptyList(), paired = false, observeWanted = false, transmitWanted = false,
            channelActive = false, listening = false)
        assertEquals(DailyReadinessStep.STORAGE_ERROR, dailyReadiness(input).step)
        input = input.copy(storageError = false)
        assertEquals(DailyReadinessStep.ANDROID_ACCESS, dailyReadiness(input).step)
        input = input.copy(accessGranted = true)
        assertEquals(DailyReadinessStep.LISTENER, dailyReadiness(input).step)
        input = input.copy(listenerConnected = true)
        assertEquals(DailyReadinessStep.SOURCE, dailyReadiness(input).step)
        input = input.copy(policies = listOf(AppContentPolicy(ContentLevel.TITLE_ONLY, false)))
        assertEquals(DailyReadinessStep.SOURCE_TRANSMISSION, dailyReadiness(input).step)
        input = input.copy(policies = listOf(AppContentPolicy(ContentLevel.TITLE_ONLY, true)))
        assertEquals(DailyReadinessStep.PAIR, dailyReadiness(input).step)
        input = input.copy(paired = true)
        assertEquals(DailyReadinessStep.LOCAL_CONSENT, dailyReadiness(input).step)
        input = input.copy(observeWanted = true)
        assertEquals(DailyReadinessStep.TRANSMISSION_CONSENT, dailyReadiness(input).step)
        input = input.copy(transmitWanted = true)
        assertEquals(DailyReadinessStep.CHANNEL, dailyReadiness(input).step)
    }

    @Test fun `send permission on a disabled source cannot authorize a different enabled source`() {
        val disabled = AppContentPolicy(ContentLevel.DISABLED, true)
        assertEquals(DailyReadinessStep.SOURCE, dailyReadiness(ready.copy(policies = listOf(disabled))).step)
        val localOnly = AppContentPolicy(ContentLevel.TITLE_AND_TEXT, false)
        assertEquals(DailyReadinessStep.SOURCE_TRANSMISSION, dailyReadiness(ready.copy(policies = listOf(disabled, localOnly))).step)
    }

    @Test fun `saved local and transmission consents remain separate from source send permission`() {
        assertEquals(DailyReadinessStep.LOCAL_CONSENT, dailyReadiness(ready.copy(observeWanted = false, transmitWanted = true)).step)
        assertEquals(DailyReadinessStep.TRANSMISSION_CONSENT, dailyReadiness(ready.copy(observeWanted = true, transmitWanted = false)).step)
        assertEquals(DailyReadinessStep.READY, dailyReadiness(ready).step)
    }

    @Test fun `both an active channel and its current listening state are required`() {
        for ((active, listening) in listOf(false to false, false to true, true to false)) {
            assertEquals(DailyReadinessStep.CHANNEL, dailyReadiness(ready.copy(channelActive = active, listening = listening)).step)
        }
        assertEquals(DailyReadinessStep.READY, dailyReadiness(ready).step)
    }

    @Test fun `notice only transmission is sufficient without requiring title or text access`() {
        val input = ready.copy(policies = listOf(AppContentPolicy(ContentLevel.NOTICE_ONLY, true)))
        assertEquals(DailyReadinessStep.READY, dailyReadiness(input).step)
    }

    @Test fun `historical signed responses never bypass a missing prerequisite or claim a live connection`() {
        val stopped = ready.copy(channelActive = false, listening = false, signedResponses = 12)
        val history = dailyReadiness(stopped)
        assertEquals(DailyReadinessStep.CHANNEL, history.step)
        assertNotNull(history.responseHistory)
        assertTrue(com.glancenative.TestStrings.es(history.responseHistory!!).contains("no confirma la conexión actual"))
        assertNull(dailyReadiness(ready).responseHistory)
        assertEquals(DailyReadinessStep.ANDROID_ACCESS, dailyReadiness(stopped.copy(accessGranted = false)).step)
        assertEquals("Listo para Even App", com.glancenative.TestStrings.es(dailyReadiness(ready.copy(signedResponses = 12)).step.title))
    }
}
