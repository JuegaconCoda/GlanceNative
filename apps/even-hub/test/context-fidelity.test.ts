import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import fixture from './fixtures/context-hud-created.json';
import { contextualView, type HudContext } from '../src/context-hud';
import { parseContentSnapshot, type ContentCard } from '../src/content-sync-model';
import { DailyHudReceiver } from '../src/daily-hud';
import { parseHudDesign } from '../src/hud-design';

// Phase 18.6A: "maximum useful, authorised information with minimum visual clutter". Contextual templates keep
// their own lines first and append the card's authorised text that adds something; nothing beyond L0-L4 is read.
// All data is synthetic. The REST case uses the reusable fixture created in 18.5C.

const [base] = parseContentSnapshot(JSON.stringify(fixture)).cards;
type Texts = Partial<Record<'TITLE' | 'TEXT' | 'BIG_TEXT' | 'TEXT_LINES' | 'SUB_TEXT', string | string[]>>;
const make = (texts: Texts, level: ContentCard['level'] = 4, version = 1): ContentCard => ({
  ...base, level, version, structured: {}, advanced: undefined,
  fields: Object.fromEntries(Object.keys(base.fields).map(name => {
    const value = texts[name as keyof Texts];
    return [name, value === undefined ? { access: 'ABSENT', values: [], truncated: false }
      : { access: 'ACCESSIBLE', values: Array.isArray(value) ? value : [value], truncated: false }];
  })) as ContentCard['fields'],
});
const context = (card: ContentCard, template: HudContext['template'], state: string | null, fields: HudContext['fields'] = {},
  clockTtlMs: number | null = null): HudContext => ({ id: card.id, version: card.version, template, state, fields, clockTtlMs });
const lines = (card: ContentCard, item: HudContext, expanded = false, fresh = true) => contextualView(card, item, expanded, fresh)?.lines;

const rest = parseContentSnapshot(readFileSync(new URL('./fixtures/phase18-6a/rest-with-details.json', import.meta.url), 'utf8')).cards[0];
const restActive = context(rest, 'REST', 'REST_ACTIVE', { REMAINING_SECONDS: '42' }, 4000);
const restDetails = ['Siguiente: Press banca, serie 3 de 4, 8-10 repeticiones con 20 kg.', 'Baja la barra controlada.', 'Rutina de prueba', '60 %'];

test('a timer without other text shows only its countdown', () => {
  const card = make({});
  assert.deepEqual(lines(card, context(card, 'TIMER', 'TIMER_ACTIVE', { REMAINING_SECONDS: '60' }, 4000)), ['Restan 1:00']);
});

test('a timer keeps an instruction from another app next to its countdown', () => {
  const card = make({ TITLE: 'Temporizador', TEXT: 'Hacer un dibujo' });
  assert.deepEqual(lines(card, context(card, 'TIMER', 'TIMER_ACTIVE', { REMAINING_SECONDS: '60' }, 4000)), ['Restan 1:00', 'Hacer un dibujo']);
});

test('REST keeps the countdown first and adds the next exercise, instruction and progress once (compact and expanded)', () => {
  for (const expanded of [false, true]) assert.deepEqual(lines(rest, restActive, expanded), ['Restan 0:42', ...restDetails]);
});

test('a countdown restated in the notification text is not shown twice, in Spanish or English', () => {
  const card = make({ TITLE: 'Descanso', TEXT: 'Remaining: 20 s', BIG_TEXT: 'Quedan 0:20. Siguiente: Remo' });
  assert.deepEqual(lines(card, context(card, 'REST', 'REST_ACTIVE', { REMAINING_SECONDS: '20' }, 4000)), ['Restan 0:20', 'Siguiente: Remo']);
});

test('when the countdown is stale or the rest ends, the context stays and no time is invented', () => {
  assert.deepEqual(lines(rest, restActive, false, false), ['Descanso', ...restDetails]);
  const ended = lines(rest, context(rest, 'REST', 'REST_ENDED'))!;
  assert.deepEqual(ended, ['Descanso terminado', ...restDetails]);
  assert.equal(ended.some(line => /Restan/u.test(line)), false);
});

test('a workout adds the routine and progress but not a translated restatement of set, reps or load', () => {
  const card = make({ TITLE: 'Sentadilla', TEXT: 'Set 2 of 4 · 10 reps · 20 kg', SUB_TEXT: 'Push day · 45 %' });
  assert.deepEqual(lines(card, context(card, 'WORKOUT', 'EXERCISE',
    { EXERCISE: 'Sentadilla', SET: '2', SET_TOTAL: '4', REPETITIONS: '10', WEIGHT: '20', WEIGHT_UNIT: 'kg' })),
  ['Sentadilla', 'Serie 2/4', '10 reps · 20 kg', 'Push day', '45 %']);
});

test('navigation keeps distance and instruction and adds only the extra route step', () => {
  const card = make({ TITLE: '150 m', TEXT: 'Gira a la derecha hacia Calle Mayor',
    BIG_TEXT: 'Gira a la derecha hacia Calle Mayor. Después continúa 2 km hasta Plaza Sol.' });
  assert.deepEqual(lines(card, context(card, 'NAVIGATION', 'NAVIGATING',
    { MANEUVER: 'turn', DIRECTION: 'right', DISTANCE: '150 m', INSTRUCTION: 'Gira a la derecha hacia Calle Mayor' })),
  ['150 m', 'Gira a la derecha hacia Calle Mayor', 'Después continúa 2 km hasta Plaza Sol.']);
});

test('transit adds a platform note that the template has no slot for', () => {
  const card = make({ TITLE: 'Línea B12', TEXT: 'Toma el autobús en Plaza de prueba', SUB_TEXT: 'Andén 3' });
  assert.deepEqual(lines(card, context(card, 'TRANSIT', 'BOARDING',
    { TRANSPORT_MODE: 'bus', LINE: 'B12', INSTRUCTION: 'Toma el autobús en Plaza de prueba' })),
  ['Línea B12', 'Toma el autobús en Plaza de prueba', 'Andén 3']);
});

test('message, call and media keep their own lines first and, since 18.7, append the rest of the authorised text', () => {
  const card = make({ TITLE: 'Ana', TEXT: '¿Quedamos a las 8?', SUB_TEXT: 'Grupo de prueba' });
  assert.deepEqual(lines(card, context(card, 'MESSAGE', 'MESSAGE_RECEIVED')), ['Ana', '¿Quedamos a las 8?', 'Grupo de prueba']);
  assert.deepEqual(lines(card, context(card, 'CALL', 'CALL_INCOMING')), ['Ana', '¿Quedamos a las 8?', 'Grupo de prueba']);
});

test('empty, blank and non-accessible fields add nothing', () => {
  const card = make({ TITLE: '   ', TEXT: '' });
  card.fields.BIG_TEXT = { access: 'REDACTED_BY_USER', values: [], truncated: false };
  card.fields.SUB_TEXT = { access: 'EMPTY', values: [], truncated: false };
  assert.deepEqual(lines(card, context(card, 'TIMER', 'TIMER_ACTIVE', { REMAINING_SECONDS: '5' }, 4000)), ['Restan 0:05']);
});

test('privacy: a level-3 card never shows L4 fields, even if they are present, and lower levels get no context view', () => {
  const l3 = make({ TITLE: 'Descanso', TEXT: 'Siguiente: Remo', BIG_TEXT: 'Texto ampliado privado', SUB_TEXT: 'Dato L4 privado' }, 3);
  const shown = lines(l3, context(l3, 'REST', 'REST_ACTIVE', { REMAINING_SECONDS: '30' }, 4000))!;
  assert.deepEqual(shown, ['Restan 0:30', 'Siguiente: Remo']);
  for (const level of [1, 2] as const) {
    const card = make({ TITLE: 'Descanso', TEXT: 'Siguiente: Remo' }, level);
    assert.equal(contextualView(card, context(card, 'REST', 'REST_ACTIVE', { REMAINING_SECONDS: '30' }, 4000), true, true), undefined);
  }
});

test('18.7: long authorised text is shown in full after the template lines (no fixed sentence cap)', () => {
  const long = Array.from({ length: 8 }, (_, i) => `Paso ${i + 1} de la rutina de prueba.`).join(' ');
  const card = make({ TEXT: 'Hacer un dibujo', BIG_TEXT: long });
  const shown = lines(card, context(card, 'TIMER', 'TIMER_ACTIVE', { REMAINING_SECONDS: '90' }, 4000))!;
  assert.equal(shown[0], 'Restan 1:30');
  assert.equal(shown.length, 10);
  assert.equal(shown.at(-1), 'Paso 8 de la rutina de prueba.');
});

test('18.7: every L4 notice pages through all its authorised text, conversations included, and L3 never gains L4 text', async () => {
  const chat = make({ TITLE: 'Grupo de prueba', TEXT: 'Ana: ¿Quedamos a las 8?',
    TEXT_LINES: ['Luis: Llego tarde', 'Marta: Llevo la tarta', 'Ana: ¿Quedamos a las 8?'], SUB_TEXT: '3 mensajes nuevos' });
  for (const plans of [[], [context(chat, 'MESSAGE', 'MESSAGE_RECEIVED')]]) {
    const flow = receiverFor([chat], plans, undefined, 'expanded');
    await flow.ready;
    const pages = [flow.receiver.frame().body];
    while (flow.receiver.move(1)) pages.push(flow.receiver.frame().body);
    const all = pages.join('\n').replace(/\s+/gu, ' ');
    for (const text of ['Quedamos a las 8', 'Llego tarde', 'Llevo la tarta', '3 mensajes nuevos']) assert.ok(all.includes(text), text);
    assert.equal(all.split('Quedamos a las 8').length - 1, 1, 'the latest message is not repeated');
  }
  const visual = { ...make({ TITLE: 'Pedido', TEXT: 'En camino' }),
    advanced: { version: 1, texts: [{ origin: 'RV_EXPANDED', role: 'VISUAL', text: 'Llega entre 18:00 y 19:00' }] } } as ContentCard;
  assert.ok(lines(visual, context(visual, 'MESSAGE', 'MESSAGE_RECEIVED'))!.includes('Llega entre 18:00 y 19:00'),
    'public Lectura ampliada text (L4 consent) is shown too');
  const l3 = make({ TITLE: 'Pedido', TEXT: 'En camino', BIG_TEXT: 'Detalle L4 privado' }, 3);
  assert.doesNotMatch(lines(l3, context(l3, 'MESSAGE', 'MESSAGE_RECEIVED'))!.join('\n'), /privado/u);
});

// ---- Through the real HUD receiver: densities, paging, updates and custom layouts ----

function receiverFor(cards: ContentCard[], plans: HudContext[], design?: unknown, detail: 'compact' | 'expanded' | 'auto' = 'compact') {
  const receiver = new DailyHudReceiver(() => 0, true);
  receiver.setMode(detail);
  const apply = async (nextCards: ContentCard[], nextPlans: HudContext[], sequence: number) => {
    receiver.syncPresentation({ pin: nextCards[0].id, primary: nextCards[0].id, pages: [nextCards[0].id], mode: 'pinned',
      arrival: 0, queued: 0, bubble: null, contexts: nextPlans, design: parseHudDesign(design) });
    receiver.redrawNext();
    return receiver.receive(JSON.stringify({ ...fixture, sequence, cards: nextCards }), async () => {});
  };
  return { receiver, apply, ready: apply(cards, plans, 1) };
}

test('compact keeps the countdown visible and points to Ampliada; expanded pages through every detail', async () => {
  const compact = receiverFor([rest], [restActive]);
  await compact.ready;
  const small = compact.receiver.frame();
  assert.equal(small.body.split('\n')[0], 'Restan 0:42');
  assert.match(small.footer, /Abre Ampliada/u);

  const wide = receiverFor([rest], [restActive], undefined, 'expanded');
  await wide.ready;
  const pages: string[] = [wide.receiver.frame().body];
  while (wide.receiver.move(1)) pages.push(wide.receiver.frame().body);
  assert.equal(pages[0].split('\n')[0], 'Restan 0:42');
  const all = pages.join('\n');
  for (const word of ['Press banca', 'controlada', 'Rutina de prueba', '60 %']) assert.ok(all.includes(word), word);

  const auto = receiverFor([rest], [restActive], undefined, 'auto');
  await auto.ready;
  assert.equal(auto.receiver.frame().mode, 'expanded', 'auto density expands when the details do not fit compact');
});

test('a successive update replaces the old detail and never mixes versions', async () => {
  const first = make({ TEXT: 'Siguiente: Press banca' }, 4, 1);
  const flow = receiverFor([first], [context(first, 'REST', 'REST_ACTIVE', { REMAINING_SECONDS: '30' }, 4000)], undefined, 'expanded');
  await flow.ready;
  assert.match(flow.receiver.frame().body, /Press banca/u);
  const second = make({ TEXT: 'Siguiente: Remo con barra' }, 4, 2);
  assert.equal(await flow.apply([second], [context(second, 'REST', 'REST_ACTIVE', { REMAINING_SECONDS: '29' }, 4000)], 2), 'applied');
  const body = flow.receiver.frame().body;
  assert.match(body, /0:29/u); assert.match(body, /Remo con barra/u);
  assert.doesNotMatch(body, /Press banca|0:30/u);
});

test('a custom layout keeps the template line first and only limits how much fits', async () => {
  const design = { v: 1, layouts: { REST: [104, 100, 440, 118, 20, 65, 36, 0, 3] }, icons: {} };
  const custom = receiverFor([rest], [restActive], design);
  await custom.ready;
  const frame = custom.receiver.frame();
  assert.ok(frame.layout, 'the custom REST layout is applied');
  assert.equal(frame.body.split('\n')[0], 'Restan 0:42');
});

test('the generic view (contextual off) and the contextual view both carry the authorised detail', async () => {
  const flow = receiverFor([rest], [restActive], undefined, 'expanded');
  await flow.ready;
  const pages = (): string => { const seen = [flow.receiver.frame().body]; while (flow.receiver.move(1)) seen.push(flow.receiver.frame().body); return seen.join('\n'); };
  assert.match(pages(), /Press\s+banca/u);
  flow.receiver.contextual = false;
  const generic = pages();
  assert.equal(flow.receiver.frame().template, undefined);
  assert.match(generic, /Press\s+banca/u);
});

test('duplicated text across title, text and expanded lines is shown once', () => {
  const card = make({ TITLE: 'Descanso', TEXT: 'Siguiente: Remo', BIG_TEXT: 'Siguiente: Remo', TEXT_LINES: ['Siguiente: remo', 'Descanso'] });
  assert.deepEqual(lines(card, context(card, 'REST', 'REST_ACTIVE', { REMAINING_SECONDS: '15' }, 4000)), ['Restan 0:15', 'Siguiente: Remo']);
});

test('automatic and manual classification read the same authorised text; a manual filter never raises the level', () => {
  // Android sends only the resulting template; whether a rule or the user's per-app filter chose it is not on the wire.
  const l3 = make({ TITLE: 'Notas', TEXT: 'Hacer un dibujo', BIG_TEXT: 'Detalle L4 privado' }, 3);
  const auto = lines(l3, context(l3, 'TIMER', 'TIMER_ACTIVE', { REMAINING_SECONDS: '30' }, 4000));
  const manual = lines(l3, context(l3, 'TIMER', 'TIMER_ACTIVE', { REMAINING_SECONDS: '30' }, 4000));
  assert.deepEqual(auto, manual);
  assert.deepEqual(auto, ['Restan 0:30', 'Notas', 'Hacer un dibujo']);
});

test('when the timer context disappears the HUD falls back to the generic card with the same authorised text', async () => {
  const card = make({ TITLE: 'Temporizador', TEXT: 'Hacer un dibujo' }, 4, 1);
  const flow = receiverFor([card], [context(card, 'TIMER', 'TIMER_ACTIVE', { REMAINING_SECONDS: '10' }, 4000)]);
  await flow.ready;
  assert.equal(flow.receiver.frame().template, 'TIMER');
  const next = { ...card, version: 2 };
  assert.equal(await flow.apply([next], [], 2), 'applied');
  const frame = flow.receiver.frame();
  assert.equal(frame.template, undefined);
  assert.match(frame.body, /Hacer un dibujo/u);
  assert.doesNotMatch(frame.body, /Restan/u);
});

// Phase 18.7, defect found on the G2 with Official: a priority notice over a HUD without a pinned card was drawn as a
// bubble-only frame capped at three lines in Compacta and Ampliada (only Automática turned it into a full card), so the
// authorised detail added in 18.6A never appeared. It now follows the selected density like any other card.
async function priorityAlert(detail: 'compact' | 'expanded') {
  const receiver = new DailyHudReceiver(() => 0, true);
  receiver.setMode(detail);
  const base = { pin: null, primary: null, pages: [] as string[], mode: 'pinned' as const, queued: 0, design: undefined };
  receiver.syncPresentation({ ...base, arrival: 0, bubble: null, contexts: [] });
  await receiver.receive(JSON.stringify({ ...fixture, sequence: 1, cards: [] }), async () => {});
  receiver.syncPresentation({ ...base, arrival: 1, bubble: { id: rest.id, ticket: 1, remainingMs: 8000 }, contexts: [restActive] });
  receiver.redrawNext();
  await receiver.receive(JSON.stringify({ ...fixture, sequence: 2, cards: [rest] }), async () => {});
  return receiver;
}

test('18.7: a priority alert without a pinned card keeps the authorised detail in Compacta and Ampliada', async () => {
  const compact = await priorityAlert('compact');
  const small = compact.frame();
  assert.equal(small.body.split('\n')[0], 'Restan 0:42');
  assert.match(small.footer, /Abre Ampliada/u);
  assert.match(small.footer, /Toca para ocultar/u, 'it is still the dismissible priority alert');

  const wide = await priorityAlert('expanded');
  const pages = [wide.frame().body];
  while (wide.move(1)) pages.push(wide.frame().body);
  assert.equal(pages[0].split('\n')[0], 'Restan 0:42');
  const all = pages.join('\n');
  for (const word of ['Press banca', 'controlada', 'Rutina de prueba', '60 %']) assert.ok(all.includes(word), word);
  assert.match(wide.frame().footer, /Toca para ocultar/u);
});

// Phase 18.7, second defect seen on the G2 with Official: a notice without a contextual template (generic card) showed
// only the title and the collapsed text. Automática measured that short copy and never expanded, and Ampliada replaced
// the text with the expanded lines, so the fields of the expanded Android notification never appeared together.
const inbox = make({ TITLE: 'Descanso', TEXT: 'Restan 0:42 | Siguiente: Remo', TEXT_LINES: ['Serie 1/3 - 12 reps', 'Espalda recta'] });
async function genericFrames(detail: 'compact' | 'expanded' | 'auto') {
  const flow = receiverFor([inbox], [], undefined, detail);
  await flow.ready;
  const frames = [flow.receiver.frame()];
  while (flow.receiver.move(1)) frames.push(flow.receiver.frame());
  return frames;
}

test('18.7: a generic card keeps the collapsed text and the expanded fields in Ampliada and Automática', async () => {
  for (const detail of ['expanded', 'auto'] as const) {
    const frames = await genericFrames(detail);
    const all = frames.map(frame => frame.body).join('\n');
    assert.equal(frames[0].template, undefined, 'no contextual template: generic card');
    for (const text of ['Siguiente: Remo', 'Serie 1/3 - 12 reps', 'Espalda recta']) assert.ok(all.includes(text), `${detail}: ${text}`);
  }
  const [compact] = await genericFrames('compact');
  assert.match(compact.body, /Siguiente: Remo/u);
  // Compacta shows every field when it fits in its four lines, and otherwise points to Ampliada.
  assert.ok(/Espalda recta/u.test(compact.body) || /Abre Ampliada/u.test(compact.footer), 'Compacta shows or announces the expanded fields');
});

test('18.7: a generic card at L3 still never shows L4 expanded fields', async () => {
  // The parser refuses an L3 card that carries L4 fields at all, before any rendering.
  const leaking = make({ TITLE: 'Descanso', TEXT: 'Restan 0:42 | Siguiente: Remo', TEXT_LINES: ['Dato L4 privado'] }, 3);
  await assert.rejects(receiverFor([leaking], [], undefined, 'expanded').ready, /policy/u);
  const full = make({ TITLE: 'Descanso', TEXT: 'Restan 0:42 | Siguiente: Remo' }, 3);
  const { technical: _technical, ...rest3 } = full as ContentCard & { technical?: unknown };
  const l3 = { ...rest3, fields: { TITLE: full.fields.TITLE, BIG_TITLE: full.fields.BIG_TITLE, TEXT: full.fields.TEXT } } as ContentCard;
  const flow = receiverFor([l3], [], undefined, 'auto');
  await flow.ready;
  assert.match(flow.receiver.frame().body, /Siguiente: Remo/u);
});
