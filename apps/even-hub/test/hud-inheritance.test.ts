import test from 'node:test';
import assert from 'node:assert/strict';
import fixture from './fixtures/context-hud-created.json';
import { parseContentSnapshot, type ContentCard } from '../src/content-sync-model';
import type { HudContext } from '../src/context-hud';
import { DailyHudReceiver } from '../src/daily-hud';
import { baseLayout, layoutFor, parseHudDesign, type DesignCategory } from '../src/hud-design';

/**
 * 19B.1A.1: General → Original is the master layout. Every category that uses its Original template inherits it; a
 * category with its own template keeps it. Reproduces the hardware report (positions reset when a notification of
 * another category arrived) through the real HUD receiver. Synthetic data only.
 */
const M = [84, 96, 464, 118, 26, 68, 48, 1, 4, 140, 8, 4, 8, 430, 237];   // master: clock top left, title moved right
const M2 = [84, 96, 464, 118, 26, 68, 48, 1, 4, 140, 8, 4, 8, 300, 14];   // master edited again: batteries to the top
const T = [84, 96, 464, 118, 26, 68, 48, 1, 4, 22, 8, 434, 8, 4, 248];    // an own TRANSIT template
const categories: DesignCategory[] = ['GENERIC', 'WORKOUT', 'REST', 'NAVIGATION', 'TRANSIT', 'TIMER', 'MESSAGE', 'CALL', 'MEDIA'];
const v3 = (master: number[] | null, layouts: Record<string, number[]> = {}) => parseHudDesign({ v: 3, master, layouts, icons: {} }, true, true);

test('matrix: every category with Original resolves to the General master; an own template stays independent', () => {
  const design = v3(M, { TRANSIT: T, MESSAGE: T })!;
  for (const category of categories) {
    const expected = category === 'TRANSIT' || category === 'MESSAGE' ? T : M;
    assert.deepEqual(layoutFor(design, category).layout, expected, category);
  }
  // Editing the master again changes the inheriting categories and leaves the own templates untouched.
  const edited = v3(M2, { TRANSIT: T, MESSAGE: T })!;
  for (const category of categories)
    assert.deepEqual(layoutFor(edited, category).layout, category === 'TRANSIT' || category === 'MESSAGE' ? T : M2, category);
  // Back to Original in TRANSIT: it follows the current master.
  assert.deepEqual(layoutFor(v3(M2, { MESSAGE: T }), 'TRANSIT').layout, M2);
  // No master (the original positions) and no own template: the original HUD.
  assert.equal(layoutFor(v3(null), 'REST').layout, undefined);
});

test('the empty HUD uses the master in v3 even when Notificaciones has its own template; older designs keep GENERIC', () => {
  assert.deepEqual(baseLayout(v3(M, { GENERIC: T })), M);
  assert.equal(baseLayout(v3(null, { GENERIC: T })), undefined);
  assert.deepEqual(baseLayout(parseHudDesign({ v: 2, layouts: { GENERIC: T }, icons: {} }, true)), T);
});

test('design v3 is accepted only in protocol 12, and its master must be readable for every category', () => {
  assert.equal(parseHudDesign({ v: 3, master: M, layouts: {}, icons: {} }, true, false), undefined);
  assert.ok(parseHudDesign({ v: 3, master: null, layouts: {}, icons: {} }, true, true));
  assert.ok(parseHudDesign({ v: 3, master: [84, 96, 464, 118, 26, 68, 48, 1, 4], layouts: {}, icons: {} }, true, true), 'a v1 master');
  // Body high enough for GENERIC but the caption of contextual categories would leave the HUD: refused as master.
  const high = [84, 20, 464, 160, 18, 60, 36, 1, 3, 22, 186, 434, 186, 430, 100];
  assert.ok(parseHudDesign({ v: 3, master: null, layouts: { GENERIC: high }, icons: {} }, true, true));
  assert.equal(parseHudDesign({ v: 3, master: high, layouts: {}, icons: {} }, true, true), undefined);
  assert.equal(parseHudDesign({ v: 3, layouts: {}, icons: {} }, true, true), undefined, 'master is a required key in v3');
});

// ---- The hardware sequence through the real receiver ----
const [base] = parseContentSnapshot(JSON.stringify(fixture)).cards;
const card = (id: string, title: string, text: string): ContentCard => ({ ...base, id, version: 1, level: 4, structured: {}, advanced: undefined,
  fields: Object.fromEntries(Object.keys(base.fields).map(name => [name, name === 'TITLE' ? { access: 'ACCESSIBLE', values: [title], truncated: false }
    : name === 'TEXT' ? { access: 'ACCESSIBLE', values: [text], truncated: false } : { access: 'ABSENT', values: [], truncated: false }])) as ContentCard['fields'] });
const plan = (item: ContentCard, template: HudContext['template'], state: string, fields: HudContext['fields']): HudContext =>
  ({ id: item.id, version: item.version, template, state, fields, clockTtlMs: null });

async function show(item: ContentCard | undefined, plans: HudContext[], design: unknown) {
  const receiver = new DailyHudReceiver(() => 0, true);
  receiver.syncPresentation({ pin: item?.id ?? null, primary: item?.id ?? null, pages: item ? [item.id] : [], mode: 'pinned',
    arrival: 0, queued: 0, bubble: null, contexts: plans, design: parseHudDesign(design, true, true) });
  receiver.redrawNext();
  await receiver.receive(JSON.stringify({ ...fixture, sequence: 1, cards: item ? [item] : [] }), async () => {});
  return receiver.frame();
}

test('hardware report: a notification of any category keeps the General positions; own templates and reconnection behave', async () => {
  const master = { v: 3, master: M, layouts: {}, icons: {} };
  // Steps 1-5: General → Original edited and applied; the empty HUD shows it.
  assert.deepEqual((await show(undefined, [], master)).layout, M);
  // Steps 6-9: a generic notification and a TRANSIT one keep the same positions (they used to reset).
  const generic = card('n-002', 'Aviso', 'Texto de prueba');
  assert.deepEqual((await show(generic, [], master)).layout, M);
  const bus = card('n-003', 'Línea B12', 'Toma el autobús en Plaza de prueba');
  const transit = plan(bus, 'TRANSIT', 'BOARDING', { TRANSPORT_MODE: 'bus', LINE: 'B12', INSTRUCTION: 'Toma el autobús en Plaza de prueba' });
  const shownTransit = await show(bus, [transit], master);
  assert.equal(shownTransit.template, 'TRANSIT', 'the content keeps its transport template');
  assert.deepEqual(shownTransit.layout, M);
  const chat = card('n-004', 'Ana', '¿Quedamos a las 8?');
  assert.deepEqual((await show(chat, [plan(chat, 'MESSAGE', 'MESSAGE_RECEIVED', {})], master)).layout, M);
  // Steps 10-11: an own TRANSIT template.
  const own = { v: 3, master: M, layouts: { TRANSIT: T }, icons: {} };
  assert.deepEqual((await show(bus, [transit], own)).layout, T);
  // Steps 12-13: General edited again; TRANSIT custom does not change, the rest follows.
  const edited = { v: 3, master: M2, layouts: { TRANSIT: T }, icons: {} };
  assert.deepEqual((await show(bus, [transit], edited)).layout, T);
  assert.deepEqual((await show(generic, [], edited)).layout, M2);
  // Steps 14-15: TRANSIT back to Original follows the current General.
  assert.deepEqual((await show(bus, [transit], { v: 3, master: M2, layouts: {}, icons: {} })).layout, M2);
  // Steps 16-18 (disconnect / reconnect): a fresh receiver with the same signed design draws the same layout.
  assert.deepEqual((await show(generic, [], edited)).layout, M2);
});
