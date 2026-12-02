import { test } from 'node:test';
import assert from 'node:assert/strict';
import { initializePage, startupFailureMessage } from '../src/page-startup';
import type { StartupPhase } from '../src/page-startup';

function deferred<T>() {
  let resolve!: (value: T) => void;
  const promise = new Promise<T>(done => { resolve = done; });
  return { promise, resolve };
}
function deadlines() {
  const pending = new Set<() => void>();
  return {
    after(callback: () => void, milliseconds: number) { assert.equal(milliseconds, 8000); pending.add(callback); return () => { pending.delete(callback); }; },
    fire() { for (const callback of [...pending]) callback(); },
    get size() { return pending.size; },
  };
}

test('creation success requires both SDK stages in order and releases its deadlines', async () => {
  const phases: StartupPhase[] = []; const timer = deadlines(); const page = deferred<number>();
  const host = {}; const creating = deferred<void>();
  const result = initializePage({ waitForBridge: async () => host, createPage: async received => {
    assert.equal(received, host); creating.resolve(); return page.promise;
  }, progress: phase => { phases.push(phase); }, cancelled: () => false, deadline: timer.after });
  await creating.promise;
  assert.deepEqual(phases, ['bridge', 'page']); assert.equal(timer.size, 1);
  page.resolve(0); assert.deepEqual(await result, { ok: true, bridge: host }); assert.equal(timer.size, 0);
});

test('each documented rejection code is preserved without treating it as a bridge failure', async () => {
  for (const code of [1, 2, 3]) {
    const result = await initializePage({ waitForBridge: async () => ({}), createPage: async () => code, progress: () => {}, cancelled: () => false });
    assert.deepEqual(result, { ok: false, failure: { kind: 'page-rejected', code } });
    if (!result.ok) assert.match(startupFailureMessage(result.failure), new RegExp(`SDK P-${code}:`));
  }
});

test('unknown host result is reduced to a fixed label, never free text', async () => {
  const result = await initializePage({ waitForBridge: async () => ({}), createPage: async () => 97, progress: () => {}, cancelled: () => false });
  assert.deepEqual(result, { ok: false, failure: { kind: 'page-rejected', code: 'unknown' } });
  if (!result.ok) assert.equal(startupFailureMessage(result.failure), 'SDK P-UNKNOWN: creación rechazada (desconocido). Sin consultas HTTP.');
});

test('exceptions identify their stage and never expose raw host errors or credentials', async () => {
  let creations = 0;
  const secret = new Error('Bearer private-token http://private.invalid/ personal content');
  const bridge = await initializePage({ waitForBridge: async () => { throw secret; }, createPage: async () => { creations++; return 0; }, progress: () => {}, cancelled: () => false });
  const page = await initializePage({ waitForBridge: async () => ({}), createPage: async () => { throw secret; }, progress: () => {}, cancelled: () => false });
  assert.equal(creations, 0);
  assert.deepEqual(bridge, { ok: false, failure: { kind: 'bridge-error' } });
  assert.deepEqual(page, { ok: false, failure: { kind: 'page-error' } });
  for (const result of [bridge, page]) if (!result.ok) assert.doesNotMatch(startupFailureMessage(result.failure), /Bearer|private|personal|http:/);
});

test('bridge timeout never starts creation when its promise resolves late', async () => {
  const bridge = deferred<object>(); const timer = deadlines(); let creations = 0;
  const result = initializePage({ waitForBridge: () => bridge.promise, createPage: async () => { creations++; return 0; }, progress: () => {}, cancelled: () => false, deadline: timer.after });
  timer.fire(); assert.deepEqual(await result, { ok: false, failure: { kind: 'bridge-timeout' } });
  bridge.resolve({}); await bridge.promise; await Promise.resolve();
  assert.equal(creations, 0); assert.equal(timer.size, 0);
});

test('creation timeout stays failed even if the host later returns success', async () => {
  const page = deferred<number>(); const timer = deadlines(); const creating = deferred<void>();
  const result = initializePage({ waitForBridge: async () => ({}), createPage: async () => { creating.resolve(); return page.promise; }, progress: () => {}, cancelled: () => false, deadline: timer.after });
  await creating.promise; timer.fire();
  const outcome = await result; assert.deepEqual(outcome, { ok: false, failure: { kind: 'page-timeout' } });
  page.resolve(0); await page.promise; await Promise.resolve();
  assert.equal(outcome.ok, false); assert.equal(timer.size, 0);
});

test('closing or expiring a page before, between or during SDK stages cannot enable reception', async () => {
  for (const stage of ['before', 'bridge', 'page']) {
    let cancelled = stage === 'before'; let creations = 0;
    const result = await initializePage({ waitForBridge: async () => { if (stage === 'bridge') cancelled = true; return {}; }, createPage: async () => { creations++; cancelled = true; return 0; }, progress: () => {}, cancelled: () => cancelled });
    assert.deepEqual(result, { ok: false, failure: { kind: 'cancelled' } });
    assert.equal(creations, stage === 'page' ? 1 : 0);
  }
});
