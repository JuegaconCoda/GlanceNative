// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative.context

/** Exact package identities from the project's device records. A hint is never a classification. */
internal object ContextCatalog {
    private val packages = mapOf(
        "com.whatsapp" to setOf(ContextFilter.MESSAGES, ContextFilter.PHONE),
        "com.hevy" to setOf(ContextFilter.FITNESS),
        "com.google.android.deskclock" to setOf(ContextFilter.TIMER),
        "com.vicolo.chrono" to setOf(ContextFilter.TIMER),
    )

    fun hints(packageName: String): Set<ContextFilter> = packages[packageName].orEmpty()
}
