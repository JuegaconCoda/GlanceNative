// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative.durable

import com.glancenative.content.AppContentPolicy
import com.glancenative.content.ContentLevel
import com.glancenative.content.MainDisplayMode
import com.glancenative.content.NoticePriority
import com.glancenative.content.validContentPackage
import com.glancenative.context.ContextFilter

/** Configuration and pairing only. Notification objects/content have no serialization path. */
internal data class DurableState(
    val pair: DurablePair? = null, val origin: String? = null,
    val policies: Map<String, AppContentPolicy> = emptyMap(),
    val observe: Boolean = false, val transmit: Boolean = false,
    val allowLocalPortChanges: Boolean = false,
    val mainMode: MainDisplayMode = MainDisplayMode.AUTOMATIC,
    val showPhoneBattery: Boolean = false,
    /**
     * 19B.1B: true once the user turned "Reconectar si Even App cambia de puerto" on or off. Without that choice the
     * option follows the default, on whenever the pairing supports it ([withPortDefault]). Stored only in EI-DURABLE-7.
     */
    val portChoiceExplicit: Boolean = false,
) {
    init {
        require(policies.size <= 8 && policies.keys.all(::validContentPackage))
        require(policies.values.all { !it.transmit || it.level != ContentLevel.DISABLED })
        require(policies.values.all { !it.advanced || it.level == ContentLevel.ALL_STANDARD_CONTENT })
        require(origin == null || pair != null && DurableProof.validOrigin(origin))
        require(!allowLocalPortChanges || canChooseLocalPortChanges)
        require(!transmit || observe && pair != null)
        require(!observe || transmit || policies.values.any { it.level != ContentLevel.DISABLED })
    }
    val canChooseLocalPortChanges: Boolean
        get() = pair != null && (origin == null || DurableOriginPolicy.supportsLocalPortChanges(origin))

    fun withFirstOrigin(candidate: String): DurableState {
        check(origin == null)
        return copy(origin = candidate,
            allowLocalPortChanges = (allowLocalPortChanges || !portChoiceExplicit) && DurableOriginPolicy.supportsLocalPortChanges(candidate))
    }

    /** Default on (owner decision, 19B.1B): applied on decode and when a pairing is created, never over an explicit choice. */
    fun withPortDefault(): DurableState = if (portChoiceExplicit) this else copy(allowLocalPortChanges = canChooseLocalPortChanges)

    /** The user's own choice; it persists across restarts and updates. */
    fun withPortChoice(allowed: Boolean): DurableState = copy(allowLocalPortChanges = allowed, portChoiceExplicit = true)
    override fun toString() = "DurableState(configuration withheld)"
}

internal object DurableStateCodec {
    fun encode(state: DurableState): ByteArray = buildString {
        val withPriorities = state.policies.values.any { it.priority != NoticePriority.NORMAL }
        val withFilters = state.policies.values.any { it.contextFilters.isNotEmpty() }
        val explicit = state.portChoiceExplicit
        val withDisplay = explicit || withFilters || state.mainMode != MainDisplayMode.AUTOMATIC || state.showPhoneBattery ||
            state.policies.values.any { it.pinned }
        appendLine(when {
            explicit -> "EI-DURABLE-7"
            withFilters -> "EI-DURABLE-6"
            withDisplay -> "EI-DURABLE-5"
            withPriorities -> "EI-DURABLE-4"
            else -> "EI-DURABLE-3"
        })
        appendLine(state.pair?.pairingCode() ?: "-")
        appendLine(state.origin ?: "-")
        append("${if (state.observe) 1 else 0}:${if (state.transmit) 1 else 0}:${if (state.allowLocalPortChanges) 1 else 0}")
        if (withDisplay) append(":${if (state.mainMode == MainDisplayMode.PINNED_ONLY) 1 else 0}:${if (state.showPhoneBattery) 1 else 0}")
        if (explicit) append(":1")
        appendLine()
        state.policies.toSortedMap().forEach { (pkg, policy) ->
            append("$pkg:${policy.level.ordinal}:${if (policy.transmit) 1 else 0}:${if (policy.advanced) 1 else 0}")
            if (withPriorities || withDisplay) append(":${policy.priority.name}")
            if (withDisplay) append(":${if (policy.pinned) 1 else 0}")
            if (withFilters || explicit) append(":${policy.contextFilters.sorted().joinToString(",") { it.name }.ifEmpty { "-" }}")
            appendLine()
        }
    }.toByteArray(Charsets.UTF_8).also { require(it.size <= 4096) }

    fun decode(bytes: ByteArray): DurableState {
        require(bytes.size <= 4096) { "Invalid durable state" }
        val lines = bytes.toString(Charsets.UTF_8).split('\n')
        require(lines.size in 5..13 && lines.last().isEmpty()) { "Invalid durable state" }
        val version = when (lines[0]) {
            "EI-DURABLE-1" -> 1
            "EI-DURABLE-2" -> 2
            "EI-DURABLE-3" -> 3
            "EI-DURABLE-4" -> 4
            "EI-DURABLE-5" -> 5
            "EI-DURABLE-6" -> 6
            "EI-DURABLE-7" -> 7
            else -> throw IllegalArgumentException("Invalid durable state")
        }
        val flags = lines[3].split(':')
        require(flags.size == when (version) { 1 -> 2; 5, 6 -> 5; 7 -> 6; else -> 3 })
        require(version < 7 || flags[5] == "1")
        require(flags.all { it in setOf("0", "1") })
        val policies = linkedMapOf<String, AppContentPolicy>()
        for (line in lines.drop(4).dropLast(1)) {
            val parts = line.split(':')
            require(parts.size == (if (version >= 3) minOf(version, 6) + 1 else 3) && validContentPackage(parts[0]) && parts[0] !in policies &&
                parts[1] in setOf("0", "1", "2", "3", "4") && parts[2] in setOf("0", "1"))
            val level = ContentLevel.entries[parts[1].toInt()]
            require(level != ContentLevel.DISABLED || parts[2] == "0")
            val advanced = version >= 3 && parts[3].also { require(it in setOf("0", "1")) } == "1"
            require(!advanced || level == ContentLevel.ALL_STANDARD_CONTENT)
            val priority = if (version >= 4) NoticePriority.valueOf(parts[4]) else NoticePriority.NORMAL
            val pinned = version >= 5 && parts[5].also { require(it in setOf("0", "1")) } == "1"
            val filters = if (version >= 6 && parts[6] != "-") {
                val options = parts[6].split(',').map(ContextFilter::valueOf)
                options.toSet().also { require(it.size == options.size) }
            } else emptySet()
            policies[parts[0]] = AppContentPolicy(level, parts[2] == "1", advanced, priority, pinned, filters)
        }
        return DurableState(if (lines[1] == "-") null else DurablePair.parse(lines[1]),
            lines[2].takeUnless { it == "-" }, policies, flags[0] == "1", flags[1] == "1",
            allowLocalPortChanges = version >= 2 && flags[2] == "1",
            mainMode = if (version >= 5 && flags[3] == "1") MainDisplayMode.PINNED_ONLY else MainDisplayMode.AUTOMATIC,
            showPhoneBattery = version >= 5 && flags[4] == "1",
            portChoiceExplicit = version >= 7)
            // Before 7 a stored "0" cannot be told apart from "never chosen" (the old default): it becomes the new default.
            .withPortDefault()
    }
}

internal interface DurableStateStore {
    fun read(): DurableState
    fun write(value: DurableState)
}
