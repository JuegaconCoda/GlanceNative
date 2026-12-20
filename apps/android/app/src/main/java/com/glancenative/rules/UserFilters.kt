// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative.rules

import android.content.Context
import android.util.AtomicFile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.io.FileNotFoundException
import java.util.concurrent.Executors

internal data class FilterSnapshot(
    val library: FilterLibrary = FilterLibrary.EMPTY,
    val stats: Map<String, RuleStats> = emptyMap(),
    val loaded: Boolean = false,
    /** The rules file exists but could not be read: nothing is overwritten and rules stay off until fixed. */
    val error: Boolean = false,
)

/**
 * 19B.1B: process-wide user rules and custom filters, per install (app-private noBackupFilesDir, so two installs
 * never share them). Built-in filters live in code; this store holds only what the user created.
 *
 * Lock order: the session monitor may call [record] (this monitor, then nothing else). [save] notifies [onChange]
 * after releasing this monitor, so DurableRuntime → session → UserFilters is the only nesting.
 */
internal object UserFilters {
    private const val RULES_FILE = "filter-rules.txt"
    private const val STATS_FILE = "filter-rule-stats.txt"
    private const val MAX_FILE = 65_536
    private const val STATS_WRITE_MS = 60_000L

    private val state = MutableStateFlow(FilterSnapshot())
    val snapshot: StateFlow<FilterSnapshot> get() = state
    /** Read lock-free by the classifier. */
    @Volatile var library: FilterLibrary = FilterLibrary.EMPTY; private set
    @Volatile var onChange: (() -> Unit)? = null

    /** Only the app-private directory is kept (no Context): each install has its own. */
    private var dir: File? = null
    private val writer = Executors.newSingleThreadExecutor { Thread(it, "glancenative-filter-stats").apply { isDaemon = true } }
    private var statsDirty = false
    private var statsWrittenAt = 0L

    private fun file(base: File, name: String) = AtomicFile(File(base, name))

    @Synchronized fun load(context: Context) {
        if (state.value.loaded) return
        val base = context.applicationContext.noBackupFilesDir
        dir = base
        val rules = try { read(file(base, RULES_FILE))?.let(FilterCodec::decode) ?: FilterLibrary.EMPTY }
            catch (_: Exception) { null }
        if (rules == null) { state.value = FilterSnapshot(loaded = true, error = true); return }
        val checked = runCatching { rules.validate(); rules }.getOrNull()
        if (checked == null) { state.value = FilterSnapshot(loaded = true, error = true); return }
        val stats = runCatching { read(file(base, STATS_FILE))?.let(FilterCodec::decodeStats) }.getOrNull().orEmpty()
        library = checked
        state.value = FilterSnapshot(checked, RuleReview.retain(checked, stats), loaded = true)
    }

    private fun read(target: AtomicFile): String? {
        val bytes = try { target.openRead().use { input ->
            val buffer = ByteArray(MAX_FILE + 1)
            var used = 0
            while (used < buffer.size) {
                val count = input.read(buffer, used, buffer.size - used)
                if (count < 0) break
                used += count
            }
            buffer.copyOf(used)
        } }
            catch (_: FileNotFoundException) { if (target.baseFile.exists()) error("filters-read") else return null }
        require(bytes.size <= MAX_FILE)
        return bytes.toString(Charsets.UTF_8)
    }

    private fun write(target: AtomicFile, text: String) {
        val bytes = text.toByteArray(Charsets.UTF_8)
        require(bytes.size <= MAX_FILE)
        val out = target.startWrite()
        try { out.write(bytes); target.finishWrite(out) } catch (error: Exception) { target.failWrite(out); throw error }
    }

    /** Saves immediately (rules are active at once) and resets the statistics of rules whose version changed. */
    fun save(next: FilterLibrary): Boolean {
        val saved = synchronized(this) {
            val base = dir ?: return false
            if (!state.value.loaded || state.value.error) return false
            next.validate()
            write(file(base, RULES_FILE), FilterCodec.encode(next))
            val stats = RuleReview.retain(next, state.value.stats)
            write(file(base, STATS_FILE), FilterCodec.encodeStats(stats.values))
            library = next
            state.value = state.value.copy(library = next, stats = stats)
            true
        }
        if (saved) onChange?.invoke()
        return saved
    }

    /** Called from the classifier: ids and counters only. Disk writes are batched off the notification path. */
    @Synchronized fun record(match: RuleMatch) {
        val now = System.currentTimeMillis()
        val current = state.value
        if (!current.loaded || current.library.rules.none { it.id == match.ruleId && it.version == match.ruleVersion }) return
        val next = RuleReview.record(current.stats[match.ruleId], match, now / 86_400_000L)
        state.value = current.copy(stats = current.stats + (match.ruleId to next))
        statsDirty = true
        if (now - statsWrittenAt >= STATS_WRITE_MS || next.matches == RuleReview.MIN_MATCHES) flushLater(now)
    }

    @Synchronized fun answer(ruleId: String, change: (RuleStats) -> RuleStats) {
        val current = state.value
        val rule = current.library.rules.find { it.id == ruleId } ?: return
        val base = current.stats[ruleId]?.takeIf { it.version == rule.version } ?: RuleStats(ruleId, rule.version)
        state.value = current.copy(stats = current.stats + (ruleId to change(base)))
        statsDirty = true
        flushLater(System.currentTimeMillis())
    }

    private fun flushLater(now: Long) {
        statsWrittenAt = now
        writer.execute {
            // Encode under the monitor, write outside it: the classifier never waits for the disk. The single writer
            // thread keeps the writes ordered; a later flush always carries the newer counters.
            val pending = synchronized(this) {
                if (!statsDirty) return@execute
                val base = dir ?: return@execute
                statsDirty = false
                file(base, STATS_FILE) to FilterCodec.encodeStats(state.value.stats.values)
            }
            runCatching { synchronized(writer) { write(pending.first, pending.second) } }
        }
    }
}
