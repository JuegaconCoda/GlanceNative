// SPDX-License-Identifier: GPL-3.0-only
import { ContentReceiver } from './content-sync-model';
import { authorizedCopy } from './generic-card';
import type { DailyPresentation } from './durable-client';
import { batteryText, type BatteryBars } from './hud-battery';
import { contextualView, secondaryLines, type ContextIcon, type ContextView, type HudContext, type TemplateId } from './context-hud';
import type { ContentCard } from './content-sync-model';
import { baseLayout, layoutCapacity, layoutFor, type HudDesign, type HudLayout } from './hud-design';
import { hasPlacement, placeHud, titleWidth } from './hud-placement';
import { currentEnvironment, formatClock, t } from './i18n';

export type HudMode = 'compact' | 'expanded';
export type HudDetail = HudMode | 'auto';
export type HudStatus = 'startup' | 'unpaired' | 'waiting' | 'empty' | 'removed' | 'reconnecting' | 'paused' | 'error';
export interface HudFrame {
  mode: HudMode;
  header: string;
  body: string;
  footer: string;
  hasContent: boolean;
  pinned?: boolean;
  temporary?: boolean;
  bubble?: string;
  clock?: string;
  battery?: BatteryBars[];
  template?: TemplateId;
  contextState?: HudContext['state'];
  waitingForContext?: boolean;
  contextIcon?: ContextIcon;
  contextLabel?: string;
  layout?: HudLayout;
  iconPixels?: string;
  /** 19E.4: the context icon is drawn mirrored (exit or merge on the left). */
  iconMirrored?: boolean;
  notice?: { id: string; version: number };
}

// 19E.3: the text comes from strings.ts in the current language (read on every frame, so a language change applies
// to the next screen). Spanish keeps the 0.1.19 text, without accents on purpose.
type DrawnStatus = Exclude<HudStatus, 'empty' | 'removed'>;
const states = (state: DrawnStatus): readonly [string, string] => [t(`hud.${state}`), t(`hud.${state}.footer`)];

/** Official plugin only (19D.2.1): short, plain-text address of the Android app, as a third line of the unpaired screen. */
export const OFFICIAL_GLASSES_ADDRESS = 'github.com/JuegaconCoda/GlanceNative';

export function statusFrame(mode: HudMode, state: HudStatus, date = new Date(), downloadHint?: string): HudFrame {
  if (state === 'empty' || state === 'removed') {
    return { mode, header: '', body: '', footer: '', hasContent: false, clock: localClock(date) };
  }
  const [text, footer] = states(state);
  const body = state === 'unpaired' && downloadHint ? `${text}
${downloadHint}` : text;
  return { mode, header: 'GLANCENATIVE', body, footer, hasContent: false };
}

/** 19E.1: follows the app language and Android's 12/24 h setting from protocol 13; without them, the 0.9.x WebView format. */
export function localClock(date: Date): string {
  return formatClock(date, currentEnvironment());
}

export function untilNextMinute(now: number): number {
  return 60_000 - now % 60_000;
}

// The firmware uses one type size. Bound lines conservatively and paginate the body so
// a long payload never relies on host-specific clipping or automatic scrolling.
function wrap(value: string, width = 34): string[] {
  const words = value.replace(/[\u0000-\u001f\u007f-\u009f\u202a-\u202e\u2066-\u2069]/g, ' ').trim().split(/\s+/u);
  const lines: string[] = [];
  let current = '';
  for (const word of words) {
    const chars = Array.from(word);
    if (chars.length > width) {
      if (current) lines.push(current);
      for (let i = 0; i < chars.length - width; i += width) lines.push(chars.slice(i, i + width).join(''));
      current = chars.slice(Math.floor((chars.length - 1) / width) * width).join('');
    } else if (current && Array.from(`${current} ${word}`).length > width) {
      lines.push(current); current = word;
    } else current = current ? `${current} ${word}` : word;
  }
  if (current) lines.push(current);
  return lines;
}

function abbreviate(text: string, max: number): string {
  const chars = Array.from(text);
  return chars.length <= max ? text : chars.slice(0, max - 3).join('') + '...';
}

function abbreviatePackage(source: string, max: number): string {
  if (source.length <= max) return source;
  const head = Math.floor((max - 3) / 2);
  return `${source.slice(0, head)}...${source.slice(-(max - 3 - head))}`;
}

export function hasHudPin(frame: HudFrame): boolean { return Boolean(frame.pinned && !frame.bubble); }

/**
 * 18.8 microanimation: the only transition the SDK 0.0.16 can draw cheaply. There is no animation, opacity, transform
 * or scroll API; moving a container needs a full page rebuild. The page is already rebuilt for every event below, so
 * the body can enter at reduced brightness and rise to its normal brightness with one extra text write. A countdown
 * tick or any other text-only update is not an entrance (it does not rebuild the page), and neither is the first paint
 * or a repaint after reconnection, which must show the final state at once.
 */
export function hudEntrance(previous: HudFrame | undefined, frame: HudFrame): boolean {
  // Only from a live HUD (a card, or the empty HUD with its clock): never from a connection or recovery screen.
  if (!previous || !frame.hasContent || !frame.body || !previous.hasContent && !previous.clock) return false;
  return previous.notice?.id !== frame.notice?.id || Boolean(frame.bubble) && !previous.bubble ||
    previous.template !== frame.template || previous.contextState !== frame.contextState || previous.mode !== frame.mode;
}
/** Body brightness of a frame (0-4) and the reduced brightness of its entrance step. */
export const hudBodyBrightness = (frame: HudFrame) => frame.layout?.[8] ?? 4;
export const hudEntranceBrightness = (frame: HudFrame) => Math.max(1, hudBodyBrightness(frame) - 2);

/**
 * Microanimations (18.8, owner's request): discrete steps drawn only with what the SDK can do cheaply — the text
 * and the brightness (0-4) of a container — so a step is one text write and never a page rebuild. Step 0 is drawn by
 * the page write itself (rebuild or text write); every later step is one write per container; the last step is always
 * exactly the final frame. They run inside the serialized draw, paced only by each SDK acknowledgement (no timers).
 */
export type HudMotionKind = 'single' | 'fade' | 'next' | 'bubble' | 'down' | 'up';
export type HudMotionIntent = 'next' | 'down' | 'up';
export interface HudStep { containerID: number; containerName: string; content: string; textColor?: number }

export function hudMotion(previous: HudFrame | undefined, frame: HudFrame, intent?: HudMotionIntent): HudMotionKind | undefined {
  if ((intent === 'down' || intent === 'up') && previous?.hasContent && frame.hasContent &&
      previous.notice?.id === frame.notice?.id && previous.mode === frame.mode && previous.body !== frame.body &&
      previous.template === frame.template && previous.contextState === frame.contextState) return intent;
  if (!hudEntrance(previous, frame)) return;
  if (frame.bubble && !previous!.bubble) return 'bubble';
  if (intent === 'next' && previous!.notice?.id !== frame.notice?.id) return 'next';
  return 'fade';
}

const NL = String.fromCharCode(10);
const indent = (text: string, pad: number) => text.split(NL).map(line => line && ' '.repeat(pad) + line).join(NL);
export function hudMotionSteps(previous: HudFrame | undefined, frame: HudFrame, kind: HudMotionKind): HudStep[][] {
  const target = hudBodyBrightness(frame), level = (below: number) => Math.max(1, target - below);
  const body = (content: string, textColor?: number): HudStep => ({ containerID: 2, containerName: 'ei-body', content, textColor });
  switch (kind) {
    case 'single': return [[body(frame.body, hudEntranceBrightness(frame))], [body(frame.body, target)]];
    case 'fade': return [3, 2, 1, 0].map(below => [body(frame.body, level(below))]);
    // Next card: the text arrives from the right and brightens.
    case 'next': return [[6, 3], [3, 2], [1, 1], [0, 0]].map(([pad, below]) => [body(indent(frame.body, pad), level(below))]);
    // Next page: the lines rise from below; previous page: they come down from above.
    case 'down': return [2, 1, 0].map(lines => [body(NL.repeat(lines) + frame.body)]);
    case 'up': return [2, 1, 0].map(lines => [body(frame.body.split(NL).slice(lines).join(NL))]);
    case 'bubble': {
      // The bubble slides in from the right and brightens; a new card under it fades in at the same time.
      const card = previous?.notice?.id !== frame.notice?.id;
      return [[8, 2], [4, 1], [0, 0]].map(([pad, below], index, all) => [
        { containerID: 1, containerName: 'ei-head', content: ' '.repeat(pad) + (frame.bubble ?? ''), textColor: Math.max(2, 4 - below) },
        ...card ? [body(frame.body, index === all.length - 1 ? target : level(2 - index))] : []]);
    }
  }
}

export function hudContainers(frame: HudFrame, pinImage = true, batteryImage = false, contextImage = false, overrides: HudStep[] = []) {
  const expanded = frame.mode === 'expanded';
  const empty = Boolean(frame.clock && !frame.hasContent);
  const pin = hasHudPin(frame);
  const headInset = pin && pinImage ? 22 : 0;
  const contextual = !!frame.template;
  const layout = frame.layout;
  const bodyX = layout?.[0] ?? (contextImage ? 84 : expanded ? 18 : 28);
  const batteryFallback = batteryImage ? '' : batteryText(frame.battery);
  // 19B.1A: a v2 layout moves the title (with its pin), the clock, the battery group and the caption with the body.
  const placed = hasPlacement(layout) ? placeHud(layout, pin && pinImage) : undefined;
  const regions = [
    { containerID: 1, containerName: 'ei-head', xPosition: placed?.title.x ?? 22 + headInset, yPosition: placed?.title.y ?? 8,
      width: placed?.title.w ?? 408 - headInset, height: 38,
      textColor: frame.bubble ? 4 : 3, paddingLength: 4, isEventCapture: 0,
      borderWidth: frame.bubble ? 1 : 0, borderColor: 8, borderRadius: 8,
      content: frame.bubble ?? (pin && !pinImage ? `T  ${frame.header}` : frame.header) },
    { containerID: 2, containerName: 'ei-body', xPosition: bodyX,
      yPosition: layout?.[1] ?? (contextual ? (expanded ? 84 : 96) : expanded ? 50 : 62),
      width: layout?.[2] ?? (expanded ? 558 : 548) - bodyX,
      height: layout?.[3] ?? (contextual ? (expanded ? 158 : 118) : expanded ? 192 : 152),
      textColor: hudBodyBrightness(frame),
      borderWidth: empty ? 0 : expanded ? 1 : 2, borderColor: expanded ? 5 : 9, borderRadius: expanded ? 0 : 8,
      paddingLength: expanded ? 8 : 12, isEventCapture: 1, content: frame.body },
    { containerID: 3, containerName: 'ei-foot', xPosition: 22, yPosition: expanded ? 245 : 228, width: batteryImage ? 400 : batteryFallback ? 278 : 532, height: 40,
      textColor: 2, paddingLength: 4, isEventCapture: 0, content: frame.footer },
    { containerID: 4, containerName: 'ei-clock', xPosition: placed?.clock.x ?? 434, yPosition: placed?.clock.y ?? 8, width: 132, height: 38,
      textColor: 2, paddingLength: 4, isEventCapture: 0, content: frame.clock ?? '' },
  ];
  if (contextual && layout?.[7] !== 0) regions.push({
    containerID: 8, containerName: 'ei-kind', xPosition: bodyX, yPosition: placed?.caption.y ?? (expanded ? 50 : 62),
    width: placed?.caption.w ?? 552 - bodyX, height: 34, textColor: 3, paddingLength: 4, isEventCapture: 0,
    borderWidth: 0, borderColor: 0, borderRadius: 0, content: frame.contextLabel ?? '',
  });
  if (batteryFallback) regions.push({
    containerID: 9, containerName: 'ei-power-text', xPosition: placed?.powerText.x ?? 310, yPosition: placed?.powerText.y ?? (expanded ? 245 : 228),
    width: 244, height: 40, textColor: 2, paddingLength: 4, isEventCapture: 0, content: batteryFallback,
  });
  // A motion step replaces the content and brightness of its container only; geometry never changes.
  return regions.map(region => {
    const step = overrides.find(item => item.containerID === region.containerID);
    return step ? { ...region, content: step.content, textColor: step.textColor ?? region.textColor } : region;
  });
}

export class DailyHudReceiver extends ContentReceiver {
  private detail: HudDetail = 'compact';
  get mode(): HudMode { return this.detail === 'expanded' ? 'expanded' : 'compact'; }
  contextual = true;
  private index = 0;
  private cardId = '';
  private template?: TemplateId;
  private contextState?: HudContext['state'];
  private focusedSource?: string;
  private presentation?: DailyPresentation;
  private baseline?: number;
  private bubbleTicket?: number;
  private bubbleUntil = 0;
  private dismissed?: number;
  private clockUntil = new Map<string, number>();
  private navigationDesign?: { id: string; design?: HudDesign };
  private autoExpanded = false;
  private measurements: Partial<Record<HudMode, {
    card: ContentCard; design?: HudDesign; visual?: ContextView; icon?: ContextIcon; popup: boolean;
    result: ReturnType<DailyHudReceiver['measure']>;
  }>> = {};

  constructor(private readonly now = () => performance.now(), private readonly allowAuto = false) { super(true); }

  private resetDensity(): void {
    this.autoExpanded = false;
    this.measurements = {};
  }

  override clear(preserveFocus = false): void {
    super.clear(); this.index = 0; this.cardId = '';
    this.template = undefined; this.contextState = undefined;
    if (!preserveFocus) this.focusedSource = undefined;
    this.presentation = undefined; this.baseline = undefined; this.bubbleTicket = undefined;
    this.bubbleUntil = 0; this.dismissed = undefined;
    this.clockUntil.clear();
    this.navigationDesign = undefined;
    this.resetDensity();
  }

  refresh(): void {
    // Invalidate any outstanding SDK acknowledgement and drop the old snapshot and text.
    // Keep only the popup cursor, so a refresh cannot resurrect a dismissed or expired popup.
    super.clear();
    this.presentation = undefined;
    this.clockUntil.clear();
    this.navigationDesign = undefined;
    this.resetDensity();
  }

  private get bubble() {
    const bubble = this.presentation?.bubble;
    return bubble && bubble.ticket > (this.baseline ?? Infinity) && bubble.ticket !== this.dismissed && this.now() < this.bubbleUntil
      ? bubble : undefined;
  }
  get redrawAfter(): number {
    const now = this.now();
    const next = Math.min(this.bubble ? this.bubbleUntil : Infinity,
      ...[...this.clockUntil.values()].filter(at => at > now));
    return Number.isFinite(next) ? Math.ceil(next - now) + 1 : 0;
  }

  syncPresentation(next?: DailyPresentation, transitMs = 0): boolean {
    const before = this.presentation, previousBubble = this.bubble?.ticket;
    if (next && this.baseline === undefined) this.baseline = next.arrival;
    const deadline = this.now() + Math.max(0, (next?.bubble?.remainingMs ?? 0) - transitMs);
    const ticket = next?.bubble?.ticket;
    this.bubbleUntil = ticket === this.bubbleTicket ? Math.min(this.bubbleUntil, deadline) : deadline;
    this.bubbleTicket = ticket;
    const now = this.now();
    const oldClock = this.clockUntil;
    this.clockUntil = new Map(next?.contexts?.flatMap(context => context.clockTtlMs ?
      [[context.id, now + Math.max(0, context.clockTtlMs - transitMs)] as const] : []));
    const fresh = (values: Map<string, number>) => [...values].filter(([, until]) => until > now).map(([id]) => id).join(',');
    const values = (presentation?: DailyPresentation) =>
      JSON.stringify(presentation?.contexts?.map(({ clockTtlMs: _ttl, ...context }) => context) ?? []);
    this.presentation = next;
    return before?.pin !== next?.pin || before?.primary !== next?.primary ||
      previousBubble !== this.bubble?.ticket || before?.bubble?.id !== next?.bubble?.id ||
      before?.pages?.join(',') !== next?.pages?.join(',') || before?.mode !== next?.mode ||
      before?.phoneBattery !== next?.phoneBattery || before?.locale !== next?.locale || before?.clock !== next?.clock || values(before) !== values(next) || fresh(oldClock) !== fresh(this.clockUntil) ||
      JSON.stringify(before?.icons) !== JSON.stringify(next?.icons) ||
      JSON.stringify(before?.labels) !== JSON.stringify(next?.labels) || before?.design?.fingerprint !== next?.design?.fingerprint;
  }

  get phoneBattery(): number | null { return this.available ? this.presentation?.phoneBattery ?? null : null; }

  dismissBubble(): boolean {
    const visible = this.available && this.bubble;
    if (!visible) return false;
    this.dismissed = visible.ticket;
    return true;
  }

  redrawNext(): void { this.available = false; }

  setMode(detail: HudDetail): void {
    if (detail === 'auto' && !this.allowAuto) detail = 'compact';
    if (detail === this.detail) return;
    this.detail = detail; this.index = 0;
    this.resetDensity();
  }

  move(delta: number): boolean {
    if (!this.cardId || (this.detail === 'auto' ? !this.autoExpanded : this.mode !== 'expanded')) return false;
    const before = this.index;
    this.index = Math.max(0, this.index + delta);
    this.frame();
    return this.index !== before;
  }

  private pinnedPages() {
    return this.presentation?.pages?.flatMap(id =>
      this.snapshot?.cards.find(card => card.kind !== 'removed' && card.id === id) ?? []) ?? [];
  }

  nextApp(): boolean {
    if (!this.available) return false;
    const pages = this.pinnedPages();
    if (pages.length < 2) return false;
    const current = pages.findIndex(card => card.id === this.cardId);
    this.focusedSource = pages[(current + 1) % pages.length].source;
    this.index = 0;
    return true;
  }

  private view(card: ContentCard, expanded: boolean): ContextView | undefined {
    if (!this.contextual) return;
    return contextualView(card, this.presentation?.contexts?.find(item => item.id === card.id), expanded,
      (this.clockUntil.get(card.id) ?? 0) > this.now());
  }

  private basicIcon(card: ContentCard): ContextIcon | undefined {
    const icons = this.presentation?.icons;
    if (!icons || card.level < 1 || card.kind === 'removed') return;
    return icons.find(item => item.id === card.id && item.version === card.version)?.icon ?? 'notice';
  }

  private measure(card: ContentCard, visual: ContextView | undefined, icon: ContextIcon | undefined,
    design: HudDesign | undefined, expanded: boolean, popup: boolean) {
    const category = visual?.template ?? 'GENERIC';
    const selected = layoutFor(design, category, icon);
    const critical = category === 'NAVIGATION' || category === 'TRANSIT';
    const configured = selected.layout && layoutCapacity(selected.layout);
    const layout = critical && configured && (configured.columns < 28 || configured.lines < (expanded ? 4 : 3))
      ? undefined : selected.layout;
    const pixels = critical && selected.pixels && /^0+$/.test(selected.pixels) ? undefined : selected.pixels;
    const capacity = layout && layoutCapacity(layout);
    const width = capacity?.columns ?? (visual || icon ? 28 : 34);
    let copy: string[];
    if (visual) copy = visual.lines.flatMap(line => wrap(line, width));
    else {
      const { title, body } = authorizedCopy(card, expanded, popup);
      const headline = card.level === 1 ? t('hud.newAllowed') : title || (body ? '' : t('hud.noText'));
      // 18.7: like the contextual templates since 18.6A, append the authorised text that adds something (the collapsed
      // text in Ampliada, the expanded fields in Compacta/Automática), with the same L2-L4 gates and the same dedup.
      // A conversation still shows its latest message first (authorizedCopy) and then the rest.
      const extra = card.level >= 3 ? secondaryLines(card, [title, body], false) : [];
      copy = [...wrap(headline, width), ...wrap(body, width), ...extra.flatMap(line => wrap(line, width))];
    }
    const limit = expanded ? capacity?.lines ?? (visual ? 4 : 5) :
      capacity ? Math.min(3, capacity.lines) : visual ? 3 : 4;
    return { layout, pixels, copy, limit };
  }

  private measureForAuto(card: ContentCard, visual: ContextView | undefined, icon: ContextIcon | undefined,
    design: HudDesign | undefined, expanded: boolean, popup: boolean) {
    const mode = expanded ? 'expanded' : 'compact';
    const previous = this.measurements[mode];
    if (previous && previous.card === card && previous.design?.fingerprint === design?.fingerprint &&
        previous.icon === icon && previous.popup === popup && previous.visual?.template === visual?.template &&
        previous.visual?.lines.length === visual?.lines.length &&
        previous.visual?.lines.every((line, index) => line === visual?.lines[index]) !== false) return previous.result;
    const result = this.measure(card, visual, icon, design, expanded, popup);
    this.measurements[mode] = { card, visual, icon, design, popup, result };
    return result;
  }

  frame(): HudFrame {
    if (!this.available) return statusFrame(this.mode, 'waiting');
    const active = this.snapshot?.cards.filter(item => item.kind !== 'removed') ?? [];
    const pages = this.pinnedPages();
    const focused = pages.find(item => item.source === this.focusedSource);
    if (!focused) this.focusedSource = undefined;
    const primary = focused ?? pages[0] ?? active.find(item => item.id === this.presentation?.primary);
    const multi = this.presentation?.pages !== undefined;
    const incoming = this.bubble;
    const bubble = incoming && (primary || multi) ? active.find(item => item.id === incoming.id) : undefined;
    const temporary = !primary && this.presentation?.mode === 'automatic' ? bubble : undefined;
    // A priority alert over a HUD without a pinned card is drawn as a full, dismissible card in every density
    // (18.7): the bubble-only frame below capped it at three lines and dropped the authorised detail.
    const standalone = multi && !primary && !temporary ? bubble : undefined;
    const alert = bubble && !temporary ? authorizedCopy(bubble, false, true) : undefined;
    const alertView = bubble && !temporary ? this.view(bubble, false) : undefined;
    const message = bubble && (alertView?.template === 'MESSAGE' || bubble.context === 'MESSAGE' ||
      bubble.advanced?.texts.some(item => item.origin === 'MESSAGING_LATEST'));
    const snippet = alert ? wrap(message ? alert.body || alert.title : alertView?.brief || alert.title || alert.body)[0] : undefined;
    const previewLength = Math.min(message ? 15 : 9, Array.from(snippet ?? '').length);
    const bubbleNameWidth = Math.min(18, 21 - previewLength);
    const bubbleText = bubble && alert ? abbreviate([
      '+ ' + this.sourceName(bubble, bubbleNameWidth), snippet,
    ].filter(Boolean).join(' · '), 26) : undefined;
    const card = primary ?? temporary ?? standalone ?? (multi ? undefined : active.at(-1));
    if (!card) {
      this.index = 0; this.cardId = '';
      this.navigationDesign = undefined;
      this.resetDensity();
      if (bubble && alert) {
        // 19B.1A.1: a priority alert without a card also uses the layout its category resolves to (own template or
        // the General master), so it appears where the user placed the elements instead of at the original positions.
        const alertLayout = layoutFor(this.presentation?.design, alertView?.template ?? 'GENERIC').layout;
        const columns = alertLayout ? layoutCapacity(alertLayout).columns : undefined;
        return { mode: this.mode, header: '', ...alertLayout ? { layout: alertLayout } : {},
          body: (alertView ? alertView.lines.flatMap(line => wrap(line, columns ?? 28)).slice(0, 3) :
            [...wrap(alert.title, columns), ...wrap(alert.body, columns)].slice(0, 4)).join('\n'),
          template: alertView?.template, contextState: alertView?.state,
          contextIcon: alertView?.icon ?? this.basicIcon(bubble), ...alertView?.mirrored ? { iconMirrored: true } : {}, contextLabel: alertView?.label,
          footer: t('hud.tapToHide'), hasContent: true, bubble: bubbleText, clock: localClock(new Date()),
          notice: { id: bubble.id, version: bubble.version } };
      }
      const base = baseLayout(this.presentation?.design);
      return { ...statusFrame(this.mode, 'empty'), ...hasPlacement(base) ? { layout: base } : {} };
    }
    const automatic = this.detail === 'auto';
    let expanded = this.mode === 'expanded';
    let visual = this.view(card, expanded);
    if (card.id !== this.cardId || visual?.template !== this.template || visual?.state !== this.contextState) {
      if (card.id !== this.cardId || visual?.template !== this.template) this.resetDensity();
      this.cardId = card.id;
      this.template = visual?.template;
      this.contextState = visual?.state;
      this.index = 0;
    }
    const icon = visual?.icon ?? this.basicIcon(card);
    const category = visual?.template ?? 'GENERIC';
    if (category === 'NAVIGATION' || category === 'TRANSIT') {
      if (this.navigationDesign?.id !== card.id) this.navigationDesign = { id: card.id, design: this.presentation?.design };
    } else this.navigationDesign = undefined;
    const design = this.navigationDesign ? this.navigationDesign.design : this.presentation?.design;
    const popup = Boolean(temporary || standalone);
    let measured = automatic ? this.measureForAuto(card, visual, icon, design, false, popup) :
      this.measure(card, visual, icon, design, expanded, popup);
    if (automatic) {
      // Keep one line of headroom before shrinking the same card, even during rapid updates.
      expanded = measured.copy.length > measured.limit || this.autoExpanded && measured.copy.length === measured.limit;
      if (expanded !== this.autoExpanded) this.index = 0;
      this.autoExpanded = expanded;
      if (expanded) {
        visual = this.view(card, true);
        measured = this.measureForAuto(card, visual, icon, design, true, popup);
      } else delete this.measurements.expanded;
    }
    const { layout, pixels, copy, limit } = measured;
    let content: string;
    let detail: string;
    if (expanded) {
      const linesPerPage = limit;
      const pageCount = Math.max(1, Math.ceil(copy.length / linesPerPage));
      this.index = Math.min(this.index, pageCount - 1);
      content = copy.slice(this.index * linesPerPage, (this.index + 1) * linesPerPage).join('\n');
      detail = pageCount > 1 ? t('hud.swipe', { page: this.index + 1, count: pageCount }) : '';
    } else {
      const visible = copy.slice(0, limit);
      if (copy.length > visible.length) visible[visible.length - 1] = abbreviate(visible.at(-1)!, 30).replace(/\.{3}$/u, '') + '...';
      content = visible.join('\n');
      detail = copy.length > visible.length ? t('hud.openExpanded') : '';
    }
    const page = pages.findIndex(item => item.id === card.id);
    const fixed = page >= 0 || card.id === this.presentation?.pin;
    const footer = [
      bubble ? '' : pages.length > 1 && page >= 0 ? t('hud.tapPages', { page: page + 1, count: pages.length }) : '',
      detail, bubble ? t('hud.tapToHide') : '',
    ].filter(Boolean).join(' / ');
    const titleColumns = hasPlacement(layout) ? Math.floor((titleWidth(layout[9]) - (fixed ? 22 : 0) - 8) / 15) : 26;
    const header = standalone ? '' : this.sourceName(card, Math.min(fixed ? 23 : 26, titleColumns));
    return { mode: expanded ? 'expanded' : 'compact', header, body: content, footer, hasContent: true, pinned: fixed,
      template: visual?.template, contextState: visual?.state, waitingForContext: visual?.waitingForContext,
      contextIcon: icon, ...visual?.mirrored ? { iconMirrored: true } : {}, contextLabel: visual?.label, layout, iconPixels: pixels,
      temporary: Boolean(temporary), bubble: temporary || !bubbleText ? undefined : abbreviate(bubbleText, Math.min(26, titleColumns)), clock: localClock(new Date()),
      notice: { id: card.id, version: card.version } };
  }

  private sourceName(card: ContentCard, max: number): string {
    const name = this.presentation?.labels?.find(item => item.id === card.id && item.version === card.version)?.name;
    return name && name !== card.source ? abbreviate(name, max) : abbreviatePackage(card.source, max);
  }
}
