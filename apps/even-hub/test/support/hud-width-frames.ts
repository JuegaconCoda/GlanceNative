import fixture from '../fixtures/context-hud-created.json';
import { parseDailyEnvelope } from '../../src/durable-client';
import { DailyHudReceiver, OFFICIAL_GLASSES_ADDRESS, hudContainers, statusFrame, type HudFrame, type HudMode } from '../../src/daily-hud';
import { formatClock, setEnvironment, type Locale } from '../../src/i18n';
import { card, corpusContexts } from './i18n-corpus';
import type { HudContext } from '../../src/context-hud';

/**
 * Phase 19E.3 (I8): every screen the plugin draws itself, in one language, as the native text containers it sends
 * (hudContainers), so the measured pixel width of each line can be checked against the inner width of its container.
 * Contextual screens go through DailyHudReceiver exactly as in the plugin (protocol 5 envelope with one context).
 */
export interface WidthRegion { name: string; width: number; height: number; padding: number; border: number; content: string }
export interface WidthFrame { id: string; regions: WidthRegion[] }

const states = ['startup', 'unpaired', 'waiting', 'empty', 'removed', 'reconnecting', 'paused', 'error'] as const;
const date = new Date(2026, 11, 16, 21, 45);
const ctx = (item: HudContext) => ({ ...item, id: card.id, version: card.version });
// Extra pinned pages are copies of the card from other (invented) apps: each page is a distinct active app.
const content = (pages: string[]) => ({ ...fixture, cards: [fixture.cards[0], ...pages.slice(1).map((id, index) =>
  ({ ...fixture.cards[0], id, app: `app-${index + 2}`, source: `org.example.page${index + 2}` }))] });
const envelope = (contexts: HudContext[], pages: string[]) => JSON.stringify({
  protocol: 5, omitted: 0, gap: false, content: content(pages), contexts,
  presentation: { mode: 'pinned', pin: card.id, primary: card.id, pages, phoneBattery: null, bubble: null, queued: 0, arrival: 0 },
});

function regions(frame: HudFrame): WidthRegion[] {
  // The context icon and the pin are drawn as images whenever the frame has them: that is the narrowest body.
  // The clock shows the current time; its widest values are measured apart (clockProbes) so the line set is stable.
  return hudContainers(frame, true, true, !!frame.contextIcon).map(region => ({
    name: region.containerName, width: region.width, height: region.height,
    padding: region.paddingLength ?? 0, border: region.borderWidth ?? 0,
    content: region.containerName === 'ei-clock' && region.content ? CLOCK : region.content,
  }));
}

async function receiverFrame(mode: HudMode, contexts: HudContext[], pages: string[]): Promise<HudFrame> {
  const receiver = new DailyHudReceiver(() => 0, true);
  receiver.setMode(mode);
  const parsed = parseDailyEnvelope(envelope(contexts, pages));
  if (parsed.protocol === 1) throw new Error('the width frames need a presentation');
  receiver.syncPresentation(parsed.presentation);
  await receiver.receive(JSON.stringify(parsed.content), async () => {});
  return receiver.frame();
}

/** All frames of [locale]; the environment is left at Spanish afterwards. */
export async function widthFrames(locale: Locale): Promise<WidthFrame[]> {
  setEnvironment({ locale, clock: '24' });
  try {
    const frames: WidthFrame[] = [];
    for (const mode of ['compact', 'expanded'] as HudMode[]) {
      for (const state of states) for (const hint of [undefined, OFFICIAL_GLASSES_ADDRESS])
        frames.push({ id: `${mode}|status|${state}|${hint ? 'official' : 'default'}`, regions: regions(statusFrame(mode, state, date, hint)) });
      for (const [id, item] of Object.entries(corpusContexts))
        frames.push({ id: `${mode}|context|${id}`, regions: regions(await receiverFrame(mode, [ctx(item)], [card.id])) });
      frames.push({ id: `${mode}|card|plain`, regions: regions(await receiverFrame(mode, [], [card.id])) });
      // Three pinned pages put the "n/N Toca" counter (and in Ampliada the page counter) in the footer.
      frames.push({ id: `${mode}|card|pages`, regions: regions(await receiverFrame(mode, [], [card.id, 'n-002', 'n-003'])) });
    }
    return frames;
  } finally { setEnvironment({ locale: 'es' }); }
}

/** Placeholder of the clock container; checked against the widest clock of every language and format. */
export const CLOCK = '{clock}';
const widest = [new Date(2026, 11, 16, 23, 58), new Date(2026, 11, 16, 12, 58), new Date(2026, 11, 16, 10, 58)];
export const clockProbes = [...new Set((['es', 'en'] as const).flatMap(locale => (['12', '24'] as const).flatMap(clock =>
  widest.map(date => formatClock(date, { locale, clock })))))].sort();

/** Every distinct line of every container, both languages: what the simulator has to measure. */
export async function widthLines(): Promise<string[]> {
  const lines = new Set<string>();
  for (const locale of ['es', 'en'] as const) for (const frame of await widthFrames(locale))
    for (const region of frame.regions) for (const line of region.content.split('\n')) if (line.trim() && line !== CLOCK) lines.add(line);
  for (const probe of clockProbes) lines.add(probe);
  return [...lines].sort();
}
