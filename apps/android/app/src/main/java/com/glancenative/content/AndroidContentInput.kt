// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative.content

import android.app.Notification
import android.os.Build
import com.glancenative.notifications.technicalCategory

/** Constructed only after package/level admission. No Bundle enumeration or action execution. */
internal class AndroidContentInput(private val notification: Notification, private val importance: () -> Int? = { null }) : ContentInput {
    private fun key(field: ContentField) = when (field) {
        ContentField.TITLE -> Notification.EXTRA_TITLE
        ContentField.TEXT -> Notification.EXTRA_TEXT
        ContentField.BIG_TEXT -> Notification.EXTRA_BIG_TEXT
        ContentField.TEXT_LINES -> Notification.EXTRA_TEXT_LINES
        ContentField.SUB_TEXT -> Notification.EXTRA_SUB_TEXT
        ContentField.SUMMARY -> Notification.EXTRA_SUMMARY_TEXT
        ContentField.BIG_TITLE -> Notification.EXTRA_TITLE_BIG
        ContentField.INFO -> Notification.EXTRA_INFO_TEXT
    }
    override fun contains(field: ContentField) = notification.extras?.containsKey(key(field)) == true
    @Suppress("DEPRECATION")
    override fun read(field: ContentField): Any? = notification.extras?.get(key(field))
    @Suppress("DEPRECATION")
    private fun boolean(key: String): Boolean? = try {
        if (notification.extras?.containsKey(key) == true) notification.extras.get(key) as? Boolean else null
    } catch (_: RuntimeException) { null }
    override fun times() = ContentTimes(
        boolean(Notification.EXTRA_SHOW_CHRONOMETER), boolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN),
        notification.`when`.takeIf { it > 0 }, notification.timeoutAfter.coerceAtLeast(0), notification.flags,
    )
    override fun category() = when (val category = technicalCategory(notification.category)) {
        "sin categoría" -> "none"
        "otra" -> "other"
        else -> category
    }
    override fun channel() = notification.channelId
    override fun metadata(): ContentMetadata {
        val actions = notification.actions.orEmpty()
        return ContentMetadata(importance()?.takeIf { it in 0..5 },
            notification.flags and Notification.FLAG_ONGOING_EVENT != 0,
            actions.take(8).mapIndexed { index, action -> ActionMetadata(index,
                if (Build.VERSION.SDK_INT >= 28) action.semanticAction.takeIf { it in 0..13 } else null) }, actions.size > 8)
    }
}
