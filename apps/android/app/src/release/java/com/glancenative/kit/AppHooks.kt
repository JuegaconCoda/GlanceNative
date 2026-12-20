// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative.kit

import android.content.Context
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.compose.foundation.lazy.LazyListScope
import com.glancenative.durable.SnapshotTrace

/** Release has only the habitual channel. */
@Suppress("UNUSED_PARAMETER")
internal object AppHooks {
    const val available = false
    val policyMonitor: Any = this
    fun clearForPolicyChange() = Unit
    fun canRestorePolicies() = true
    fun isIdle() = true
    fun stopModes() = Unit
    fun stopPublishers(context: Context?) = Unit
    fun event(sbn: StatusBarNotification, removed: Boolean, rankings: NotificationListenerService.RankingMap) = Unit
    fun disconnected() = Unit
    fun stopNavigationTrace() = Unit
    fun invalidateNavigationSnapshot() = Unit
    fun navigationTraceSink(): ((SnapshotTrace) -> Unit)? = null
}

@Suppress("UNUSED_PARAMETER")
internal fun LazyListScope.appContextDiagnostics(granted: Boolean) = Unit

@Suppress("UNUSED_PARAMETER")
internal fun LazyListScope.appExtendedDiagnostics(granted: Boolean) = Unit
