// SPDX-License-Identifier: GPL-3.0-only
import type { StringKey } from './strings';

/**
 * Phase 19E.3: static texts of the phone page in the current language.
 *
 * daily.html marks each fixed text with `data-i18n="<key>"` (its text) or `data-i18n-aria="<key>"` (its aria-label). The
 * Spanish in the HTML is the 0.1.19 text and equals the `es` table (tested), so in Spanish nothing needs to run. Only the
 * element's own non-empty text node changes: child controls (the checkbox inside its label, the address <span> of the
 * Official download note) are left alone, and so are the leading and trailing spaces around the text. Elements whose text
 * daily.ts rewrites at run time (preview, device, next step, diagnostics) carry no attribute.
 */
export interface TextNodeLike { nodeType: number; nodeValue: string | null }
export interface LocalizableElement {
  readonly childNodes: ArrayLike<TextNodeLike | unknown>;
  getAttribute(name: string): string | null;
  setAttribute(name: string, value: string): void;
}
export interface LocalizableRoot { querySelectorAll(selector: string): ArrayLike<LocalizableElement> }

const TEXT_NODE = 3;

/** Applies [translate] to every marked element of [root]. Returns how many texts were set (for the tests). */
export function localizePage(root: LocalizableRoot, translate: (key: StringKey) => string): number {
  let changed = 0;
  for (const element of Array.from(root.querySelectorAll('[data-i18n]'))) {
    const node = Array.from(element.childNodes).find((child): child is TextNodeLike =>
      !!child && (child as TextNodeLike).nodeType === TEXT_NODE && !!(child as TextNodeLike).nodeValue?.trim());
    if (!node) continue;
    const old = node.nodeValue ?? '';
    const next = old.match(/^\s*/)![0] + translate(element.getAttribute('data-i18n') as StringKey).trim() + old.match(/\s*$/)![0];
    if (next !== old) { node.nodeValue = next; changed++; }
  }
  for (const element of Array.from(root.querySelectorAll('[data-i18n-aria]'))) {
    const next = translate(element.getAttribute('data-i18n-aria') as StringKey);
    if (element.getAttribute('aria-label') !== next) { element.setAttribute('aria-label', next); changed++; }
  }
  return changed;
}
