// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative.advanced

import java.util.concurrent.Executors

/** At most eight identities and pending closures; one worker, no executor backlog. */
internal class ExtractionQueue<T>(private val deliver: (Ticket, T) -> Unit) : AutoCloseable {
    internal data class Ticket(val key: String, val revision: Long)
    private val executor = Executors.newSingleThreadExecutor { r -> Thread(r, "EI-extraction").apply { isDaemon = true } }
    private val revisions = linkedMapOf<String, Long>()
    private val posted = mutableMapOf<String, Long>()
    private val sources = mutableMapOf<String, String>()
    private val pending = linkedMapOf<Ticket, () -> T>()
    private var sequence = 0L
    private var closed = false
    private var draining = false
    private var inFlight: Ticket? = null
    @Synchronized fun current(ticket: Ticket) = !closed && revisions[ticket.key] == ticket.revision
    @Synchronized fun watermark() = sequence
    fun submit(key: String, removed: Boolean, before: Long? = null, postedAt: Long = 0, source: String? = null, work: () -> T): Ticket? {
        val ticket: Ticket
        synchronized(this) {
            if (closed || key.length !in 1..1024) return null
            val revision = revisions[key]
            if (before != null && (revision ?: 0) > before) return null
            if (before != null && sequence - before >= 8) return null // Snapshot cannot resurrect an evicted tombstone.
            if (postedAt > 0 && postedAt < (posted[key] ?: 0)) return null
            if (before != null && revision != null && postedAt <= (posted[key] ?: 0)) {
                // A snapshot of the same publication must not invalidate extraction already in progress.
                val existing = Ticket(key, revision)
                if (existing == inFlight || existing in pending) return null
            }
            if (key !in revisions && revisions.size == 8) {
                val evicted = revisions.keys.first(); revisions.remove(evicted); posted.remove(evicted); sources.remove(evicted)
                pending.keys.removeAll { it.key == evicted }
            }
            ticket = Ticket(key, ++sequence); revisions[key] = ticket.revision
            if (source != null) sources[key] = source
            posted[key] = maxOf(posted[key] ?: 0, postedAt)
            pending.keys.removeAll { it.key == key }
            if (!removed) {
                pending[ticket] = work
                if (!draining) { draining = true; executor.execute(::drain) }
            }
        }
        // Tombstones invalidate in-flight inflation immediately; no waiting for a worker deadline.
        if (removed) deliver(ticket, work())
        return ticket
    }
    private fun drain() {
        while (true) {
            // Burst coalescing plus a global four-jobs/second ceiling. Idle queues do no work.
            try { Thread.sleep(250) } catch (_: InterruptedException) { return }
            val job = synchronized(this) {
                if (closed || pending.isEmpty()) { draining = false; return }
                val entry = pending.entries.first(); pending.remove(entry.key); inFlight = entry.key; entry.key to entry.value
            }
            try {
                val value = try { job.second() } catch (_: RuntimeException) { continue }
                // The consumer rechecks current() while holding its own session monitor.
                if (current(job.first)) deliver(job.first, value)
            } finally {
                synchronized(this) { inFlight = null }
            }
        }
    }
    @Synchronized fun discardSource(source: String) {
        val invalidated = sources.filterValues { it == source }.keys
        revisions.keys.removeAll(invalidated); posted.keys.removeAll(invalidated)
        pending.keys.removeAll { it.key in invalidated }; sources.keys.removeAll(invalidated)
    }
    @Synchronized override fun close() { closed = true; revisions.clear(); posted.clear(); sources.clear(); pending.clear(); executor.shutdownNow() }
}
