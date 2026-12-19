// SPDX-License-Identifier: GPL-3.0-only
/**
 * Persisted daily reception preference (`<namespace>.durable-preferences.v1`), extracted unchanged from daily.ts
 * in phase 18.5B-7. The stored value is exactly `{"auto":<boolean>,"hidden":<boolean>}`.
 *
 * Contract kept from the inline code: an empty value means "not stored"; anything longer than 128 characters, not
 * JSON, not an object, with keys other than exactly `auto` and `hidden` (any order) or with non-boolean values throws
 * `Error('preferences')`, which the caller treats as an unreadable preference. No migration, no defaults here.
 */
export interface DailyPreferences { auto: boolean; hidden: boolean }

export function parseDailyPreferences(raw: string): DailyPreferences | undefined {
  if (!raw) return undefined;
  if (raw.length > 128) throw new Error('preferences');
  const p: unknown = JSON.parse(raw);
  if (!p || typeof p !== 'object' || Object.keys(p).sort().join(',') !== 'auto,hidden' || typeof (p as {auto?: unknown}).auto !== 'boolean' || typeof (p as {hidden?: unknown}).hidden !== 'boolean') throw new Error('preferences');
  return { auto: (p as {auto: boolean}).auto, hidden: (p as {hidden: boolean}).hidden };
}

/** Same string the inline code wrote: `JSON.stringify({ auto, hidden })`, `auto` first. */
export function serializeDailyPreferences(auto: boolean, hidden: boolean): string {
  return JSON.stringify({ auto, hidden });
}
