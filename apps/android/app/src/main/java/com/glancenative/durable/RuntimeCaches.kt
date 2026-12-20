// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative.durable

/**
 * Bounded application-label cache used by [DurableRuntime] while it projects a snapshot (phase 18.5B-6).
 *
 * Extracted without behaviour change from `DurableRuntime.appLabel`: resolved names live 60 s, unresolved ones 3 s,
 * a locale change empties the cache, and at [capacity] the oldest inserted key is evicted before a new one is added.
 * A clock that moves backwards counts as expired. Refreshing an existing key keeps its insertion position.
 *
 * Deliberately not thread-safe and holds no monitor: its only caller runs under the `DurableRuntime` monitor (M2),
 * so extracting it adds no lock and no acquisition-order edge (PolicySynchronizationContractTest covers that order).
 */
internal class AppLabelCache<K>(private val now: () -> Long, private val capacity: Int = 32) {
    private data class Entry(val name: String?, val at: Long)
    private val entries = linkedMapOf<K, Entry>()
    private var locales = ""

    fun label(key: K, currentLocales: String, resolve: () -> String?): String? {
        val now = now()
        if (currentLocales != locales) {
            entries.clear()
            locales = currentLocales
        }
        entries[key]?.let { entry ->
            val ttl = if (entry.name == null) UNRESOLVED_TTL_MS else RESOLVED_TTL_MS
            if (now - entry.at in 0L until ttl) return entry.name
        }
        if (key !in entries && entries.size >= capacity) entries.remove(entries.keys.first())
        return resolve().also { entries[key] = Entry(it, now) }
    }

    internal companion object {
        const val RESOLVED_TTL_MS = 60_000L
        const val UNRESOLVED_TTL_MS = 3_000L
    }
}

/**
 * A single value read on demand and reused for [ttlMs] (phase 18.5B-6). Extracted without behaviour change from
 * `DurableRuntime.readPhoneBattery`: a `null` reading is cached too, a backwards clock counts as expired, and
 * [clear] forces the next [get] to read again.
 *
 * Holds no monitor, like [AppLabelCache]: every call happens under the `DurableRuntime` monitor (M2).
 */
internal class ExpiringReading<T : Any>(private val ttlMs: Long, private val now: () -> Long) {
    private var at: Long? = null
    private var value: T? = null

    fun get(read: () -> T?): T? {
        val now = now()
        if (at?.let { now - it in 0L until ttlMs } != true) {
            value = read()
            at = now
        }
        return value
    }

    fun clear() {
        at = null
        value = null
    }
}
