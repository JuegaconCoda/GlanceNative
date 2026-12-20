// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative

import android.content.Context
import android.view.Window
import android.view.WindowManager

internal object ScreenProtection {
    private const val KEY = "secure_window"
    private fun preferences(context: Context) = context.getSharedPreferences("presentation", Context.MODE_PRIVATE)

    fun enabled(context: Context) = preferences(context).getBoolean(KEY, false)

    fun set(window: Window, enabled: Boolean) {
        apply(window, enabled)
        preferences(window.context).edit().putBoolean(KEY, enabled).apply()
    }

    fun apply(window: Window, enabled: Boolean = enabled(window.context)) {
        if (enabled) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }
}
