import test from 'node:test';
import assert from 'node:assert/strict';
import fixture from './fixtures/context-hud-created.json';
import { configuredIcons, contextualView, type HudContext } from '../src/context-hud';
import { contextIconPixels } from '../src/hud-icons';
import { parseContentSnapshot } from '../src/content-sync-model';
import { parseDailyEnvelope } from '../src/durable-client';
import { DailyHudReceiver, hudContainers } from '../src/daily-hud';
import { timeSensitiveHud } from '../src/hud-cadence';

const [card] = parseContentSnapshot(JSON.stringify(fixture)).cards;
const context = (template: HudContext['template'], state: string | null, fields: HudContext['fields'] = {},
  clockTtlMs: number | null = null): HudContext => ({ id: card.id, version: card.version, template, state, fields, clockTtlMs });
const view = (item: HudContext, fresh = true, expanded = false) => contextualView(card, item, expanded, fresh);
// 18.6A: contextual views now append the card's authorised text after a template's own lines. The template rules
// below are pinned on a card with no authorised text, so they check exactly the template's own lines as before;
// the appended text is covered in context-fidelity.test.ts.
const bare = { ...card, fields: Object.fromEntries(Object.keys(card.fields).map(name =>
  [name, { access: 'ABSENT' as const, values: [], truncated: false }])) };
const primaryView = (item: HudContext, fresh = true, expanded = false) => contextualView(bare, item, expanded, fresh);

test('workout prioritizes exercise, supports partial series, and never fabricates repetitions or load', () => {
  const exercise = context('WORKOUT', 'EXERCISE', { EXERCISE: 'Remo de prueba', SET: '2', SET_TOTAL: '4', REPETITIONS: '8-10', WEIGHT: '15', WEIGHT_UNIT: 'kg' });
  assert.deepEqual(primaryView(exercise)?.lines, ['Remo de prueba', 'Serie 2/4', '8-10 reps · 15 kg']);
  assert.deepEqual(primaryView(context('WORKOUT', null, { SET: '2' }))?.lines, ['Serie 2']);
  assert.equal(primaryView(context('WORKOUT', 'EXERCISE')), undefined);
  assert.equal(primaryView(context('WORKOUT', 'EXERCISE', { SET: '4', SET_TOTAL: '2' })), undefined);
  assert.equal(primaryView(context('WORKOUT', 'WORKOUT_ENDED'))?.icon, 'check');
  assert.equal(primaryView(exercise)?.icon, 'weight');
});

test('a countdown only shows while fresh; reaching zero never invents a terminal state', () => {
  const rest = context('REST', 'REST_ACTIVE', { REMAINING_SECONDS: '42' }, 4000);
  assert.deepEqual(primaryView(rest)?.lines, ['Restan 0:42']);
  assert.deepEqual(primaryView(rest, false)?.lines, ['Descanso']);
  assert.deepEqual(primaryView(context('REST', null, { REMAINING_SECONDS: '0' }))?.lines, ['Descanso']);
  assert.deepEqual(primaryView(context('REST', 'REST_ENDED'))?.lines, ['Descanso terminado']);
  assert.deepEqual(primaryView(context('REST', 'REST_CANCELLED'))?.lines, ['Descanso cancelado']);
  assert.deepEqual(primaryView(context('TIMER', 'TIMER_PAUSED'))?.lines, ['Temporizador pausado']);
  assert.deepEqual(primaryView(context('TIMER', 'TIMER_ENDED'))?.lines, ['Temporizador terminado']);
  const timer = context('TIMER', 'TIMER_ACTIVE', { REMAINING_SECONDS: '30', DURATION_SECONDS: '60' }, 3500);
  assert.deepEqual(primaryView(timer, true, true)?.lines, ['Restan 0:30', '[====----]']);
  assert.deepEqual(primaryView(timer)?.lines, ['Restan 0:30']);
  assert.deepEqual(primaryView(timer, false, true)?.lines, ['Temporizador']);
});

test('only a recognized maneuver gets a directional icon; a missing distance or stop is omitted', () => {
  for (const [maneuver, direction, icon] of [['turn', 'left', 'left'], ['turn', 'right', 'right'],
    ['straight', undefined, 'straight'], ['uturn', undefined, 'uturn'], ['walk', undefined, 'straight']] as const) {
    const next = context('NAVIGATION', 'NAVIGATING', { MANEUVER: maneuver, DIRECTION: direction, INSTRUCTION: 'Instrucción de prueba' });
    assert.equal(primaryView(next)?.icon, icon);
    assert.deepEqual(primaryView(next)?.lines, ['Instrucción de prueba']);
    assert.deepEqual(primaryView({ ...next, fields: { ...next.fields, DISTANCE: '250 m' } })?.lines, ['250 m', 'Instrucción de prueba']);
  }
  assert.equal(primaryView(context('NAVIGATION', 'NAVIGATING', { MANEUVER: 'turn', INSTRUCTION: 'Gira' })), undefined);
  assert.equal(primaryView(context('NAVIGATION', 'ARRIVED'))?.icon, 'arrival');
  assert.deepEqual(primaryView(context('TRANSIT', 'BOARDING', { LINE: 'T3', TRANSPORT_MODE: 'bus' }))?.lines, ['Línea T3']);
  assert.deepEqual(primaryView(context('TRANSIT', 'ALIGHTING', { STOP: 'Parada sintética', TRANSPORT_MODE: 'subway' }))?.lines, ['Parada: Parada sintética']);
  assert.equal(primaryView(context('TRANSIT', null, { TRANSPORT_MODE: 'train' })), undefined);
});

const payload = (contexts: unknown[], content: unknown = fixture) => ({
  protocol: 5, omitted: 0, gap: false, content, contexts,
  presentation: { mode: 'pinned' as const, pin: card.id, primary: card.id, pages: [card.id], phoneBattery: null, bubble: null, queued: 0, arrival: 0 },
});

test('format 7 accepts bounded native glyphs while format 6 retains its allowlist', () => {
  const icons = configuredIcons.map(icon => {
    const entries = [{ id: card.id, version: card.version, icon }];
    const envelope = parseDailyEnvelope(JSON.stringify({ ...payload([]), protocol: 7, icons: entries }));
    assert.equal(envelope.protocol, 7);
    assert.deepEqual(envelope.presentation.icons, entries);
    const bytes = contextIconPixels(icon);
    assert.equal(bytes.length, 48 * 48 / 2);
    assert.ok(bytes.some(Boolean));
    return Buffer.from(bytes).toString('hex');
  });
  assert.equal(new Set(icons).size, configuredIcons.length);
  assert.throws(() => parseDailyEnvelope(JSON.stringify({ ...payload([]), protocol: 6,
    icons: [{ id: card.id, version: card.version, icon: 'calendar' }] })), /protocol/);
  assert.equal(view(context('CALL', 'CALL_MISSED'))?.label, 'Llamada perdida');
});

test('format 5 binds templates to the displayed L4 revision and drops unsupported template fields', () => {
  const message = context('MESSAGE', 'MESSAGE_RECEIVED');
  const valid = parseDailyEnvelope(JSON.stringify(payload([message])));
  assert.equal(valid.protocol, 5);
  assert.equal(valid.protocol === 5 && valid.presentation.contexts?.[0].template, 'MESSAGE');
  assert.equal(view(message)?.icon, 'message');
  assert.equal(view(context('CALL', 'CALL_INCOMING'))?.label, 'Llamada entrante');
  assert.equal(view(context('MEDIA', null))?.icon, 'media');
  for (const level of [1, 2] as const) assert.equal(contextualView({ ...card, level }, message, false, true), undefined);
  for (const item of [{ ...message, version: card.version + 1 }, { ...message, id: 'n-008' }]) {
    assert.throws(() => parseDailyEnvelope(JSON.stringify(payload([item]))), /context-identity/);
  }
  assert.throws(() => parseDailyEnvelope(JSON.stringify(payload([message, message]))), /context-identity/);
  for (const item of [{ ...message, template: 'FUTURE' }, { ...message, fields: { SENDER: 'not authorized' } },
    { ...message, state: 'TIMER_ACTIVE' }, context('REST', 'REST_ACTIVE', { REMAINING_SECONDS: '32' }, 7000)]) {
    const result = parseDailyEnvelope(JSON.stringify(payload([item])));
    assert.ok(result.protocol === 5);
    assert.deepEqual(result.presentation.contexts, []);
  }
});

test('format 6 separates the configured icon from content and admits text-derived context starting at L3', async () => {
  const { app, id, version, source, kind, receivedMs } = card;
  const low = { app, id, version, source, kind, receivedMs, level: 1, fields: {} };
  const icon = { id: card.id, version: card.version, icon: 'bank' };
  const envelope = { ...payload([], { ...fixture, cards: [low] }), protocol: 6, icons: [icon] };
  const parsed = parseDailyEnvelope(JSON.stringify(envelope));
  assert.equal(parsed.protocol, 6);
  assert.deepEqual(parsed.presentation.icons, [icon]);
  const receiver = new DailyHudReceiver();
  receiver.syncPresentation(parsed.presentation);
  await receiver.receive(JSON.stringify(parsed.content), async () => {});
  assert.equal(receiver.frame().contextIcon, 'bank');
  assert.equal(receiver.frame().body, 'Nuevo aviso autorizado');
  assert.equal(hudContainers(receiver.frame(), false, false, true)[1].xPosition, 84);
  const nav = context('NAVIGATION', 'NAVIGATING', { MANEUVER: 'walk', INSTRUCTION: 'Dirígete a Punto de prueba' });
  assert.throws(() => parseDailyEnvelope(JSON.stringify({ ...envelope, contexts: [nav] })), /context-identity/);
  for (const bad of [[{ ...icon, icon: 'left' }], [{ ...icon, version: card.version + 1 }], [icon, icon]]) {
    assert.throws(() => parseDailyEnvelope(JSON.stringify({ ...envelope, icons: bad })), /protocol/);
  }
  const titleText = { ...fixture, cards: [{ ...low, level: 3, context: card.context, state: card.state,
    confidence: card.confidence, reason: card.reason, structured: {}, fields: {
      TITLE: { access: 'ACCESSIBLE', values: ['Dirígete a Punto de prueba'], truncated: false },
      TEXT: card.fields.TEXT, BIG_TITLE: card.fields.BIG_TITLE,
    } }] };
  assert.throws(() => parseDailyEnvelope(JSON.stringify(payload([nav], titleText))), /context-identity/);
  const routed = parseDailyEnvelope(JSON.stringify({ ...payload([nav], titleText), protocol: 6, icons: [] }));
  assert.equal(routed.protocol, 6);
  assert.equal(contextualView(routed.content.cards[0], routed.presentation.contexts?.[0], false, false)?.icon, 'straight');
  const [l3] = titleText.cards;
  const onlyTitle = { ...titleText, cards: [{ ...l3, level: 2, fields: { TITLE: l3.fields.TITLE, BIG_TITLE: l3.fields.BIG_TITLE } }] };
  const named = parseDailyEnvelope(JSON.stringify({ ...envelope, content: onlyTitle }));
  assert.equal(named.protocol, 6);
  receiver.clear();
  receiver.syncPresentation(named.presentation);
  await receiver.receive(JSON.stringify(named.content), async () => {});
  assert.equal(receiver.frame().contextIcon, 'bank');
  assert.equal(receiver.frame().body, 'Dirígete a Punto de prueba');
});

test('same signed card can update its template clock without resetting focus or retaining a stale value', async () => {
  let now = 0;
  const receiver = new DailyHudReceiver(() => now);
  const other = { ...card, id: 'n-002', source: 'org.example.second' };
  const raw = JSON.stringify({ ...fixture, cards: [card, other] });
  const apply = async (value: string, arrival = 0) => {
    const plan = context('REST', 'REST_ACTIVE', { REMAINING_SECONDS: value }, 1500);
    if (receiver.syncPresentation({ pin: card.id, pages: [card.id, other.id], mode: 'pinned', primary: card.id,
      arrival, bubble: null, queued: 0, contexts: [plan] })) receiver.redrawNext();
    return receiver.receive(raw, async () => {});
  };
  assert.equal(await apply('9'), 'applied');
  assert.match(receiver.frame().body, /0:09/);
  const compact = hudContainers(receiver.frame(), true, false, true);
  assert.equal(compact.filter(region => region.isEventCapture).length, 1);
  assert.ok(compact.every(region => region.xPosition + region.width <= 576 && region.yPosition + region.height <= 288));
  assert.equal(receiver.nextApp(), true);
  const selected = receiver.frame();
  assert.equal(selected.header, 'org.example.second');
  now = 1000;
  assert.equal(await apply('8'), 'duplicate');
  assert.deepEqual(receiver.frame(), selected);
  assert.equal(receiver.nextApp(), true);
  assert.match(receiver.frame().body, /0:08/);
  assert.ok(receiver.redrawAfter > 0);
  now = 3000;
  // The stale countdown is gone; since 18.6A the card's authorised title follows the template line.
  assert.equal(receiver.frame().body.split('\n')[0], 'Descanso');
  assert.doesNotMatch(receiver.frame().body, /0:0\d/);
  receiver.contextual = false;
  assert.equal(receiver.frame().template, undefined);
  receiver.clear();
  assert.equal(receiver.frame().template, undefined);
});

test('a partial signed update keeps the layout and drops old directions without a new content revision', async () => {
  const receiver = new DailyHudReceiver();
  const apply = async (plan: HudContext) => {
    const parsed = parseDailyEnvelope(JSON.stringify(payload([plan])));
    assert.equal(parsed.protocol, 5);
    receiver.syncPresentation(parsed.presentation);
    return receiver.receive(JSON.stringify(parsed.content), async () => {});
  };
  await apply(context('NAVIGATION', 'NAVIGATING', { MANEUVER: 'turn', DIRECTION: 'right', INSTRUCTION: 'Girar', DISTANCE: '150 m' }));
  assert.equal(receiver.frame().contextIcon, 'right');
  assert.equal(timeSensitiveHud(receiver.frame()), true);
  await apply(context('NAVIGATION', null));
  assert.equal(receiver.frame().template, 'NAVIGATION');
  assert.equal(receiver.frame().contextIcon, 'stop');
  assert.equal(receiver.frame().body, 'Esperando indicación');
  assert.equal(timeSensitiveHud(receiver.frame()), false);
  receiver.refresh();
  await apply(context('NAVIGATION', null));
  assert.equal(receiver.frame().template, 'NAVIGATION');
  assert.equal(receiver.frame().contextIcon, 'stop');
});

const words = (count: number) => Array(count).fill('detalle'.repeat(4)).join(' ');
const field = (value: string) => ({ access: 'ACCESSIBLE' as const, values: [value], truncated: false });

test('Other auto expansion uses the compact limit, supports paging and damps updates at that limit', async () => {
  const receiver = new DailyHudReceiver(() => 0, true);
  const update = async (revision: number, lines: number, id = card.id) => {
    const next = { ...card, id, version: revision, fields: { ...card.fields, TEXT: field(words(lines)) } };
    receiver.syncPresentation({ primary: id, pin: id, pages: [id], mode: 'pinned', queued: 0, arrival: 0, bubble: null });
    await receiver.receive(JSON.stringify({ ...fixture, sequence: revision, cards: [next] }), async () => {});
    return receiver.frame();
  };
  assert.equal((await update(1, 4)).mode, 'compact');
  assert.match(receiver.frame().footer, /Abre Ampliada/);
  receiver.setMode('auto');
  assert.equal(receiver.frame().mode, 'expanded');
  assert.equal((await update(2, 3)).mode, 'expanded');
  assert.equal((await update(3, 4)).mode, 'expanded');
  assert.equal((await update(4, 2)).mode, 'compact');
  assert.equal((await update(5, 3)).mode, 'compact');
  assert.equal((await update(6, 7)).mode, 'expanded');
  assert.equal(receiver.frame().pinned, true);
  assert.equal(receiver.move(1), true);
  assert.match(receiver.frame().footer, /2\/2/);
  assert.equal((await update(7, 3, 'n-002')).mode, 'compact');
  receiver.setMode('expanded');
  assert.equal(receiver.frame().mode, 'expanded');
  receiver.setMode('compact');
  assert.equal((await update(8, 7, 'n-002')).mode, 'compact');
});

test('Other automatic density keeps the context, and only admits content present at its privacy level', async () => {
  const receiver = new DailyHudReceiver(() => 0, true);
  receiver.setMode('auto');
  const apply = async (plan: HudContext, candidate = card) => {
    const contexts = candidate.level >= 3 ? [{ ...plan, version: candidate.version }] : [];
    receiver.syncPresentation({ ...payload([]).presentation, contexts });
    await receiver.receive(JSON.stringify({ ...fixture, sequence: candidate.version, cards: [candidate] }), async () => {});
    return receiver.frame();
  };
  const navigation = context('NAVIGATION', 'NAVIGATING', { MANEUVER: 'straight', DISTANCE: '100 m', INSTRUCTION: words(4) });
  const workout = context('WORKOUT', 'EXERCISE', { EXERCISE: words(4), SET: '1' });
  for (const [revision, plan] of [navigation, workout].entries()) {
    const frame = await apply(plan, { ...card, version: revision + 1 });
    assert.equal(frame.mode, 'expanded');
    assert.equal(frame.template, plan.template);
  }
  const { TITLE, BIG_TITLE } = card.fields;
  const low = await apply(workout, { ...card, version: 3, level: 2, fields: { TITLE, BIG_TITLE },
    structured: {}, technical: undefined });
  assert.equal(low.mode, 'compact');
  assert.equal(low.template, undefined);
  assert.doesNotMatch(low.body, /detalle/);
  const notice = await apply(workout, { app: card.app, source: card.source, id: card.id, kind: card.kind,
    receivedMs: card.receivedMs, version: 4, level: 1, fields: {} });
  assert.equal(notice.mode, 'compact');
  assert.equal(notice.body, 'Nuevo aviso autorizado');
  receiver.clear();
  receiver.syncPresentation({ mode: 'pinned', pages: [], primary: null, pin: null, queued: 0, arrival: 0, bubble: null });
  assert.equal(receiver.frame().hasContent, false);
});

test('a standalone temporary Other card expands only while its original ticket is visible', async () => {
  let now = 0;
  const receiver = new DailyHudReceiver(() => now, true);
  receiver.setMode('auto');
  const next = { ...card, fields: { ...card.fields, TEXT: field(words(6)) } };
  for (const mode of ['pinned', 'automatic'] as const) {
    receiver.clear();
    const presentation = { mode, pages: [], primary: null, pin: null, queued: 0 };
    now = 0;
    receiver.syncPresentation({ ...presentation, arrival: 0, bubble: null });
    receiver.syncPresentation({ ...presentation, arrival: 1, bubble: { id: card.id, ticket: 1, remainingMs: 3000 } });
    await receiver.receive(JSON.stringify({ ...fixture, cards: [next] }), async () => {});
    assert.equal(receiver.frame().mode, 'expanded');
    assert.match(receiver.frame().footer, /Toca para ocultar/);
    now = 3000;
    assert.equal(receiver.frame().hasContent, false);
  }
});
