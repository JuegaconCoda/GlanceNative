// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative.content

import com.glancenative.context.ContextFilter
import com.glancenative.durable.DurableRuntime
import com.glancenative.kit.AppHooks
import kotlinx.coroutines.flow.MutableStateFlow

/** In-memory policies. Presentation and recognition preferences do not change read access. */
internal class ContentPolicies(private val clear: () -> Unit) {
    @Volatile private var values = emptyMap<String, AppContentPolicy>()
    fun snapshot() = values.toMap()
    @Synchronized fun apply(pkg: String, policy: AppContentPolicy) {
        require(validContentPackage(pkg) && (pkg in values || values.size < LocalContentSession.MAX_APPS))
        if (values[pkg] == policy) return
        if (!policy.differsOnlyInPresentation(values[pkg]) && !policy.differsOnlyInRecognition(values[pkg])) clear()
        values = values + (pkg to policy.copy(transmit = policy.transmit && policy.level != ContentLevel.DISABLED,
            advanced = policy.advanced && policy.level == ContentLevel.ALL_STANDARD_CONTENT))
    }
    @Synchronized fun remove(pkg: String) { clear(); values = values - pkg }
    @Synchronized fun restore(configuration: Map<String, AppContentPolicy>) {
        require(values.isEmpty() && configuration.size <= LocalContentSession.MAX_APPS && configuration.keys.all(::validContentPackage))
        values = configuration.toMap()
    }
}

internal object AppPolicies {
    fun snapshot() = policies.snapshot()
    private val policies = ContentPolicies(AppHooks::clearForPolicyChange)
    val state = MutableStateFlow<Map<String, AppContentPolicy>>(emptyMap())
    fun configure(pkg: String, policy: AppContentPolicy) = synchronized(AppHooks.policyMonitor) {
        val before = policies.snapshot()
        require(validContentPackage(pkg) && (pkg in before || before.size < LocalContentSession.MAX_APPS))
        val next = policy.copy(transmit = policy.transmit && policy.level != ContentLevel.DISABLED,
            advanced = policy.advanced && policy.level == ContentLevel.ALL_STANDARD_CONTENT)
        if (before[pkg] == next) return@synchronized
        DurableRuntime.configurationChanged(pkg, before, before + (pkg to next)) {
            policies.apply(pkg, next); state.value = policies.snapshot()
        }
    }
    fun configureAdvanced(pkg: String, enabled: Boolean) = synchronized(AppHooks.policyMonitor) {
        val before = policies.snapshot()
        val prior = before[pkg] ?: return@synchronized
        if (prior.level != ContentLevel.ALL_STANDARD_CONTENT || prior.advanced == enabled) return@synchronized
        configure(pkg, prior.copy(advanced = enabled))
    }
    fun configurePriority(pkg: String, priority: NoticePriority) = synchronized(AppHooks.policyMonitor) {
        val prior = policies.snapshot()[pkg] ?: return@synchronized
        configure(pkg, prior.copy(priority = priority))
    }
    fun configureContextFilters(pkg: String, filters: Set<ContextFilter>) = synchronized(AppHooks.policyMonitor) {
        val prior = policies.snapshot()[pkg]?.takeIf { it.level != ContentLevel.DISABLED } ?: return@synchronized
        configure(pkg, prior.copy(contextFilters = filters))
    }
    fun configurePin(pkg: String, pinned: Boolean) = synchronized(AppHooks.policyMonitor) {
        val prior = policies.snapshot()[pkg] ?: return@synchronized
        configure(pkg, prior.copy(pinned = pinned))
    }
    fun togglePin(pkg: String) = synchronized(AppHooks.policyMonitor) {
        val prior = policies.snapshot()[pkg] ?: return@synchronized
        configure(pkg, prior.copy(pinned = !prior.pinned))
    }
    fun remove(pkg: String) = synchronized(AppHooks.policyMonitor) {
        val before = policies.snapshot()
        if (pkg !in before) return@synchronized
        DurableRuntime.configurationChanged(pkg, before, before - pkg) {
            policies.remove(pkg); state.value = policies.snapshot()
        }
    }
    fun restorePolicies(configuration: Map<String, AppContentPolicy>) = synchronized(AppHooks.policyMonitor) {
        if (policies.snapshot().isEmpty() && AppHooks.canRestorePolicies()) {
            policies.restore(configuration); state.value = policies.snapshot()
        }
    }
}
