// SPDX-License-Identifier: GPL-3.0-only
import { SnapshotReceiver } from './notification-sync-model';

export const CONTENT_BUILD = 'EI-F8B-UNIVERSAL-01';
export const CONTENT_SESSION_MS = 600_000;
export const HABITUAL_LIMITS = { maxSequence: 2_000_000_000, maxReceivedMs: Number.MAX_SAFE_INTEGER } as const;
export const EXTENDED_HABITUAL_LIMITS = { ...HABITUAL_LIMITS, maxPackageLength: 223, platformSource: true } as const;
export const CONTENT_FIELDS = ['TITLE', 'TEXT', 'BIG_TEXT', 'TEXT_LINES', 'SUB_TEXT', 'SUMMARY', 'BIG_TITLE', 'INFO'] as const;
type Field = typeof CONTENT_FIELDS[number];
export interface FieldValue { access: string; values: string[]; truncated: boolean }
export interface ContentCard {
  app: string; source: string; id: string; version: number; kind: 'created' | 'updated' | 'removed';
  receivedMs: number; level: 1 | 2 | 3 | 4; fields: Partial<Record<Field, FieldValue>>;
  context?: string; state?: string; confidence?: string; reason?: string;
  advanced?: { version: 1; texts: { origin: string; role: 'TITLE' | 'MESSAGE' | 'VISUAL'; text: string }[] };
  structured?: Record<string, { value: string; fields: Field[]; evidence: string }>;
  technical?: { category: string | null; channel: string | null; importance: number | null; ongoing: boolean | null;
    chronometer: boolean | null; countdown: boolean | null; referenceOffsetMs: number | null; remainingAtReceiptMs: number | null;
    timeoutMs: number | null; flags: number | null; postedAgeMs: number | null; actions: { index: number; semantic: number | null }[]; actionsTruncated: boolean };
}
export interface ContentSnapshot { build: typeof CONTENT_BUILD; session: string; sequence: number; cards: ContentCard[] }
const record = (v: unknown): v is Record<string, unknown> => !!v && typeof v === 'object' && !Array.isArray(v);
function keys(v: Record<string, unknown>, expected: string[]): boolean { return Object.keys(v).sort().join(',') === [...expected].sort().join(','); }
const integer = (v: unknown, min: number, max: number): v is number => Number.isSafeInteger(v) && (v as number) >= min && (v as number) <= max;
const bool = (v: unknown) => v === null || typeof v === 'boolean';
const nullableInt = (v: unknown, min: number, max: number) => v === null || integer(v, min, max);
const permitted = (level: number): Field[] => CONTENT_FIELDS.filter(f => level === 4 || level >= 2 && ['TITLE', 'BIG_TITLE'].includes(f) || level === 3 && f === 'TEXT');
const access = ['NOT_READ_REMOVAL', 'ABSENT', 'NULL_VALUE', 'EMPTY', 'ACCESSIBLE', 'INVALID_TYPE', 'UNREADABLE', 'REDACTED_BY_USER'];
const contexts = ['GENERIC', 'MESSAGE', 'TIMER', 'FITNESS', 'NAVIGATION', 'REMINDER', 'MEDIA', 'UNKNOWN'];
const states = ['UNKNOWN', 'EXERCISE_REPORTED', 'NEXT_EXERCISE_REPORTED', 'TIMER_CANDIDATE', 'REST_END_REPORTED', 'CANCELLATION_REPORTED', 'WORKOUT_END_REPORTED'];
interface ContentLimits { maxSequence: number; maxReceivedMs: number; maxPackageLength?: number; platformSource?: boolean }
function validSource(value: unknown, limits: ContentLimits): boolean {
  return typeof value === 'string' && value.length <= (limits.maxPackageLength ?? 180) &&
    (limits.platformSource === true && value === 'android' || /^[A-Za-z][A-Za-z0-9_]*(?:\.[A-Za-z][A-Za-z0-9_]*)+$/.test(value));
}
export function parseContentSnapshot(raw: string, limits: ContentLimits = { maxSequence: 100, maxReceivedMs: CONTENT_SESSION_MS }): ContentSnapshot {
  if (new TextEncoder().encode(raw).length > 12512) throw new Error('size');
  const v: unknown = JSON.parse(raw);
  if (!record(v) || !keys(v, ['build', 'session', 'sequence', 'cards']) || v.build !== CONTENT_BUILD ||
      typeof v.session !== 'string' || !/^[a-f0-9]{32}$/.test(v.session) || !integer(v.sequence, 0, limits.maxSequence) ||
      !Array.isArray(v.cards) || v.cards.length > 8 || v.sequence === 0 && v.cards.length !== 0) throw new Error('envelope');
  const ids = new Set<string>();
  for (const c of v.cards) {
    if (!record(c) || !integer(c.level, 1, 4)) throw new Error('card');
    const base = ['app', 'source', 'id', 'version', 'kind', 'receivedMs', 'level', 'fields'];
    if (!keys(c, [...base, ...(c.level > 1 ? ['context', 'state', 'confidence', 'reason', 'structured'] : []), ...(c.level === 4 ? ['technical', ...('advanced' in c ? ['advanced'] : [])] : [])]) ||
        typeof c.app !== 'string' || !/^app-[1-8]$/.test(c.app) || typeof c.id !== 'string' || !/^n-00[1-8]$/.test(c.id) ||
        ids.has(c.id) || !validSource(c.source, limits) ||
        !integer(c.version, 1, limits.maxSequence) || !integer(c.receivedMs, 0, limits.maxReceivedMs) || !['created', 'updated', 'removed'].includes(String(c.kind)) ||
        !record(c.fields) || !keys(c.fields, permitted(c.level))) throw new Error('policy');
    ids.add(c.id);
    for (const [field, f] of Object.entries(c.fields)) {
      if (!record(f) || !keys(f, ['access', 'values', 'truncated']) || !access.includes(String(f.access)) ||
          !Array.isArray(f.values) || f.values.length > (field === 'TEXT_LINES' ? 4 : 1) ||
          f.values.some(x => typeof x !== 'string' || x.length > (['TEXT', 'BIG_TEXT'].includes(field) ? 256 : 128)) ||
          typeof f.truncated !== 'boolean' || !['ACCESSIBLE', 'EMPTY'].includes(String(f.access)) && f.values.length ||
          c.kind === 'removed' && (f.access !== 'NOT_READ_REMOVAL' || f.values.length)) throw new Error('field');
    }
    if (c.level > 1) {
      if (!contexts.includes(String(c.context)) || !states.includes(String(c.state)) || !['NONE', 'LOW', 'MEDIUM'].includes(String(c.confidence)) ||
          typeof c.reason !== 'string' || !/^[A-Z_]{1,64}$/.test(c.reason) || !record(c.structured) ||
          Object.keys(c.structured).some(k => !['exercise', 'nextExercise', 'set', 'sets', 'reps', 'weight', 'unit', 'reportedSeconds'].includes(k))) throw new Error('interpretation');
      for (const s of Object.values(c.structured)) {
        if (!record(s) || !keys(s, ['value', 'fields', 'evidence']) || typeof s.value !== 'string' || s.value.length > 160 ||
            typeof s.evidence !== 'string' || !/^[A-Z_]{1,64}$/.test(s.evidence) || !Array.isArray(s.fields) ||
            !s.fields.length || s.fields.length > 8 || s.fields.some(f => !permitted(c.level as number).includes(f as Field) ||
              (c.fields as Record<string, FieldValue>)[String(f)]?.access !== 'ACCESSIBLE')) throw new Error('provenance');
      }
    }
    if (c.level === 4) {
      if ('advanced' in c) {
        const a = c.advanced;
        if (c.kind === 'removed' || !record(a) || !keys(a, ['version', 'texts']) || a.version !== 1 ||
            !Array.isArray(a.texts) || !a.texts.length || a.texts.length > 4 || a.texts.some(x =>
              !record(x) || !keys(x, ['origin', 'role', 'text']) ||
              !['MESSAGING_LATEST', 'CONVERSATION_TITLE', 'RV_COMPACT', 'RV_EXPANDED', 'BUILDER_COMPACT', 'BUILDER_EXPANDED'].includes(String(x.origin)) ||
              !['TITLE', 'MESSAGE', 'VISUAL'].includes(String(x.role)) || typeof x.text !== 'string' || !x.text.trim() || x.text.length > 192 ||
              (x.origin === 'CONVERSATION_TITLE' ? x.role !== 'TITLE' : x.origin === 'MESSAGING_LATEST' ? x.role !== 'MESSAGE' : x.role !== 'VISUAL'))) throw new Error('advanced-v1');
      }
      const t = c.technical;
      if (!record(t) || !keys(t, ['category', 'channel', 'importance', 'ongoing', 'chronometer', 'countdown', 'referenceOffsetMs', 'remainingAtReceiptMs', 'timeoutMs', 'flags', 'postedAgeMs', 'actions', 'actionsTruncated']) ||
          !(t.category === null || typeof t.category === 'string' && /^[a-z_]{1,24}$/.test(t.category)) ||
          !(t.channel === null || typeof t.channel === 'string' && /^c-00[1-8]$/.test(t.channel)) ||
          !nullableInt(t.importance, 0, 5) || !bool(t.ongoing) || !bool(t.chronometer) || !bool(t.countdown) ||
          !nullableInt(t.referenceOffsetMs, -86400000, 86400000) || !nullableInt(t.remainingAtReceiptMs, 0, 86400000) ||
          !nullableInt(t.timeoutMs, 0, 86400000) || !nullableInt(t.flags, 0, 2147483647) || !nullableInt(t.postedAgeMs, -86400000, 86400000) ||
          !Array.isArray(t.actions) || t.actions.length > 8 || typeof t.actionsTruncated !== 'boolean' ||
          t.actions.some((a, i) => !record(a) || !keys(a, ['index', 'semantic']) || a.index !== i || !nullableInt(a.semantic, 0, 13))) throw new Error('technical');
      if (t.remainingAtReceiptMs !== null && (t.chronometer !== true || t.countdown !== true)) throw new Error('countdown');
    }
  }
  return v as unknown as ContentSnapshot;
}
function safeLine(s: string, size: number): string {
  return s.replace(/[\u0000-\u001f\u007f-\u009f\u202a-\u202e\u2066-\u2069]/g, ' ').slice(0, size);
}
export class ContentReceiver extends SnapshotReceiver<ContentSnapshot> {
  constructor(habitual = false) { super(habitual ? raw => parseContentSnapshot(raw, EXTENDED_HABITUAL_LIMITS) : parseContentSnapshot); }
  get cardCount(): number { return this.available ? this.snapshot?.cards.filter(c => c.kind !== 'removed').length ?? 0 : 0; }
  // Personal data is erased, not merely hidden, on pause/network failure/pagehide.
  override unavailable(): void { this.clear(); }
  content(): string {
    if (!this.available) return [CONTENT_BUILD, 'Sin conexion / contenido borrado', 'Doble toque: salir'].join('\n');
    const cards = this.snapshot?.cards ?? [];
    const c = [...cards].reverse().find(c => c.kind !== 'removed');
    if (!c) return [CONTENT_BUILD, 'HTTP activo / sin notificaciones', 'Doble toque: salir'].join('\n');
    const value = (f?: FieldValue) => f?.access === 'ACCESSIBLE' ? f.values.join(' ').trim() : '';
    const title = value(c.fields.TITLE) || value(c.fields.BIG_TITLE);
    const text = value(c.fields.TEXT) || value(c.fields.BIG_TEXT) || value(c.fields.TEXT_LINES) ||
      c.advanced?.texts.filter(x => x.role !== 'TITLE').map(x => x.text).join(' ');
    const time = c.structured?.reportedSeconds?.value;
    return [CONTENT_BUILD, c.app + ' / ' + safeLine(c.source, 38),
      'HTTP / activas:' + this.cardCount + ' / ' + c.id + ' ' + c.kind + ' v' + c.version + ' / L' + c.level,
      c.level === 1 ? 'Nueva notificacion autorizada' : c.context + ' / ' + c.state,
      ...(title ? [safeLine(title, 80)] : []), ...(text ? [safeLine(text, 120)] : []),
      ...(time ? ['Texto publicado: ' + safeLine(time, 8) + ' s (recepcion)'] : c.technical?.remainingAtReceiptMs != null ? ['Estandar al recibir: ~' + Math.ceil(c.technical.remainingAtReceiptMs / 1000) + ' s'] : []),
      ...(c.level > 1 ? [c.confidence + ' / ' + c.reason] : [])].slice(0, 8).join('\n');
  }
}
