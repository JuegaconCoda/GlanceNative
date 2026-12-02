import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { hudContainers, hudMotionSteps, type HudFrame } from '../src/daily-hud';
import { parseHudDesign, type HudLayout } from '../src/hud-design';
import { placeHud, placementIssues, validPlacement, type HudLayoutV2 } from '../src/hud-placement';

/** 19B.1A: free placement of title, clock, battery group, icon and text block. Synthetic data only. */
const cases = JSON.parse(readFileSync(new URL('./fixtures/placement-cases.json', import.meta.url), 'utf8')) as
  { name: string; layout: number[]; captioned: boolean; pinned: boolean; placed: unknown; issues: unknown; valid: boolean }[];
const v2 = (...anchors: number[]) => [84, 96, 464, 118, 26, 68, 48, 1, 4, ...anchors] as unknown as HudLayoutV2;
const frame = (layout?: HudLayout, extra: Partial<HudFrame> = {}): HudFrame => ({ mode: 'compact', header: 'org.example.chat', body: 'Hola\nQue tal',
  footer: '', hasContent: true, clock: '12:45', template: 'MESSAGE', contextLabel: 'Mensajes', battery: [{ label: 'G', filled: 3 }], layout, ...extra });
const region = (regions: { containerID: number; xPosition: number; yPosition: number; width: number }[], id: number) => regions.find(item => item.containerID === id)!;

test('the shared geometry fixture matches the plugin model exactly (the Android model reads the same file)', () => {
  assert.ok(cases.length >= 12);
  for (const item of cases) {
    const layout = item.layout as unknown as HudLayoutV2;
    assert.deepEqual(placeHud(layout, item.pinned), item.placed, item.name);
    assert.deepEqual(placementIssues(layout, item.captioned), item.issues, item.name);
    assert.equal(validPlacement(item.layout, item.captioned), item.valid, item.name);
  }
});

test('without anchors every container keeps the original geometry (v1 layouts and no design)', () => {
  for (const layout of [undefined, [84, 96, 464, 118, 26, 68, 48, 1, 4] as unknown as HudLayout]) {
    const regions = hudContainers(frame(layout), true, false, true);
    assert.deepEqual([region(regions, 1).xPosition, region(regions, 1).yPosition, region(regions, 1).width], [22, 8, 408]);
    assert.deepEqual([region(regions, 4).xPosition, region(regions, 4).yPosition], [434, 8]);
    assert.deepEqual([region(regions, 8).yPosition, region(regions, 9).xPosition, region(regions, 9).yPosition], [62, 310, 228]);
  }
});

test('a v2 layout moves the clock, the title, the caption with the text block and the battery group as one unit', () => {
  const layout = v2(150, 240, 10, 8, 300, 14);
  const regions = hudContainers(frame(layout), true, false, true);
  assert.deepEqual([region(regions, 1).xPosition, region(regions, 1).yPosition, region(regions, 1).width], [150, 240, 408]);
  assert.deepEqual([region(regions, 4).xPosition, region(regions, 4).yPosition], [10, 8]);
  assert.deepEqual([region(regions, 2).xPosition, region(regions, 2).yPosition], [84, 96]);
  assert.deepEqual([region(regions, 8).xPosition, region(regions, 8).yPosition, region(regions, 8).width], [84, 62, 464]);
  // Text fallback of the battery group: same right edge as the image, 9 px higher.
  assert.deepEqual([region(regions, 9).xPosition, region(regions, 9).yPosition], [180, 5]);
  // A pinned card keeps the pin on the left of the moved title.
  const pinned = hudContainers(frame(layout, { pinned: true }), true, true, true);
  assert.deepEqual([region(pinned, 1).xPosition, region(pinned, 1).width], [172, 386]);
  assert.deepEqual(placeHud(layout, true).pin, { x: 150, y: 249, w: 20, h: 20 });
});

test('motion steps change only content and brightness, so moved elements stay put during an animation', () => {
  const layout = v2(22, 8, 10, 8, 300, 14), next = frame(layout, { notice: { id: 'b', version: 1 }, bubble: '+ Chat · Hola' });
  const base = hudContainers(next, true, true, true);
  for (const kind of ['fade', 'next', 'bubble', 'down', 'up'] as const) for (const step of hudMotionSteps(frame(layout), next, kind)) {
    const animated = hudContainers(next, true, true, true, step);
    assert.deepEqual(animated.map(({ xPosition, yPosition, width, height }) => [xPosition, yPosition, width, height]),
      base.map(({ xPosition, yPosition, width, height }) => [xPosition, yPosition, width, height]), kind);
  }
});

test('design v2 is parsed per category: the caption counts only for contextual templates, bad anchors reject the design', () => {
  const generic = [84, 20, 464, 160, 18, 60, 36, 1, 3, 22, 186, 434, 186, 430, 100];
  assert.ok(parseHudDesign({ v: 2, layouts: { GENERIC: generic }, icons: {} }, true), 'GENERIC never draws the caption');
  assert.equal(parseHudDesign({ v: 2, layouts: { MESSAGE: generic }, icons: {} }, true), undefined, 'a caption above the HUD');
  assert.equal(parseHudDesign({ v: 2, layouts: { GENERIC: generic }, icons: {} }, false), undefined, 'v2 needs protocol 11');
  const mixed = parseHudDesign({ v: 2, layouts: { GENERIC: [84, 96, 464, 118, 26, 68, 48, 1, 4], REST: v2(22, 8, 434, 8, 300, 14) }, icons: {} }, true);
  assert.equal(mixed?.layouts.GENERIC?.length, 9, 'a template without anchors keeps the default positions');
  assert.equal(mixed?.layouts.REST?.length, 15);
  for (const bad of [v2(22, 8, 10, 8, 300, 14.5), v2(-2, 8, 10, 8, 300, 14), v2(22, 8, 10, 8, 300, 270), [...v2(22, 8, 10, 8, 300, 14), 0]])
    assert.equal(parseHudDesign({ v: 2, layouts: { REST: bad }, icons: {} }, true), undefined, String(bad));
});
