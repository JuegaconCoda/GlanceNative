// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative.notifications

import android.app.Notification
import android.app.NotificationManager
import android.content.ComponentName
import android.os.Build
import android.os.SystemClock
import androidx.core.app.NotificationManagerCompat
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.glancenative.kit.NotificationSyncHooks
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job

class IntelligenceNotificationListener : NotificationListenerService() {
    private val store get() = NotificationSession.store
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val rebindBudget = ListenerRebindBudget(SystemClock::elapsedRealtime)
    private var rebind: Job? = null
    private fun accessGranted(): Boolean = try {
        if (Build.VERSION.SDK_INT >= 27) getSystemService(NotificationManager::class.java)
            .isNotificationListenerAccessGranted(ComponentName(this, IntelligenceNotificationListener::class.java))
        else NotificationManagerCompat.getEnabledListenerPackages(this).contains(packageName)
    } catch (_: RuntimeException) { false }

    override fun onCreate() {
        super.onCreate()
        scope.launch {
            while (isActive) {
                delay(5_000)
                store.prune()
            }
        }
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        rebind?.cancel(); rebind = null; rebindBudget.connected()
        store.setConnected(true)
        NotificationSyncHooks.connected(this)
        // The habitual channel recovers active notices only under its authorized source policy.
    }

    override fun onListenerDisconnected() {
        NotificationSyncHooks.disconnected(system = true)
        store.setConnected(false)
        super.onListenerDisconnected()
        rebind?.cancel()
        rebind = scope.launch {
            while (isActive) {
                val wait = rebindBudget.nextDelay(accessGranted()) ?: break
                delay(wait)
                if (!isActive || !accessGranted() || store.state.value.connected) break
                // The only listener operation documented as safe after disconnection.
                try { requestRebind(ComponentName(this@IntelligenceNotificationListener, IntelligenceNotificationListener::class.java)) }
                catch (_: RuntimeException) { break }
            }
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification, rankingMap: RankingMap) {
        record(EventKind.POSTED, sbn, rankingMap)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification, rankingMap: RankingMap, reason: Int) {
        record(EventKind.REMOVED, sbn, rankingMap)
    }

    private fun record(kind: EventKind, sbn: StatusBarNotification, rankings: RankingMap) {
        NotificationSyncHooks.event(sbn, kind == EventKind.REMOVED, rankings)
        val state = store.state.value
        if (!state.recording || sbn.packageName == packageName) return
        if (state.filter.allowedPackages.isNotEmpty() && sbn.packageName !in state.filter.allowedPackages) return
        val ranking = Ranking()
        // The key is used transiently for the platform ranking lookup and is never retained.
        val importance = if (rankings.getRanking(sbn.key, ranking)) ranking.importance else null
        val ongoing = sbn.notification.flags and Notification.FLAG_ONGOING_EVENT != 0
        // Read exactly one standard Boolean. A malformed Bundle must not crash the listener.
        @Suppress("DEPRECATION")
        val chronometer = try {
            val extras = sbn.notification.extras
            if (extras?.containsKey(Notification.EXTRA_SHOW_CHRONOMETER) == true) extras.get(Notification.EXTRA_SHOW_CHRONOMETER) as? Boolean else null
        } catch (_: RuntimeException) {
            null
        }
        store.receive(kind, NotificationMetadata(
            packageName = sbn.packageName,
            importance = importance,
            ongoing = ongoing,
            notificationId = sbn.id,
            category = technicalCategory(sbn.notification.category),
            postedAt = sbn.postTime,
            standardChronometer = chronometer,
        ))
        // The metadata store never reads content. The habitual channel applies its own source and field policies.
    }

    override fun onDestroy() {
        NotificationSyncHooks.disconnected(system = true)
        scope.cancel()
        store.setConnected(false)
        super.onDestroy()
    }
}
