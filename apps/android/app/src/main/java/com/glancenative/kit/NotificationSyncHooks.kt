// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative.kit

import android.content.Context
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.glancenative.durable.DurableRuntime

internal object NotificationSyncHooks {
    fun initialize(context: Context) = DurableRuntime.initialize(context)
    fun connected(context: Context) = DurableRuntime.connected(context)

    fun event(sbn: StatusBarNotification, removed: Boolean, rankings: NotificationListenerService.RankingMap) {
        DurableRuntime.event(sbn, removed, rankings)
        if (AppHooks.available) AppHooks.event(sbn, removed, rankings)
    }

    fun disconnected(system: Boolean = false) {
        DurableRuntime.disconnected(system)
        if (AppHooks.available) AppHooks.disconnected()
    }
}
