// SPDX-License-Identifier: GPL-3.0-only
import catalog from '../../android/app/src/main/assets/presentation/hud.json';

/**
 * 19B.1A: free placement of the HUD elements (design v2). The SDK positions every container by absolute integer
 * coordinates on the 576 × 288 canvas (text: any size; images: 20-288 × 20-144; up to 8 text + 4 image containers), so
 * the five elements can really move. Geometry changes need a page rebuild, which the HUD already does for every new
 * card, density or layout; a static position costs nothing extra.
 *
 * A v2 layout is the v1 layout (9 values) plus six anchors:
 *   [bodyX, bodyY, bodyW, bodyH, iconX, iconY, iconSize, caption, brightness, titleX, titleY, clockX, clockY, powerX, powerY]
 * The Android editor applies the same rules (HudPlacement.kt) and a shared fixture keeps both sides identical.
 */
export type HudLayoutV1 = readonly [number, number, number, number, number, number, number, number, number];
export type HudLayoutV2 = readonly [number, number, number, number, number, number, number, number, number,
  number, number, number, number, number, number];
export interface Rect { x: number; y: number; w: number; h: number }
export interface PlacedHud {
  title: Rect; pin: Rect; titleInset: number; clock: Rect; power: Rect; powerText: Rect; body: Rect; caption: Rect; icon: Rect;
}

const [W, H] = catalog.screen;
const p = catalog.placement;
const [TITLE_MIN, TITLE_MAX, TITLE_H, PIN_INSET, PIN_DY, PIN_SIZE] = p.head;
const [CLOCK_W, CLOCK_H] = p.clock;
const [POWER_W, POWER_H, POWER_TEXT_W, POWER_TEXT_H, POWER_TEXT_DX, POWER_TEXT_DY, POWER_MAX_Y] = p.power;
const [BODY_MIN_W, BODY_MIN_H, CAPTION_H] = p.freeBody;
const [FOOT_X, FOOT_COMPACT_Y, FOOT_EXPANDED_Y, FOOT_W, FOOT_H] = p.foot;

export const placementStep = p.step;
export const placementDefaults = p.defaults as readonly number[];
export const hasPlacement = (layout?: readonly number[]): layout is HudLayoutV2 => layout?.length === 15;

/** Width of the title container: as wide as the original header, never past the right edge. */
export const titleWidth = (x: number) => Math.min(TITLE_MAX, W - x);

/** Every rectangle of a v2 layout, in HUD pixels. Pure and deterministic (shared with Android through the fixture). */
export function placeHud(layout: HudLayoutV2, pinned: boolean): PlacedHud {
  const [x, y, w, h, ix, iy, size, , , tx, ty, cx, cy, px, py] = layout;
  const inset = pinned ? PIN_INSET : 0;
  return {
    title: { x: tx + inset, y: ty, w: titleWidth(tx) - inset, h: TITLE_H },
    pin: { x: tx, y: ty + PIN_DY, w: PIN_SIZE, h: PIN_SIZE },
    titleInset: inset,
    clock: { x: cx, y: cy, w: CLOCK_W, h: CLOCK_H },
    power: { x: px, y: py, w: POWER_W, h: POWER_H },
    powerText: { x: Math.max(0, px - POWER_TEXT_DX), y: py - POWER_TEXT_DY, w: POWER_TEXT_W, h: POWER_TEXT_H },
    body: { x, y, w, h },
    caption: { x, y: y - CAPTION_H, w, h: CAPTION_H },
    icon: { x: ix, y: iy, w: size, h: size },
  };
}

export const footRect = (expanded: boolean): Rect => ({ x: FOOT_X, y: expanded ? FOOT_EXPANDED_Y : FOOT_COMPACT_Y, w: FOOT_W, h: FOOT_H });

const inside = (r: Rect) => r.x >= 0 && r.y >= 0 && r.x + r.w <= W && r.y + r.h <= H;
const overlap = (a: Rect, b: Rect) =>
  Math.min(a.x + a.w, b.x + b.w) - Math.max(a.x, b.x) > p.tolerance && Math.min(a.y + a.h, b.y + b.h) - Math.max(a.y, b.y) > p.tolerance;

export type PlacementIssue = { kind: 'bounds' | 'conflict' | 'covered'; elements: string[] };

/**
 * Problems of a v2 layout. 'bounds' and 'conflict' (two texts drawn over each other, so neither can be read) make the
 * layout invalid; 'covered' (an image over a text or another image) is allowed but reported by the editor.
 */
export function placementIssues(layout: HudLayoutV2, captioned: boolean): PlacementIssue[] {
  const [, , w, h, , , size, caption, , tx, , , , , py] = layout;
  const placed = placeHud(layout, false);
  const issues: PlacementIssue[] = [];
  const bounds = (name: string, ok: boolean) => { if (!ok) issues.push({ kind: 'bounds', elements: [name] }); };
  bounds('text', w >= BODY_MIN_W && h >= BODY_MIN_H && inside(placed.body) && (!captioned || !caption || placed.caption.y >= 0));
  bounds('icon', catalog.sizes.includes(size) && inside(placed.icon));
  bounds('title', titleWidth(tx) >= TITLE_MIN && inside({ ...placed.title, w: titleWidth(tx) }) && inside(placed.pin));
  bounds('clock', inside(placed.clock));
  bounds('battery', inside(placed.power) && py >= POWER_TEXT_DY && py <= POWER_MAX_Y && inside(placed.powerText));
  for (const expanded of [false, true]) {
    const texts: [string, Rect][] = [['title', placed.title], ['text', placed.body], ['clock', placed.clock], ['footer', footRect(expanded)]];
    if (captioned && caption) texts.push(['caption', placed.caption]);
    for (let a = 0; a < texts.length; a++) for (let b = a + 1; b < texts.length; b++) {
      const pair = [texts[a][0], texts[b][0]];
      if (overlap(texts[a][1], texts[b][1]) && !issues.some(issue => issue.kind === 'conflict' && issue.elements.join() === pair.join()))
        issues.push({ kind: 'conflict', elements: pair });
    }
    const images: [string, Rect][] = [['icon', placed.icon], ['battery', placed.power]];
    for (const [image, rect] of images) for (const [other, area] of [...texts, ...images]) {
      const pair = [image, other];
      if (image !== other && overlap(rect, area) && !issues.some(issue => issue.elements.join() === pair.join() || issue.elements.join() === [other, image].join()))
        issues.push({ kind: 'covered', elements: pair });
    }
  }
  return issues;
}

/** A v2 layout the plugin will draw: integers, inside the HUD and without unreadable text overlaps. */
export function validPlacement(layout: readonly number[], captioned: boolean): layout is HudLayoutV2 {
  if (!hasPlacement(layout) || !layout.every(Number.isInteger)) return false;
  const brightness = layout[8], caption = layout[7];
  if (caption !== 0 && caption !== 1 || brightness < 2 || brightness > 4) return false;
  return !placementIssues(layout, captioned).some(issue => issue.kind !== 'covered');
}
