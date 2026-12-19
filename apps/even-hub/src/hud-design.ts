// SPDX-License-Identifier: GPL-3.0-only
import catalog from '../../android/app/src/main/assets/presentation/hud.json';
import type { ContextIcon, TemplateId } from './context-hud';
import { validPlacement, type HudLayoutV1, type HudLayoutV2 } from './hud-placement';

export type DesignCategory = TemplateId | 'GENERIC';
/** v1 (9 values, Fase 16) or v2 (15 values with the free-placement anchors, 19B.1A). */
export type HudLayout = HudLayoutV1 | HudLayoutV2;
export interface HudDesign {
  /** 1, 2 or 3 (19B.1A.1: adds the General master layout). */
  readonly version: number;
  /**
   * Layout of the "General → Original" template, which every category without its own template inherits (design v3).
   * Undefined means the original HUD positions.
   */
  readonly master?: HudLayout;
  /** Only the categories that use their own template (in v1/v2 Android sends every category already resolved). */
  readonly layouts: Partial<Record<DesignCategory, HudLayout>>;
  readonly icons: Readonly<Record<string, string>>;
  readonly fingerprint: string;
}

const record = (value: unknown): value is Record<string, unknown> =>
  !!value && typeof value === 'object' && !Array.isArray(value);

export function validLayout(value: unknown): value is HudLayout {
  if (!Array.isArray(value) || value.length !== 9 || !value.every(Number.isInteger)) return false;
  const [x, y, width, height, ix, iy, size, caption, brightness] = value;
  const [left, top, right, bottom, minWidth, minHeight] = catalog.body;
  const [iconLeft, iconTop, iconRight, iconBottom] = catalog.icon;
  return x >= left && y >= top && width >= minWidth && height >= minHeight && x + width <= right && y + height <= bottom &&
    ix >= iconLeft && iy >= iconTop && catalog.sizes.includes(size) && ix + size <= iconRight && iy + size <= iconBottom &&
    (caption === 0 || caption === 1) && brightness >= 2 && brightness <= 4;
}

/**
 * Visual preferences are optional. A bad design must never block the signed notification. Design v1 travels in
 * protocol 10; v2 (free placement) only in protocol 11; v3 (v2 + the General master layout) only in protocol 12, so an
 * older plugin never receives fields it cannot draw.
 */
export function parseHudDesign(value: unknown, placement = false, master = false): HudDesign | undefined {
  if (!record(value)) return;
  const v3 = master && value.v === 3;
  if (Object.keys(value).sort().join(',') !== (v3 ? 'icons,layouts,master,v' : 'icons,layouts,v') ||
      !(value.v === 1 || placement && value.v === 2 || v3) || !record(value.layouts) || !record(value.icons)) return;
  // The master applies to every category, so it must be readable with the contextual caption too.
  const base = v3 && value.master !== null ? value.master : undefined;
  if (v3 && value.master !== null && !(validLayout(base) || Array.isArray(base) && validPlacement(base, true))) return;
  const layouts: HudDesign['layouts'] = {}, icons: Record<string, string> = {};
  if (Object.keys(value.layouts).length > catalog.categories.length || Object.keys(value.icons).length > 12) return;
  for (const [category, layout] of Object.entries(value.layouts).sort()) {
    if (!catalog.categories.includes(category)) return;
    if (!(validLayout(layout) || value.v !== 1 && Array.isArray(layout) && validPlacement(layout, category !== 'GENERIC'))) return;
    layouts[category as DesignCategory] = layout;
  }
  for (const [slot, pixels] of Object.entries(value.icons).sort()) {
    const [category, icon, ...extra] = slot.split('/');
    if (extra.length || !catalog.categories.includes(category) || !Object.hasOwn(catalog.glyphs, icon) ||
        typeof pixels !== 'string' || !/^[0-9a-f]{144}$/.test(pixels)) return;
    icons[slot] = pixels;
  }
  const masterLayout = base as HudLayout | undefined;
  return { version: value.v as number, ...masterLayout ? { master: masterLayout } : {}, layouts, icons,
    fingerprint: JSON.stringify([value.v, masterLayout ?? null, layouts, icons]) };
}

/**
 * The one place that decides which layout a notification uses (19B.1A.1): the template of its category when the user
 * chose one, otherwise the General → Original master. The classification of the content (MESSAGE, TRANSIT, ...) only
 * picks the category; it never brings back the original positions on its own.
 */
export function layoutFor(design: HudDesign | undefined, category: DesignCategory, official?: ContextIcon) {
  return { layout: design?.layouts[category] ?? design?.master, pixels: official ? design?.icons[`${category}/${official}`] : undefined };
}

/** Layout of the HUD without a card (clock and batteries): the master; older designs only had the GENERIC entry. */
export function baseLayout(design: HudDesign | undefined): HudLayout | undefined {
  return design && (design.version >= 3 ? design.master : design.layouts.GENERIC);
}

export function layoutCapacity(layout: HudLayout) {
  return { columns: Math.max(14, Math.min(34, Math.floor((layout[2] - 20) / 15))), lines: Math.max(2, Math.min(4, Math.floor((layout[3] - 16) / 28))) };
}
