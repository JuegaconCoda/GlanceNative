import { test } from 'node:test';
import assert from 'node:assert/strict';
import catalog from '../../android/app/src/main/assets/presentation/hud.json';
import { parseHudDesign, validLayout, layoutFor } from '../src/hud-design';
import { contextIconPixels } from '../src/hud-icons';
import { DailyHudReceiver, hudContainers, type HudFrame } from '../src/daily-hud';
import fixture from './fixtures/context-hud-created.json';

const pixels = 'a' + '0'.repeat(143);

test('editor geometry uses the shared G2 contract and leaves input and safe regions intact', () => {
  const layout = [130, 104, 390, 100, 18, 64, 24, 0, 3];
  assert.ok(validLayout(layout));
  for (const value of [catalog.defaults, [84, 96, 240, 82, 18, 50, 24, 1, 2]]) assert.ok(validLayout(value));
  for (const invalid of [
    [83, 96, 464, 118, 26, 68, 48, 1, 4], [84, 95, 464, 118, 26, 68, 48, 1, 4],
    [84, 96, 477, 118, 26, 68, 48, 1, 4], [84, 96, 464, 131, 26, 68, 48, 1, 4],
    [84, 96, 464, 118, 26, 68, 20, 1, 4], [84, 96, 464, 118, 35, 68, 48, 1, 4],
  ]) assert.equal(validLayout(invalid), false);
  const frame: HudFrame = { mode: 'compact', header: 'Ejemplo', body: 'Gira a la derecha', footer: '1/2 Toca',
    template: 'NAVIGATION', layout, hasContent: true, pinned: true };
  const regions = hudContainers(frame, true, true, true);
  const body = regions.find(item => item.containerID === 2)!;
  assert.deepEqual([body.xPosition, body.yPosition, body.width, body.height, body.textColor], [130, 104, 390, 100, 3]);
  assert.equal(regions.filter(item => item.isEventCapture).length, 1);
  assert.equal(regions.some(item => item.containerID === 8), false);
  assert.equal(regions.find(item => item.containerID === 3)?.content, '1/2 Toca');
});

test('custom design applies by notice category and exact glyph, with no path or text binding', () => {
  const valid = { v: 1, layouts: { NAVIGATION: catalog.defaults }, icons: { 'NAVIGATION/right': pixels } };
  const design = parseHudDesign(valid)!;
  assert.equal(layoutFor(design, 'NAVIGATION', 'right').pixels, pixels);
  assert.equal(layoutFor(design, 'NAVIGATION', 'left').pixels, undefined);
  assert.deepEqual(layoutFor(design, 'CALL', 'right'), { pixels: undefined, layout: undefined });
  for (const invalid of [{ ...valid, v: 2 }, { ...valid, layouts: { CALL: { source: 'notification.text' } } },
    { ...valid, icons: { 'NAVIGATION/../icon': pixels } }, { ...valid, icons: { 'NAVIGATION/right': 'f'.repeat(145) } }]) {
    assert.equal(parseHudDesign(invalid), undefined);
  }
});

test('a 12 by 12 icon uses stable nearest-neighbor Gray4 pixels at every offered size', () => {
  const original = contextIconPixels('right');
  for (const size of [24, 36, 48]) {
    const scaled = contextIconPixels('right', size, pixels);
    assert.equal(scaled.length, size * size / 2);
    assert.equal(scaled[0], 0xaa);
    assert.equal(scaled.at(-1), 0);
    assert.strictEqual(scaled, contextIconPixels('right', size, pixels));
  }
  assert.strictEqual(original, contextIconPixels('right'));
  assert.notDeepEqual(original, contextIconPixels('right', 48, pixels));
});

test('navigation keeps its layout through a new design and still changes to the current maneuver', async () => {
  const receiver = new DailyHudReceiver();
  const card = fixture.cards[0];
  const design = parseHudDesign({ v: 1, layouts: { NAVIGATION: [96, 96, 450, 129, 18, 56, 36, 1, 4] },
    icons: { 'NAVIGATION/right': pixels } });
  const project = async (sequence: number, direction: 'right' | 'left', custom = true, id = card.id) => {
    receiver.syncPresentation({ pin: id, primary: id, pages: [id], mode: 'pinned', queued: 0, arrival: 0, bubble: null,
      design: custom ? design : undefined,
      contexts: [{ id, version: sequence, template: 'NAVIGATION', state: 'NAVIGATING',
        fields: { MANEUVER: 'turn', DIRECTION: direction, INSTRUCTION: direction === 'right' ? 'Gira a la derecha' : 'Gira a la izquierda' }, clockTtlMs: null }] });
    await receiver.receive(JSON.stringify({ ...fixture, sequence, cards: [{ ...card, id, version: sequence }] }), async () => {});
    return receiver.frame();
  };
  const first = await project(1, 'right');
  assert.equal(first.layout?.[0], 96);
  assert.equal(first.iconPixels, pixels);
  const revised = await project(2, 'left', false);
  assert.equal(revised.layout?.[0], 96);
  assert.equal(revised.contextIcon, 'left');
  assert.match(revised.body, /izquierda/);
  assert.equal(revised.iconPixels, undefined);
  const next = await project(3, 'left', false, 'n-002');
  assert.equal(next.layout, undefined);
});

test('19D.1.2: "Sigue recto" has no stray pixels in the shared glyph or in what is drawn on the G2', () => {
  const rows = catalog.glyphs.straight.map(row => Array.from({ length: 12 }, (_, x) => (row & (1 << (11 - x))) ? '#' : '.').join(''));
  assert.deepEqual(rows, ['.....##.....', '....####....', '...######...', '..########..', '.##########.',
    '.....##.....', '.....##.....', '.....##.....', '.....##.....', '.....##.....', '.....##.....', '............']);
  // The 48 x 48 bitmap sent to the glasses is the same matrix scaled by 4 (two gray pixels per byte, left first).
  const bytes = contextIconPixels('straight', 48);
  const lit = (x: number, y: number) => ((x % 2 ? bytes[(y * 48 + x) >> 1] & 15 : bytes[(y * 48 + x) >> 1] >> 4)) !== 0;
  for (let y = 20; y < 24; y++) {
    for (let x = 0; x < 48; x++) assert.equal(lit(x, y), x >= 20 && x < 28, `row 6 of the glyph, pixel ${x},${y}`);
  }
});
