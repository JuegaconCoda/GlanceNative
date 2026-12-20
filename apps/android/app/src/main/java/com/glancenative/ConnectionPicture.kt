// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative

internal enum class ConnectionPicture { CLOSED, OPENING, OPEN }

/** Animate only a signed reception after an observed loss or an explicit new activation. */
internal class ConnectionPictureTransition {
    private var connected: Boolean? = null
    private var picture = ConnectionPicture.CLOSED

    fun observe(receiving: Boolean, manualActivation: Boolean): ConnectionPicture {
        picture = when {
            !receiving -> ConnectionPicture.CLOSED
            connected == true -> picture
            connected == false && (manualActivation || hasReceived) -> ConnectionPicture.OPENING
            else -> ConnectionPicture.OPEN
        }
        connected = receiving
        hasReceived = hasReceived || receiving
        return picture
    }

    private var hasReceived = false
}
