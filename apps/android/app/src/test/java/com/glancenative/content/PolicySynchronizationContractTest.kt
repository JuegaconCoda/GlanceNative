// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative.content

import com.glancenative.durable.DurableRuntime
import com.glancenative.kit.AppHooks
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.management.ManagementFactory
import java.util.concurrent.CountDownLatch
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.locks.LockSupport
import kotlin.concurrent.thread

/**
 * Characterization tests for the policy synchronization contract: a policy change reaches the runtime exactly once,
 * in order, and never takes a lock in the opposite order to the `DurableRuntime` monitor.
 *
 * They exercise the real production singletons (`AppPolicies`, `DurableRuntime`, `AppHooks`) without Android
 * services: before `DurableRuntime.initialize` has run, `configurationChanged` applies the change directly, which
 * is the same monitor path used in the app. Nothing here changes production code; every package is synthetic and
 * every test removes what it configured. A failure of the ordering tests means the documented acquisition order
 * (policy monitor -> DurableRuntime monitor -> ContentPolicies monitor) changed.
 */
class PolicySynchronizationContractTest {
    private val threads = ManagementFactory.getThreadMXBean()
    private val sources = (0..3).map { "org.example.contract.s$it" }

    @After fun cleanUp() {
        sources.forEach { AppPolicies.remove(it) }
        assertTrue(AppPolicies.snapshot().keys.none { it in sources })
    }

    private fun awaitState(target: Thread, state: Thread.State) {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (target.state != state) {
            check(System.nanoTime() < end) { "thread ${target.name} stayed ${target.state}, expected $state" }
            LockSupport.parkNanos(200_000)
        }
    }

    @Test fun `ContentPolicies clears inside its own monitor and only for privacy relevant changes`() {
        val clears = AtomicInteger(); val outsideMonitor = AtomicBoolean(false)
        lateinit var policies: ContentPolicies
        policies = ContentPolicies { clears.incrementAndGet(); if (!Thread.holdsLock(policies)) outsideMonitor.set(true) }
        val source = sources[0]
        val base = AppContentPolicy(ContentLevel.TITLE_AND_TEXT, true)
        policies.apply(source, base); assertEquals(1, clears.get())
        policies.apply(source, base); assertEquals("identical policy is a no-op", 1, clears.get())
        policies.apply(source, base.copy(priority = NoticePriority.HIGH, pinned = true))
        assertEquals("presentation-only change keeps content", 1, clears.get())
        policies.apply(source, policies.snapshot().getValue(source).copy(contextFilters = setOf(com.glancenative.context.ContextFilter.NAVIGATION)))
        assertEquals("recognition-only change keeps content", 1, clears.get())
        policies.apply(source, policies.snapshot().getValue(source).copy(level = ContentLevel.NOTICE_ONLY)); assertEquals(2, clears.get())
        policies.remove(source); assertEquals(3, clears.get())
        assertNull(policies.snapshot()[source])
        assertFalse("clear must run while the ContentPolicies monitor is held", outsideMonitor.get())
    }

    @Test fun `ContentPolicies normalizes transmission and advanced reading to the level and enforces the application cap`() {
        val policies = ContentPolicies { }
        policies.apply(sources[0], AppContentPolicy(ContentLevel.DISABLED, transmit = true, advanced = true))
        assertEquals(AppContentPolicy(ContentLevel.DISABLED), policies.snapshot().getValue(sources[0]))
        policies.apply(sources[1], AppContentPolicy(ContentLevel.TITLE_AND_TEXT, transmit = true, advanced = true))
        assertFalse("advanced reading needs the broadest level", policies.snapshot().getValue(sources[1]).advanced)
        policies.apply(sources[2], AppContentPolicy(ContentLevel.ALL_STANDARD_CONTENT, transmit = true, advanced = true))
        assertTrue(policies.snapshot().getValue(sources[2]).advanced)
        repeat(LocalContentSession.MAX_APPS - 3) { policies.apply("org.example.contract.extra$it", AppContentPolicy(ContentLevel.NOTICE_ONLY)) }
        assertEquals(LocalContentSession.MAX_APPS, policies.snapshot().size)
        assertThrows(IllegalArgumentException::class.java) { policies.apply("org.example.contract.over", AppContentPolicy(ContentLevel.NOTICE_ONLY)) }
        assertEquals("a rejected change leaves the policies untouched", LocalContentSession.MAX_APPS, policies.snapshot().size)
    }

    @Test fun `configure holds the policy monitor while it waits for the DurableRuntime monitor`() {
        val policyMonitor = AppHooks.policyMonitor
        val entered = CountDownLatch(1); val release = CountDownLatch(1)
        val holder = thread(name = "contract-runtime-holder") { synchronized(DurableRuntime) { entered.countDown(); release.await(15, TimeUnit.SECONDS) } }
        assertTrue(entered.await(10, TimeUnit.SECONDS))
        val worker = thread(name = "contract-configure") { AppPolicies.configure(sources[0], AppContentPolicy(ContentLevel.NOTICE_ONLY, true)) }
        try {
            awaitState(worker, Thread.State.BLOCKED)
            val info = threads.getThreadInfo(longArrayOf(worker.id), true, true).single()
            assertEquals("blocked on the runtime monitor", System.identityHashCode(DurableRuntime), info.lockInfo.identityHashCode)
            assertTrue("already owns the policy monitor (order: policy -> runtime)",
                info.lockedMonitors.any { it.identityHashCode == System.identityHashCode(policyMonitor) })
            assertNull("the change is not visible before the runtime accepted it", AppPolicies.snapshot()[sources[0]])
        } finally { release.countDown() }
        worker.join(10_000); holder.join(10_000)
        assertFalse(worker.isAlive)
        assertEquals(ContentLevel.NOTICE_ONLY, AppPolicies.snapshot().getValue(sources[0]).level)
        assertEquals(AppPolicies.snapshot(), AppPolicies.state.value)
    }

    @Test fun `policy snapshots are lock free so runtime code can read them without waiting for the policy monitor`() {
        val policyMonitor = AppHooks.policyMonitor
        val entered = CountDownLatch(1); val release = CountDownLatch(1); val read = CountDownLatch(1)
        val holder = thread(name = "contract-policy-holder") { synchronized(policyMonitor) { entered.countDown(); release.await(15, TimeUnit.SECONDS) } }
        assertTrue(entered.await(10, TimeUnit.SECONDS))
        val reader = thread(name = "contract-runtime-reader") { synchronized(DurableRuntime) { AppPolicies.snapshot(); read.countDown() } }
        try { assertTrue("reading policies under the runtime monitor must not need the policy monitor", read.await(10, TimeUnit.SECONDS)) }
        finally { release.countDown() }
        reader.join(10_000); holder.join(10_000)
    }

    @Test fun `a rejected configuration releases every monitor and leaves the previous policy`() {
        AppPolicies.configure(sources[0], AppContentPolicy(ContentLevel.TITLE_ONLY, true))
        val before = AppPolicies.snapshot()
        assertThrows(IllegalArgumentException::class.java) { AppPolicies.configure("not a package", AppContentPolicy(ContentLevel.TITLE_ONLY)) }
        assertEquals(before, AppPolicies.snapshot())
        val done = CountDownLatch(1)
        thread(name = "contract-after-failure") { AppPolicies.configure(sources[1], AppContentPolicy(ContentLevel.NOTICE_ONLY)); done.countDown() }
        assertTrue("monitor leaked after a failed require", done.await(10, TimeUnit.SECONDS))
    }

    @Test fun `revoking or lowering a source leaves no transmission or advanced reading behind`() {
        AppPolicies.configure(sources[0], AppContentPolicy(ContentLevel.ALL_STANDARD_CONTENT, true, advanced = true))
        assertTrue(AppPolicies.snapshot().getValue(sources[0]).advanced)
        AppPolicies.configure(sources[0], AppPolicies.snapshot().getValue(sources[0]).copy(level = ContentLevel.DISABLED))
        assertEquals("lowering to L0 drops both transmission and advanced reading",
            AppContentPolicy(ContentLevel.DISABLED), AppPolicies.snapshot().getValue(sources[0]))
        assertEquals(AppPolicies.snapshot(), AppPolicies.state.value)
        AppPolicies.remove(sources[0])
        assertNull(AppPolicies.snapshot()[sources[0]])
        assertNull(AppPolicies.state.value[sources[0]])
    }

    @Test fun `concurrent policy changes runtime stops and hook clears follow one acquisition order without deadlock`() {
        val policyMonitor = AppHooks.policyMonitor
        val workers = 4; val rounds = 150
        val barrier = CyclicBarrier(workers)
        val failures = AtomicInteger(); val firstFailure = java.util.concurrent.atomic.AtomicReference<Throwable>()
        val body = listOf<(Int) -> Unit>(
            // AppPolicies path: policy -> runtime -> ContentPolicies.
            { i -> AppPolicies.configure(sources[0], AppContentPolicy(if (i % 2 == 0) ContentLevel.TITLE_ONLY else ContentLevel.NOTICE_ONLY, true)) },
            { i -> if (i % 3 == 0) AppPolicies.remove(sources[1]) else AppPolicies.configure(sources[1], AppContentPolicy(ContentLevel.TITLE_AND_TEXT, true, pinned = i % 2 == 0)) },
            // Other callers take the same order: policy monitor held while stopping the habitual runtime.
            { _ -> synchronized(policyMonitor) { DurableRuntime.userStop() } },
            // Runtime-only entry points and the hook clear callback.
            { i -> if (i % 2 == 0) DurableRuntime.userStop() else AppHooks.clearForPolicyChange() },
        )
        val running = body.mapIndexed { index, step ->
            thread(name = "contract-stress-$index") {
                try { barrier.await(10, TimeUnit.SECONDS); repeat(rounds) { step(it) } }
                catch (failure: Throwable) { failures.incrementAndGet(); firstFailure.compareAndSet(null, failure) }
            }
        }
        running.forEach { it.join(30_000) }
        val stuck = running.filter { it.isAlive }
        val deadlocked = threads.findDeadlockedThreads()
        assertNull("deadlock detected: ${deadlocked?.toList()}", deadlocked)
        assertTrue("threads still running: ${stuck.map { it.name }}", stuck.isEmpty())
        assertEquals("worker failed: ${firstFailure.get()}", 0, failures.get())
        assertNotNull(AppPolicies.snapshot())
    }
}
