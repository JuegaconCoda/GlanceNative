// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative.context

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.glancenative.R

internal data class ContextFilterUi(@get:StringRes val label: Int, @get:DrawableRes val icon: Int)

internal val ContextFilter.ui: ContextFilterUi
    get() = when (this) {
        ContextFilter.NAVIGATION -> ContextFilterUi(R.string.context_filter_stop, R.drawable.context_stop)
        ContextFilter.FITNESS -> ContextFilterUi(R.string.context_filter_weight, R.drawable.context_weight)
        ContextFilter.PHONE -> ContextFilterUi(R.string.context_filter_call, R.drawable.context_call)
        ContextFilter.MESSAGES -> ContextFilterUi(R.string.context_filter_message, R.drawable.context_message)
        ContextFilter.TIMER -> ContextFilterUi(R.string.context_filter_timer, R.drawable.context_timer)
        ContextFilter.MEDIA -> ContextFilterUi(R.string.context_filter_media, R.drawable.context_media)
        ContextFilter.BANKING -> ContextFilterUi(R.string.context_filter_bank, R.drawable.context_bank)
        ContextFilter.CALENDAR -> ContextFilterUi(R.string.context_filter_calendar, R.drawable.context_calendar)
        ContextFilter.REMINDERS -> ContextFilterUi(R.string.context_filter_tasks, R.drawable.context_tasks)
        ContextFilter.TRANSIT -> ContextFilterUi(R.string.context_filter_bus, R.drawable.context_bus)
        ContextFilter.RIDE -> ContextFilterUi(R.string.context_filter_car, R.drawable.context_car)
        ContextFilter.HOME -> ContextFilterUi(R.string.context_filter_home, R.drawable.context_home)
        ContextFilter.PARCEL -> ContextFilterUi(R.string.context_filter_parcel, R.drawable.context_parcel)
        ContextFilter.WEATHER -> ContextFilterUi(R.string.context_filter_weather, R.drawable.context_weather)
        ContextFilter.DOWNLOAD -> ContextFilterUi(R.string.context_filter_download, R.drawable.context_download)
        ContextFilter.TRANSFER -> ContextFilterUi(R.string.context_filter_transfer, R.drawable.context_transfer)
        ContextFilter.SECURITY -> ContextFilterUi(R.string.context_filter_shield, R.drawable.context_shield)
        ContextFilter.EMAIL -> ContextFilterUi(R.string.context_filter_email, R.drawable.context_email)
        ContextFilter.SPORTS -> ContextFilterUi(R.string.context_filter_sports, R.drawable.context_sports)
        ContextFilter.GENERAL -> ContextFilterUi(R.string.context_filter_notice, R.drawable.context_notice)
    }
