// SPDX-License-Identifier: GPL-3.0-only
/**
 * Phase 19E.1: language and clock format of the plugin.
 *
 * Only two languages exist. Android 0.9.3+ sends the app language and its 12/24 h setting in protocol 13
 * (`presentation.locale`, `presentation.clock`); the plugin keeps the last values it received. Before that, or with an
 * Android app that only speaks protocol 12 or older, the language comes from the detection order (stored value, then the optional
 * `getDeviceInfo().locale`, then `navigator.language`, then Spanish) and the clock keeps the 0.9.x behaviour: the
 * format of Even App's WebView.
 *
 * Since 19E.3 the language also chooses the text tables of strings.ts (page and glasses).
 */
import { es, en, type StringKey } from './strings';

export type Locale = 'es' | 'en';
export type ClockFormat = '12' | '24';
export interface PresentationEnvironment { locale: Locale; clock: ClockFormat }

/** `en*` is English; any other language is Spanish, the language of every release before 19E. */
export function matchLocale(tag: unknown): Locale | undefined {
  if (typeof tag !== 'string') return undefined;
  const language = /^\s*([a-z]{2,3})(?:[-_]|\s*$)/i.exec(tag)?.[1]?.toLowerCase();
  return language ? (language === 'en' ? 'en' : 'es') : undefined;
}

/** Detection order: last value from Android, then the host's device locale (not declared by SDK 0.0.16), then the WebView, then Spanish. */
export function detectLocale(stored?: Locale, deviceLocale?: unknown, navigatorLanguage?: unknown): Locale {
  return stored ?? matchLocale(deviceLocale) ?? matchLocale(navigatorLanguage) ?? 'es';
}

/** Exactly `{"clock":"12"|"24","locale":"es"|"en"}`; anything else (or more than 64 characters) is unreadable. */
export function parseStoredEnvironment(raw: string): PresentationEnvironment | undefined {
  if (!raw || raw.length > 64) return undefined;
  try {
    const value: unknown = JSON.parse(raw);
    if (!value || typeof value !== 'object' || Array.isArray(value) || Object.keys(value).sort().join(',') !== 'clock,locale') return undefined;
    const { locale, clock } = value as Record<string, unknown>;
    return (locale === 'es' || locale === 'en') && (clock === '12' || clock === '24') ? { locale, clock } : undefined;
  } catch { return undefined; }
}
export function serializeEnvironment(value: PresentationEnvironment): string {
  return JSON.stringify({ clock: value.clock, locale: value.locale });
}

const pad = (value: number) => String(value).padStart(2, '0');
/**
 * Clock of the glasses. With a known format it never depends on the WebView, and uses plain ASCII spaces (the G2
 * font): 24 h `14:03` (Spanish `0:03`, English `00:03`, as Android shows them); 12 h English `2:03 PM`, Spanish `2:03 p. m.`.
 * Without a format (Android 0.9.x) it is exactly the 0.9.x output.
 */
export function formatClock(date: Date, environment?: Partial<PresentationEnvironment>): string {
  if (!environment?.clock) return date.toLocaleTimeString(undefined, { hour: 'numeric', minute: '2-digit' });
  const hours = date.getHours(), minutes = pad(date.getMinutes());
  const english = environment.locale === 'en';
  if (environment.clock === '24') return `${english ? pad(hours) : hours}:${minutes}`;
  const hour12 = hours % 12 || 12, morning = hours < 12;
  return english ? `${hour12}:${minutes} ${morning ? 'AM' : 'PM'}` : `${hour12}:${minutes} ${morning ? 'a. m.' : 'p. m.'}`;
}

/** 19E.3: the text tables (strings.ts). Both have the same keys; `es` is the 0.1.19 text, character for character. */
const tables: Record<Locale, Readonly<Record<StringKey, string>>> = { es, en };

let current: { locale: Locale; clock?: ClockFormat } = { locale: 'es' };

/** What the HUD uses now. `clock` is undefined until a protocol 13 Android (or its stored value) provides it. */
export function currentEnvironment(): Readonly<{ locale: Locale; clock?: ClockFormat }> { return current; }

/** Returns true when something visible (today, only the clock) changes. */
export function setEnvironment(next: { locale: Locale; clock?: ClockFormat }): boolean {
  const changed = next.locale !== current.locale || next.clock !== current.clock;
  current = { locale: next.locale, ...(next.clock && { clock: next.clock }) };
  return changed;
}

export type TextParams = Readonly<Record<string, string | number>>;
const fill = (text: string, params?: TextParams) =>
  params ? text.replace(/\{(\w+)\}/g, (whole, name: string) => Object.hasOwn(params, name) ? String(params[name]) : whole) : text;

/** Text of [key] in the current language; `{name}` is replaced by params.name. */
export function t(key: StringKey, params?: TextParams): string {
  return fill(tables[current.locale][key] ?? tables.es[key], params);
}

/** Plural pair `<base>_one` / `<base>_other`, chosen with the language's rule; `{count}` is the number. */
export function tn(base: PluralBase, count: number, params?: TextParams): string {
  const form = new Intl.PluralRules(current.locale).select(count) === 'one' ? 'one' : 'other';
  return t(`${base}_${form}` as StringKey, { count, ...params });
}
type PluralBase = StringKey extends infer K ? K extends `${infer B}_one` ? B : never : never;
