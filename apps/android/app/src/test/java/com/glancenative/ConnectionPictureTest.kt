// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative

import org.junit.Assert.assertEquals
import org.junit.Test

class ConnectionPictureTest {
    @Test fun alreadyConnectedAndRecreatedAreStatic() {
        repeat(2) { assertEquals(ConnectionPicture.OPEN, ConnectionPictureTransition().observe(true, true)) }
    }

    @Test fun restorationWaitsWithoutPlayingOpening() {
        val visual = ConnectionPictureTransition()
        assertEquals(ConnectionPicture.CLOSED, visual.observe(false, false))
        assertEquals(ConnectionPicture.OPEN, visual.observe(true, false))
    }

    @Test fun openingStartsOnlyOnSignedReception() {
        val visual = ConnectionPictureTransition()
        assertEquals(ConnectionPicture.CLOSED, visual.observe(false, true))
        assertEquals(ConnectionPicture.CLOSED, visual.observe(false, true))
        assertEquals(ConnectionPicture.OPENING, visual.observe(true, true))
        assertEquals(ConnectionPicture.OPENING, visual.observe(true, true))
    }

    @Test fun lossClosesImmediatelyAndRecoveryCanPlayAgain() {
        val visual = ConnectionPictureTransition()
        assertEquals(ConnectionPicture.OPEN, visual.observe(true, false))
        assertEquals(ConnectionPicture.CLOSED, visual.observe(false, false))
        assertEquals(ConnectionPicture.OPENING, visual.observe(true, false))
        assertEquals(ConnectionPicture.CLOSED, visual.observe(false, false))
    }
}
