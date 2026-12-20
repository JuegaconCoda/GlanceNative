// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative.context

import android.app.Notification
import android.os.Build

/** Only called by the habitual session after L4 admission. Reads no people, actions or message bodies. */
internal object AndroidContextSignals {
    fun read(notification: Notification): ContextSignals {
        val extras = notification.extras ?: return ContextSignals()
        val template = extras.getString(Notification.EXTRA_TEMPLATE)
        val style = when {
            template == Notification.MessagingStyle::class.java.name -> ContextStyle.MESSAGING
            template == Notification.MediaStyle::class.java.name ||
                template == Notification.DecoratedMediaCustomViewStyle::class.java.name -> ContextStyle.MEDIA
            Build.VERSION.SDK_INT >= 31 && template == Notification.CallStyle::class.java.name -> ContextStyle.CALL
            else -> ContextStyle.NONE
        }
        val call = if (style == ContextStyle.CALL && Build.VERSION.SDK_INT >= 34) {
            when (extras.getInt(Notification.EXTRA_CALL_TYPE)) {
                Notification.CallStyle.CALL_TYPE_INCOMING -> ContextCallType.INCOMING
                Notification.CallStyle.CALL_TYPE_ONGOING -> ContextCallType.ONGOING
                else -> ContextCallType.UNKNOWN
            }
        } else ContextCallType.UNKNOWN
        val maximum = extras.getInt(Notification.EXTRA_PROGRESS_MAX)
        val progress = extras.getInt(Notification.EXTRA_PROGRESS, -1)
        return ContextSignals(style, call, maximum > 0 && progress in 0..maximum)
    }
}
