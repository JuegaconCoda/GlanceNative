// SPDX-License-Identifier: GPL-3.0-only
/**
 * 19E.4 (decision D18 Q1): demo mode of the Official plugin.
 *
 * It is offered only while the plugin has no link with the Android app, and only when the user asks for it. Every
 * scene is fixed, invented data built here, in the plugin language: no notification, no network, no storage, nothing
 * read from the phone. Each scene is written as a protocol 14 envelope and passes through the same parser as the real
 * link (parseDailyEnvelope), then is drawn by its own DailyHudReceiver, so it looks exactly like the real screens and
 * never touches the receiver of the real link. Every card is labelled "DEMO".
 */
import { DailyHudReceiver, OFFICIAL_GLASSES_ADDRESS, type HudDetail, type HudFrame } from './daily-hud';
import { parseDailyEnvelope } from './durable-client';
import { CONTENT_BUILD, CONTENT_FIELDS } from './content-sync-model';
import { currentEnvironment, t } from './i18n';
import type { StringKey } from './strings';

export const DEMO_SCENES = ['messageL1', 'messageL3', 'roundabout', 'exit', 'rest', 'transit', 'pinned', 'end'] as const;
export type DemoScene = typeof DEMO_SCENES[number];
/** Every source of the demo lives under this invented namespace, never a real app. */
export const DEMO_SOURCE = 'demo.glancenative';
const SESSION = 'de'.repeat(16);
const REST_SECONDS = 45;

type Field = typeof CONTENT_FIELDS[number];
type Values = Partial<Record<Field, string>>;
const permitted = (level: number): readonly Field[] =>
  level === 4 ? CONTENT_FIELDS : level === 3 ? ['TITLE', 'BIG_TITLE', 'TEXT'] : level === 2 ? ['TITLE', 'BIG_TITLE'] : [];

function card(id: string, source: string, version: number, level: 1 | 3 | 4, values: Values, context = 'GENERIC') {
  const fields = Object.fromEntries(permitted(level).map(field => [field, values[field] === undefined
    ? { access: 'ABSENT', values: [], truncated: false } : { access: 'ACCESSIBLE', values: [values[field]], truncated: false }]));
  return {
    app: 'app-' + id.slice(-1), source: `${DEMO_SOURCE}.${source}`, id, version, kind: 'created', receivedMs: 0, level, fields,
    ...level > 1 && { context, state: 'UNKNOWN', confidence: 'MEDIUM', reason: 'DEMO_SCENE', structured: {} },
    ...level === 4 && { technical: { category: null, channel: null, importance: null, ongoing: null, chronometer: null,
      countdown: null, referenceOffsetMs: null, remainingAtReceiptMs: null, timeoutMs: null, flags: null, postedAgeMs: null,
      actions: [], actionsTruncated: false } },
  };
}
type Card = ReturnType<typeof card>;
interface Scene {
  cards: Card[];
  pinned?: boolean;
  contexts?: { id: string; template: string; state: string | null; fields: Record<string, string>; clockTtlMs: number | null }[];
  icons?: Record<string, string>;
  labels: Record<string, StringKey>;
}

/** The scene as a protocol 14 envelope, in the current language. Exported for the tests. */
export function demoEnvelope(scene: Exclude<DemoScene, 'end'>, sequence: number, remaining = REST_SECONDS): string {
  const v = sequence;
  const message = (level: 1 | 3): Scene => ({
    cards: [card('n-001', 'messages', v, level, { TITLE: t('demo.message.title'), TEXT: t('demo.message.text') }, 'MESSAGE')],
    contexts: level === 3 ? [{ id: 'n-001', template: 'MESSAGE', state: 'MESSAGE_RECEIVED', fields: {}, clockTtlMs: null }] : [],
    icons: { 'n-001': 'message' }, labels: { 'n-001': 'demo.label.messages' },
  });
  const navigation = (fields: Record<string, string>): Scene => ({
    cards: [card('n-001', 'navigation', v, 4, { TITLE: fields.INSTRUCTION }, 'NAVIGATION')],
    contexts: [{ id: 'n-001', template: 'NAVIGATION', state: 'NAVIGATING', fields, clockTtlMs: null }],
    labels: { 'n-001': 'demo.label.navigation' },
  });
  const scenes: Record<Exclude<DemoScene, 'end'>, () => Scene> = {
    messageL1: () => message(1),
    messageL3: () => message(3),
    roundabout: () => navigation({ MANEUVER: 'roundabout', DISTANCE: t('demo.nav.distance1'), INSTRUCTION: t('demo.nav.instruction1'),
      NEXT_POINT: t('demo.nav.next1') }),
    exit: () => navigation({ MANEUVER: 'exit', DIRECTION: 'right', DISTANCE: t('demo.nav.distance2'), INSTRUCTION: t('demo.nav.instruction2'),
      NEXT_POINT: t('demo.nav.next2') }),
    rest: () => ({
      cards: [card('n-001', 'workout', v, 4, { TITLE: t('demo.rest.title'), TEXT: t('demo.rest.text') }, 'FITNESS')],
      contexts: [remaining > 0
        ? { id: 'n-001', template: 'REST', state: 'REST_ACTIVE', fields: { REMAINING_SECONDS: String(remaining) }, clockTtlMs: 1500 }
        : { id: 'n-001', template: 'REST', state: 'REST_ENDED', fields: {} as Record<string, string>, clockTtlMs: null }],
      labels: { 'n-001': 'demo.label.workout' },
    }),
    transit: () => ({
      cards: [card('n-001', 'transit', v, 4, { TITLE: t('demo.transit.instruction') }, 'NAVIGATION')],
      contexts: [{ id: 'n-001', template: 'TRANSIT', state: 'BOARDING', fields: { TRANSPORT_MODE: 'bus', LINE: t('demo.transit.line'),
        STOP: t('demo.transit.stop'), INSTRUCTION: t('demo.transit.instruction'), DESTINATION: t('demo.transit.destination') }, clockTtlMs: null }],
      labels: { 'n-001': 'demo.label.transit' },
    }),
    pinned: () => ({
      pinned: true,
      cards: [card('n-001', 'notes', v, 4, { TITLE: t('demo.notes.title'), BIG_TEXT: t('demo.notes.text') }),
        card('n-002', 'calendar', v, 4, { TITLE: t('demo.calendar.title'), TEXT: t('demo.calendar.text') })],
      icons: { 'n-001': 'tasks', 'n-002': 'calendar' },
      labels: { 'n-001': 'demo.label.notes', 'n-002': 'demo.label.calendar' },
    }),
  };
  const s = scenes[scene]();
  const ids = s.cards.map(item => item.id);
  const { locale, clock } = currentEnvironment();
  return JSON.stringify({
    protocol: 14, omitted: 0, gap: false,
    content: { build: CONTENT_BUILD, session: SESSION, sequence, cards: s.cards },
    presentation: { pin: s.pinned ? ids[0] : null, primary: ids[0], bubble: null, queued: 0, arrival: sequence,
      mode: s.pinned ? 'pinned' : 'automatic', pages: s.pinned ? ids : [], phoneBattery: null,
      locale, clock: clock ?? (locale === 'en' ? '12' : '24') },
    contexts: (s.contexts ?? []).map(item => ({ ...item, version: v })),
    icons: Object.entries(s.icons ?? {}).map(([id, icon]) => ({ id, version: v, icon })),
    labels: Object.entries(s.labels).map(([id, key]) => ({ id, version: v, name: t(key) })),
    design: null,
  });
}

/** Plays the scenes on its own receiver. Owns no timer and no storage: the page asks for tick() when tickMs says so. */
export class DemoPlayer {
  private readonly receiver: DailyHudReceiver;
  private index = 0;
  private sequence = 0;
  private page = 0;
  private restStarted = 0;

  constructor(detail: HudDetail, contextual: boolean, private readonly now = () => Date.now(), hudNow?: () => number) {
    this.receiver = new DailyHudReceiver(hudNow, true);
    this.receiver.setMode(detail);
    this.receiver.contextual = contextual;
  }

  get scene(): DemoScene { return DEMO_SCENES[this.index]; }
  get step(): number { return this.index + 1; }
  get count(): number { return DEMO_SCENES.length; }
  /** Milliseconds until the countdown of the rest scene changes; undefined when nothing changes on its own. */
  get tickMs(): number | undefined { return this.scene === 'rest' && this.remaining() > 0 ? 1000 - (this.now() - this.restStarted) % 1000 : undefined; }

  setMode(detail: HudDetail): void { this.receiver.setMode(detail); }
  set contextual(value: boolean) { this.receiver.contextual = value; }

  private remaining(): number { return Math.max(0, REST_SECONDS - Math.floor((this.now() - this.restStarted) / 1000)); }

  /** Rebuilds the current scene (first time, countdown, or a new language). */
  async apply(): Promise<void> {
    const scene = this.scene;
    if (scene === 'end') return;
    const envelope = parseDailyEnvelope(demoEnvelope(scene, ++this.sequence, this.remaining()));
    if (envelope.protocol === 1) throw new Error('demo-envelope');
    this.receiver.syncPresentation(envelope.presentation);
    await this.receiver.receive(JSON.stringify(envelope.content), async () => {});
  }

  async go(index: number): Promise<void> {
    this.index = (index + DEMO_SCENES.length) % DEMO_SCENES.length;
    this.page = 0;
    if (this.scene === 'rest') this.restStarted = this.now();
    await this.apply();
  }

  /** A tap on the G2 or "Next" on the phone: the next pinned page, then the next scene; the last one starts again. */
  async next(): Promise<void> {
    if (this.scene === 'pinned' && this.page === 0 && this.receiver.nextApp()) { this.page = 1; return; }
    await this.go(this.index + 1);
  }

  move(delta: number): boolean { return this.scene !== 'end' && this.receiver.move(delta); }

  frame(): HudFrame {
    if (this.scene === 'end') {
      return { mode: this.receiver.mode, header: t('demo.end.header'), body: t('demo.end.body') + '\n' + OFFICIAL_GLASSES_ADDRESS,
        footer: t('demo.end.footer'), hasContent: false };
    }
    const frame = this.receiver.frame();
    return { ...frame, footer: frame.footer || t('demo.tapNext') };
  }
}
