// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative.durable

import com.glancenative.R
import com.glancenative.content.AppContentPolicy
import com.glancenative.content.ContentLevel
import androidx.annotation.StringRes

/** UI guidance only: no permission changes, channel activation or notification access. */
internal data class DailyReadinessInput(
    val storageError: Boolean,
    val accessGranted: Boolean,
    val listenerConnected: Boolean,
    val policies: Collection<AppContentPolicy>,
    val paired: Boolean,
    val observeWanted: Boolean,
    val transmitWanted: Boolean,
    val channelActive: Boolean,
    val listening: Boolean,
    val signedResponses: Int = 0,
)

internal enum class DailyReadinessStep(@StringRes val title: Int, @StringRes val action: Int) {
    STORAGE_ERROR(R.string.ready_storage_title, R.string.ready_storage_action),
    ANDROID_ACCESS(R.string.ready_access_title, R.string.ready_access_action),
    LISTENER(R.string.ready_listener_title, R.string.ready_listener_action),
    SOURCE(R.string.ready_source_title, R.string.ready_source_action),
    SOURCE_TRANSMISSION(R.string.ready_send_title, R.string.ready_send_action),
    PAIR(R.string.ready_pair_title, R.string.ready_pair_action),
    LOCAL_CONSENT(R.string.ready_consent_title, R.string.ready_consent_action),
    TRANSMISSION_CONSENT(R.string.ready_send_consent_title, R.string.ready_send_consent_action),
    CHANNEL(R.string.ready_channel_title, R.string.ready_channel_action),
    READY(R.string.ready_title, R.string.ready_action),
}

internal data class DailyReadiness(val step: DailyReadinessStep, @StringRes val responseHistory: Int?)

internal fun dailyReadiness(input: DailyReadinessInput): DailyReadiness {
    val enabled = input.policies.filter { it.level != ContentLevel.DISABLED }
    val step = when {
        input.storageError -> DailyReadinessStep.STORAGE_ERROR
        !input.accessGranted -> DailyReadinessStep.ANDROID_ACCESS
        !input.listenerConnected -> DailyReadinessStep.LISTENER
        enabled.isEmpty() -> DailyReadinessStep.SOURCE
        enabled.none { it.transmit } -> DailyReadinessStep.SOURCE_TRANSMISSION
        !input.paired -> DailyReadinessStep.PAIR
        !input.observeWanted -> DailyReadinessStep.LOCAL_CONSENT
        !input.transmitWanted -> DailyReadinessStep.TRANSMISSION_CONSENT
        !input.channelActive || !input.listening -> DailyReadinessStep.CHANNEL
        else -> DailyReadinessStep.READY
    }
    val history = if (input.signedResponses > 0)
        R.string.ready_history
    else null
    return DailyReadiness(step, history)
}
