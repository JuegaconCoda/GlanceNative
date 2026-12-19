// SPDX-License-Identifier: GPL-3.0-only
import { DurablePair, DURABLE_API, durableMessage, randomNonce, digest } from './durable-pair';
import { parseContentSnapshot, HABITUAL_LIMITS, EXTENDED_HABITUAL_LIMITS, type ContentSnapshot } from './content-sync-model';
import { configuredIcons, legacyConfiguredIcons, parseHudContexts, type ConfiguredIcon, type HudContext } from './context-hud';
import { parseHudDesign, type HudDesign } from './hud-design';
import type { ClockFormat, Locale } from './i18n';

interface NoticeIcon { id: string; version: number; icon: ConfiguredIcon }
interface NoticeLabel { id: string; version: number; name: string }

export type DurableFailureKind = 'network' | 'auth' | 'protocol';
export type DurablePhase = 'challenge' | 'snapshot' | 'verified';
export class DurableFailure extends Error { constructor(readonly kind: DurableFailureKind) { super('durable-' + kind); } }
export interface DailyPresentation {
  pin: string | null;
  primary?: string | null;
  bubble: { id: string; ticket: number; remainingMs: number } | null;
  queued: number;
  arrival: number;
  mode?: 'pinned' | 'automatic';
  pages?: string[];
  phoneBattery?: number | null;
  contexts?: HudContext[];
  icons?: NoticeIcon[];
  labels?: NoticeLabel[];
  design?: HudDesign;
  designInvalid?: boolean;
  /** Protocol 13 only (19E.1): the app language and Android's 12/24 h setting. */
  locale?: Locale;
  clock?: ClockFormat;
}
interface DailySnapshot { omitted: number; gap: boolean; content: ContentSnapshot }
export type DailyEnvelope = DailySnapshot & ({ protocol: 1 } | { protocol: 2 | 3 | 4 | 5 | 6 | 7 | 8 | 9 | 10 | 11 | 12 | 13 | 14; presentation: DailyPresentation });
// 11 (19B.1A) = 10 + design v2 with the free-placement anchors. Older Android releases answer 1 and the client steps down.
// 12 (19B.1A.1) = 11 + design v3 with the General master layout that every category without its own template inherits.
// 13 (19E.1) = 12 + presentation.locale ("es" | "en") and presentation.clock ("12" | "24"). Android 0.9.x answers 1 and the
// client steps down to 12, which never carries them.
// 14 (19E.4) = 13 whose design may name the exit, roundabout and merge glyphs. Android 0.9.5 answers 1 to it and the
// client steps down to 13; Android 0.9.6 sends those icon slots only to 14.
const CURRENT_PRESENTATION = 14;

function object(value: unknown): Record<string, unknown> {
  if (!value || typeof value !== 'object' || Array.isArray(value)) throw new DurableFailure('protocol');
  return value as Record<string, unknown>;
}
function integer(value: unknown, min: number, max: number): number {
  if (typeof value !== 'number' || !Number.isSafeInteger(value) || value < min || value > max) throw new DurableFailure('protocol');
  return value;
}

export function parseDailyEnvelope(raw: string): DailyEnvelope {
  if (new TextEncoder().encode(raw).length > 16000) throw new DurableFailure('protocol');
  const v = object(JSON.parse(raw));
  const hasDesign = v.protocol === 10 || v.protocol === 11 || v.protocol === 12 || v.protocol === 13 || v.protocol === 14;
  const hasLabels = v.protocol === 8 || v.protocol === 9 || hasDesign;
  const hasIcons = v.protocol === 6 || v.protocol === 7 || hasLabels;
  const keys = v.protocol === 1 ? 'content,gap,omitted,protocol' : hasDesign ?
    'content,contexts,design,gap,icons,labels,omitted,presentation,protocol' : hasLabels ?
    'content,contexts,gap,icons,labels,omitted,presentation,protocol' : hasIcons ?
    'content,contexts,gap,icons,omitted,presentation,protocol' : v.protocol === 5 ?
    'content,contexts,gap,omitted,presentation,protocol' : 'content,gap,omitted,presentation,protocol';
  if (Object.keys(v).sort().join(',') !== keys || typeof v.gap !== 'boolean') throw new DurableFailure('protocol');
  const snapshot = { gap: v.gap, omitted: integer(v.omitted, 0, 2_000_000_000),
    content: parseContentSnapshot(JSON.stringify(v.content), v.protocol === 9 || hasDesign ? EXTENDED_HABITUAL_LIMITS : HABITUAL_LIMITS) };
  if (v.protocol === 1) return { protocol: 1, ...snapshot };
  if (v.protocol !== 2 && v.protocol !== 3 && v.protocol !== 4 && v.protocol !== 5 && v.protocol !== 6 && v.protocol !== 7 && v.protocol !== 8 && v.protocol !== 9 && v.protocol !== 10 && v.protocol !== 11 && v.protocol !== 12 && v.protocol !== 13 && v.protocol !== 14)
    throw new DurableFailure('protocol');
  const p = object(v.presentation);
  const fields = v.protocol >= 13 ? 'arrival,bubble,clock,locale,mode,pages,phoneBattery,pin,primary,queued'
    : v.protocol >= 4 ? 'arrival,bubble,mode,pages,phoneBattery,pin,primary,queued'
    : v.protocol === 3 ? 'arrival,bubble,pin,primary,queued' : 'arrival,bubble,pin,queued';
  if (Object.keys(p).sort().join(',') !== fields) throw new DurableFailure('protocol');
  const active = new Map(snapshot.content.cards.filter(card => card.kind !== 'removed').map(card => [card.id, card.source]));
  const pin = p.pin;
  if (pin !== null && (typeof pin !== 'string' || !active.has(pin))) throw new DurableFailure('protocol');
  const primary = v.protocol >= 3 ? p.primary : pin;
  if (primary !== null && (typeof primary !== 'string' || !active.has(primary)) || pin !== null && pin !== primary) throw new DurableFailure('protocol');
  const arrival = integer(p.arrival, 0, snapshot.content.sequence), queued = integer(p.queued, 0, 4);
  if (v.protocol < 4 && primary === null && (queued || p.bubble !== null)) throw new DurableFailure('protocol');
  let display: Pick<DailyPresentation, 'pages' | 'mode' | 'phoneBattery'> = {};
  if (v.protocol >= 4) {
    if ((p.mode !== 'pinned' && p.mode !== 'automatic') || !Array.isArray(p.pages) || p.pages.length > 8 ||
        p.pages.some(id => typeof id !== 'string' || !active.has(id)) ||
        new Set(p.pages.map(id => active.get(id))).size !== p.pages.length ||
        (p.pages[0] ?? null) !== pin || p.mode === 'pinned' && primary !== pin) throw new DurableFailure('protocol');
    display = { mode: p.mode, pages: p.pages, phoneBattery: p.phoneBattery === null ? null : integer(p.phoneBattery, 0, 100) };
  }
  let environment: Pick<DailyPresentation, 'locale' | 'clock'> = {};
  if (v.protocol >= 13) {
    if ((p.locale !== 'es' && p.locale !== 'en') || (p.clock !== '12' && p.clock !== '24')) throw new DurableFailure('protocol');
    environment = { locale: p.locale, clock: p.clock };
  }
  let bubble: DailyPresentation['bubble'] = null;
  if (p.bubble !== null) {
    const b = object(p.bubble);
    if (Object.keys(b).sort().join(',') !== 'id,remainingMs,ticket' || typeof b.id !== 'string' ||
        b.id === primary || !active.has(b.id) || display.pages?.includes(b.id)) throw new DurableFailure('protocol');
    bubble = { id: b.id, ticket: integer(b.ticket, 1, arrival), remainingMs: integer(b.remainingMs, 1, 8000) };
  }
  const visible = new Set([...display.pages ?? [], primary, bubble?.id].filter((id): id is string => typeof id === 'string'));
  const contexts = v.protocol >= 5 ? parseHudContexts(v.contexts, snapshot.content.cards, visible, hasIcons ? 3 : 4) : undefined;
  let icons: NoticeIcon[] | undefined;
  if (hasIcons) {
    if (!Array.isArray(v.icons) || v.icons.length > visible.size) throw new DurableFailure('protocol');
    const seen = new Set<string>();
    const permittedIcons = v.protocol >= 7 ? configuredIcons : legacyConfiguredIcons;
    icons = v.icons.map(value => {
      const entry = object(value), { id, version, icon } = entry;
      if (Object.keys(entry).sort().join(',') !== 'icon,id,version' || typeof id !== 'string' || !visible.has(id) || seen.has(id) ||
          !permittedIcons.some(item => item === icon) || !snapshot.content.cards.some(card => card.id === id && card.version === version))
        throw new DurableFailure('protocol');
      seen.add(id);
      return { id, version: Number(version), icon: icon as ConfiguredIcon };
    });
  }
  let labels: NoticeLabel[] | undefined;
  if (hasLabels) {
    if (!Array.isArray(v.labels) || v.labels.length > visible.size) throw new DurableFailure('protocol');
    const seen = new Set<string>();
    labels = v.labels.map(value => {
      const { id, version, name, ...extra } = object(value);
      if (Object.keys(extra).length || typeof id !== 'string' || !visible.has(id) || seen.has(id) ||
          typeof name !== 'string' || name.length > 64 || !name.trim() || /[\p{Cc}\p{Cf}]/u.test(name) ||
          typeof version !== 'number' || !snapshot.content.cards.some(card => card.id === id && card.version === version))
        throw new DurableFailure('protocol');
      seen.add(id);
      return { id, version, name };
    });
  }
  const design = hasDesign ? parseHudDesign(v.design, v.protocol >= 11, v.protocol >= 12) : undefined;
  return { protocol: v.protocol, ...snapshot, presentation: { pin, primary, bubble, arrival, queued, ...display, ...environment,
    ...(contexts && { contexts }), ...(icons && { icons }), ...(labels && { labels }),
    ...(design ? { design } : hasDesign && v.design !== null ? { designInvalid: true } : {}) } };
}

async function boundedBody(response: Response, max: number): Promise<string> {
  if (!response.body) throw new DurableFailure('protocol');
  const reader = response.body.getReader(), decode = new TextDecoder(); let result = '', size = 0;
  try {
    while (true) {
      // Fetch may resolve its headers before the connection fails while reading the body.
      const next = await reader.read().catch(() => { throw new DurableFailure('network'); });
      if (next.done) break;
      size += next.value.byteLength;
      if (size > max) throw new DurableFailure('protocol');
      result += decode.decode(next.value, { stream: true });
    }
    return result + decode.decode();
  }
  finally { try { await reader.cancel(); } catch { /* Discarded body, no logging. */ } }
}

/** Native identity is verified before accepting data. No permanent key is sent to HTTP. */
export class DurableClient {
  private presentationVersion = CURRENT_PRESENTATION;
  constructor(private readonly pair: DurablePair, private readonly origin: string, private readonly send: typeof fetch = fetch,
    private readonly phase: (value: DurablePhase) => void = () => {}) {}
  private async get(path: string, headers: Record<string, string>, signal: AbortSignal): Promise<Response> {
    // Window.fetch checks its receiver in a browser; the client instance is not a Window.
    try { return await this.send.call(globalThis, DURABLE_API + path, { headers, signal, cache: 'no-store', credentials: 'omit', redirect: 'error', referrerPolicy: 'no-referrer' }); }
    catch { throw new DurableFailure('network'); }
  }
  async poll(previous: { epoch: string; sequence: number } | undefined, signal: AbortSignal): Promise<{ epoch: string; raw: string; envelope: DailyEnvelope }> {
    this.phase('challenge');
    const nonce = randomNonce(), base = { 'X-EI-Peer': this.pair.id, 'X-EI-Client': nonce };
    const hello = await this.get('/challenge', { ...base, 'X-EI-Proof': await this.pair.requestProof(durableMessage.hello(this.pair.id, nonce, this.origin)) }, signal);
    if (signal.aborted) { try { await hello.body?.cancel(); } catch {} throw new DurableFailure('network'); }
    if (hello.status !== 200) { try { await hello.body?.cancel(); } catch {} throw new DurableFailure([408, 429, 500, 502, 503, 504].includes(hello.status) ? 'network' : 'auth'); }
    const ticket = (await boundedBody(hello, 256)).split('.');
    if (ticket.length !== 3 || !/^[a-f0-9]{32}$/.test(ticket[0]) || !/^[a-f0-9]{32}$/.test(ticket[1]) ||
        !await this.pair.verify(durableMessage.welcome(this.pair.id, nonce, this.origin, ticket[1], ticket[0]), ticket[2])) throw new DurableFailure('auth');
    if (signal.aborted) throw new DurableFailure('network');
    const epoch = ticket[1], ack = previous?.epoch === epoch ? previous.sequence : 0;
    this.phase('snapshot');
    const version = previous?.epoch === epoch ? this.presentationVersion : CURRENT_PRESENTATION;
    const response = await this.get('/snapshot', { ...base, Accept: 'application/json; ei-presentation=' + version,
      'X-EI-Nonce': ticket[0], 'X-EI-Instance': epoch, 'X-EI-Ack': String(ack),
      'X-EI-Proof': await this.pair.requestProof(durableMessage.fetch(this.pair.id, nonce, this.origin, epoch, ticket[0], ack)) }, signal);
    if (response.status !== 200) { try { await response.body?.cancel(); } catch {} throw new DurableFailure(response.status === 401 || [408, 429, 500, 502, 503, 504].includes(response.status) ? 'network' : 'auth'); }
    const raw = await boundedBody(response, 16000);
    if (signal.aborted) throw new DurableFailure('network');
    if (response.headers.get('X-EI-Instance') !== epoch || !await this.pair.verify(await durableMessage.snapshot(this.pair.id, nonce, this.origin, epoch, ticket[0], raw), response.headers.get('X-EI-Response-Mac') ?? '')) throw new DurableFailure('auth');
    if (signal.aborted) throw new DurableFailure('network');
    let envelope: DailyEnvelope;
    try { envelope = parseDailyEnvelope(raw); } catch { throw new DurableFailure('protocol'); }
    if (envelope.content.session !== epoch) throw new DurableFailure('protocol');
    // Older Android releases answer protocol 1 to an unfamiliar Accept value.
    this.presentationVersion = envelope.protocol >= 4 ? envelope.protocol : Math.max(3, version - 1);
    this.phase('verified');
    return { epoch, raw, envelope };
  }
}

export const MAX_AUTOMATIC_RETRIES = 24;
const FAST_RETRY_DELAYS = [1000, 2000, 4000, 8000, 16000];
const SLOW_RETRY_DELAY = 30000;

/** Quick recovery followed by sparse checks, bounded across host transitions within the hour. */
export class DurableRetryBudget {
  private attempt = 0;
  private total = 0;
  private since: number;
  private last: number;
  constructor(private readonly now: () => number) { this.since = this.last = now(); }
  private updateWindow(manual = false): boolean {
    const at = this.now(); if (at < this.last) return false; this.last = at;
    if (manual || at - this.since >= 3_600_000) { this.since = at; this.total = 0; }
    return this.total < MAX_AUTOMATIC_RETRIES;
  }
  rearm(manual = false): boolean {
    if (!this.updateWindow(manual)) return false;
    this.attempt = 0; return true;
  }
  success(): void { this.attempt = 0; }
  failure(): number | undefined {
    if (!this.updateWindow() || this.attempt >= MAX_AUTOMATIC_RETRIES) return;
    this.total++; return FAST_RETRY_DELAYS[this.attempt++] ?? SLOW_RETRY_DELAY;
  }
}

/** Keeps only an authenticated version/hash across privacy clears, never a notification body. */
export class DurableAnchor {
  private value?: { epoch: string; sequence: number; hash: string; legacyEmpty: boolean };
  get ack(): { epoch: string; sequence: number } | undefined { return this.value && { epoch: this.value.epoch, sequence: this.value.sequence }; }
  async check(epoch: string, content: ContentSnapshot, protocol: DailyEnvelope['protocol'] = 1) {
    const hash = await digest(JSON.stringify(content)), old = this.value;
    // A legacy probe hides cards when the user has no primary. Formats 4+ can carry a temporary notice independently.
    const changedProjection = old?.epoch === epoch && old.legacyEmpty && protocol >= 4 &&
      old.sequence === content.sequence && content.cards.length > 0;
    if (old?.epoch === epoch && (content.sequence < old.sequence ||
        content.sequence === old.sequence && hash !== old.hash && !changedProjection)) throw new DurableFailure('protocol');
    return { epoch, sequence: content.sequence, hash, legacyEmpty: protocol === 1 && content.cards.length === 0,
      changedInstance: !!old && old.epoch !== epoch, changedProjection };
  }
  accepted(candidate: { epoch: string; sequence: number; hash: string; legacyEmpty: boolean }): void {
    this.value = { epoch: candidate.epoch, sequence: candidate.sequence, hash: candidate.hash, legacyEmpty: candidate.legacyEmpty };
  }
  clear(): void { this.value = undefined; }
}
