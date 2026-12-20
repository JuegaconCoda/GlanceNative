import test from 'node:test';
import assert from 'node:assert/strict';
import { contextualView, type HudContext } from '../src/context-hud';
import { setEnvironment } from '../src/i18n';
import { contextIconPixels } from '../src/hud-icons';
import { bare, card, corpusContexts } from './support/i18n-corpus';

/**
 * Phase 19E.3, cases E, F and G on the plugin side: imperial distances are shown exactly as Android sends them (never
 * converted), and the new English maneuvers have a label in both languages and an existing icon. Android's side of
 * the same cases is RecognitionCorpusTest; i18n-es-reference.test.ts pins what 0.1.19 did with them.
 */
const nav = (fields: HudContext['fields']): HudContext =>
  ({ id: card.id, version: card.version, template: 'NAVIGATION', state: 'NAVIGATING', fields, clockTtlMs: null });
const turn = (distance: string) => contextualView(bare, nav({ MANEUVER: 'turn', DIRECTION: 'right', DISTANCE: distance, INSTRUCTION: 'Turn right' }), false, true);
const inEnglish = <T>(run: () => T): T => { setEnvironment({ locale: 'en', clock: '24' }); try { return run(); } finally { setEnvironment({ locale: 'es' }); } };

test('case E: "In 500 ft, turn right" shows the distance as sent, with the right-turn icon, in both languages', () => {
  const item = corpusContexts['nav.en-ft'];
  const es = contextualView(bare, item, false, true)!, en = inEnglish(() => contextualView(bare, item, false, true))!;
  assert.deepEqual([es.icon, es.label, es.lines[0]], ['right', 'Gira a la derecha', '500 ft']);
  assert.deepEqual([en.icon, en.label, en.lines[0]], ['right', 'Turn right', '500 ft']);
  assert.equal(es.lines[1], 'In 500 ft, turn right', 'the instruction is notification content: never translated');
});

test('case F: every imperial form is shown unconverted; metric is unchanged', () => {
  for (const distance of ['500 ft', '500ft', '250 FT', '1 foot', '800 feet', '0.5 mi', '1 mile', '1.2 miles', '300 yd', '1 yard',
    '300 yards', '¼ mi', '½ mile', '1½ mi', '1,000 ft', '0,5 mi', '300 m', '1,2 km', '2 km'])
    assert.equal(turn(distance)?.lines[0], distance, distance);
});

test('case F negatives: look-alikes are not a distance (the turn is still drawn, without a distance line)', () => {
  for (const distance of ['5 min', '300 leagues', 'mi', '1.234 mi', '1,0000 ft', '500 fts', 'ft 500', '123456 ft', '¼¼ mi', '-5 ft']) {
    const view = turn(distance);
    assert.ok(view, distance);
    assert.ok(!view.lines.includes(distance), distance);
    assert.equal(view.lines[0], 'Turn right', distance);
  }
});

test('case G: exit, roundabout and merge get their own label and (19E.4) their own icon; a side is allowed, a heading is not', () => {
  const expected = { exit: ['Toma la salida', 'Take the exit'], roundabout: ['Rotonda', 'Roundabout'], merge: ['Incorpórate', 'Merge'] } as const;
  for (const [maneuver, [es, en]] of Object.entries(expected)) for (const direction of [undefined, 'left', 'right']) {
    const item = nav({ MANEUVER: maneuver, ...(direction && { DIRECTION: direction }), DISTANCE: '1 mi', INSTRUCTION: 'Synthetic', NEXT_POINT: 'Example City' });
    const view = contextualView(bare, item, true, true)!;
    assert.deepEqual([view.icon, view.label, view.lines[0], view.lines.at(-1)], [maneuver, es, '1 mi', 'Example City'], `${maneuver} ${direction}`);
    assert.equal(inEnglish(() => contextualView(bare, item, true, true))!.label, en);
    assert.equal(contextualView(bare, nav({ MANEUVER: maneuver, DIRECTION: 'north', INSTRUCTION: 'Synthetic' }), false, true), undefined);
  }
  // The existing maneuvers keep their icon and an unknown value keeps the generic card.
  for (const [item, icon] of [[corpusContexts['nav.straight'], 'straight'], [corpusContexts['nav.uturn'], 'uturn'],
    [corpusContexts['nav.walk'], 'straight'], [corpusContexts['nav.turn-left-m'], 'left']] as const)
    assert.equal(contextualView(bare, item, false, true)?.icon, icon);
  assert.equal(contextualView(bare, corpusContexts['nav.unknown-maneuver'], false, true), undefined);
});

test('19E.4: exit and merge on the left use their glyph mirrored; the right side, no side and roundabout do not', () => {
  for (const maneuver of ['exit', 'merge', 'roundabout']) for (const direction of [undefined, 'left', 'right']) {
    const item = nav({ MANEUVER: maneuver, ...(direction && { DIRECTION: direction }), INSTRUCTION: 'Synthetic' });
    const view = contextualView(bare, item, false, true)!;
    assert.equal(view.mirrored === true, maneuver !== 'roundabout' && direction === 'left', `${maneuver} ${direction}`);
  }
  const right = contextIconPixels('exit', 12), left = contextIconPixels('exit', 12, undefined, true);
  // Gray4 packs two pixels per byte: compare the unpacked rows, mirrored.
  const unpack = (bytes: Uint8Array) => Array.from({ length: 12 }, (_, y) => Array.from({ length: 12 }, (_, x) => (bytes[(y * 12 + x) >> 1] >> ((x & 1) ? 4 : 0)) & 15));
  assert.deepEqual(unpack(left), unpack(right).map(row => [...row].reverse()));
  assert.notDeepEqual(unpack(left), unpack(right));
  // A drawing from the HUD editor is never mirrored.
  const drawn = 'f'.repeat(6) + '0'.repeat(138);
  assert.deepEqual(unpack(contextIconPixels('exit', 12, drawn, true)), unpack(contextIconPixels('exit', 12, drawn)));
});

test('an imperial spelling in the text does not repeat the distance already shown', () => {
  const text = { access: 'ACCESSIBLE' as const, values: ['In 0.5 miles, turn left onto Example Ave'], truncated: false };
  const view = contextualView({ ...bare, fields: { ...bare.fields, TEXT: text } }, corpusContexts['nav.en-mi'], true, true)!;
  assert.deepEqual(view.lines.slice(0, 2), ['0.5 mi', 'In 0.5 mi, turn left onto Example Ave']);
  assert.ok(!view.lines.includes('In 0.5 miles, turn left onto Example Ave'));
});
