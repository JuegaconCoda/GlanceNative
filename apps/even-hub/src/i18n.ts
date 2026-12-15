/**
 * Phase 19E.1: language and clock format of the plugin (docs/i18n-plan.md §D, docs/i18n-guide.md).
 *
 * Only two languages exist. Android 0.9.3+ sends the app language and its 12/24 h setting in protocol 13
 * (`presentation.locale`, `presentation.clock`); the plugin keeps the last values it received. Before that, or with an
 * Android app that only speaks protocol 12 or older, the language comes from §D.4 (stored value, then the optional
 * `getDeviceInfo().locale`, then `navigator.language`, then Spanish) and the clock keeps the 0.9.x behaviour: the
 * format of Even App's WebView (§D.5).
 *
 * In 19E.1 only the clock uses the language; the text tables are intentionally empty until 19E.3.
 */
export type Locale = 'es' | 'en';
export type ClockFormat = '12' | '24';
export interface PresentationEnvironment { locale: Locale; clock: ClockFormat }

/** `en*` is English; any other language is Spanish, the language of every release before 19E (§D.4 rule). */
export function matchLocale(tag: unknown): Locale | undefined {
  if (typeof tag !== 'string') return undefined;
  const language = /^\s*([a-z]{2,3})(?:[-_]|\s*$)/i.exec(tag)?.[1]?.toLowerCase();
  return language ? (language === 'en' ? 'en' : 'es') : undefined;
}

/** §D.4: last value from Android, then the host's device locale (not declared by SDK 0.0.16), then the WebView, then Spanish. */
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

/** Text tables for 19E.3. Keys are added there; a missing English entry falls back to Spanish, then to the key. */
const tables: Record<Locale, Readonly<Record<string, string>>> = { es: {}, en: {} };

let current: { locale: Locale; clock?: ClockFormat } = { locale: 'es' };

/** What the HUD uses now. `clock` is undefined until a protocol 13 Android (or its stored value) provides it. */
export function currentEnvironment(): Readonly<{ locale: Locale; clock?: ClockFormat }> { return current; }

/** Returns true when something visible (today, only the clock) changes. */
export function setEnvironment(next: { locale: Locale; clock?: ClockFormat }): boolean {
  const changed = next.locale !== current.locale || next.clock !== current.clock;
  current = { locale: next.locale, ...(next.clock && { clock: next.clock }) };
  return changed;
}

export function t(key: string): string {
  return tables[current.locale][key] ?? tables.es[key] ?? key;
}
