// SPDX-License-Identifier: GPL-3.0-only
import { ContentReceiver, type ContentCard, type FieldValue } from './content-sync-model';
import { t, tn } from './i18n';
export interface Presentation { density: 'compact' | 'expanded'; notices: boolean }
export const DEFAULT_PRESENTATION: Presentation = { density: 'compact', notices: true };
export function presentationFromQuery(query: string): Presentation {
  const p = new URLSearchParams(query);
  return { density: p.get('density') === 'expanded' ? 'expanded' : 'compact', notices: p.get('notices') !== '0' };
}
const clean = (s: string) => s.replace(/[\u0000-\u001f\u007f-\u009f\u202a-\u202e\u2066-\u2069]/g, ' ').replace(/\s+/g, ' ').trim();
function lines(text: string, limit: number): string[] {
  const result: string[] = []; let line = '';
  for (const word of clean(text).split(' ')) for (const part of word.match(/.{1,40}/gu) ?? []) {
    if (Array.from(line + ' ' + part).length > 40) { if (line) result.push(line); line = ''; }
    line = line ? line + ' ' + part : part;
  }
  if (line) result.push(line);
  const clipped = result.slice(0, limit);
  if (result.length > limit && clipped.length) clipped[clipped.length - 1] = Array.from(clipped.at(-1)!).slice(0, 37).join('') + '...';
  return clipped;
}
const accessible = (f?: FieldValue) => f?.access === 'ACCESSIBLE' ? f.values.join(' ') : '';
export function authorizedCopy(card: ContentCard, expanded = false, preferLatestMessage = false) {
  const title = card.level >= 2 ? accessible(card.fields.TITLE) || accessible(card.fields.BIG_TITLE) ||
    (card.level === 4 ? card.advanced?.texts.find(x => x.role === 'TITLE')?.text || '' : '') : '';
  const standard = accessible(card.fields.TEXT);
  const long = card.level === 4 ? accessible(card.fields.BIG_TEXT) || accessible(card.fields.TEXT_LINES) : '';
  const fallback = card.level === 4 ? card.advanced?.texts.filter(x => x.role !== 'TITLE').map(x => x.text).join(' ') || '' : '';
  const latest = preferLatestMessage && card.level === 4
    ? card.advanced?.texts.find(item => item.origin === 'MESSAGING_LATEST' && item.role === 'MESSAGE')?.text : undefined;
  const body = card.level >= 3 ? latest || (expanded ? long || standard : standard || long) || fallback : '';
  return { title, body };
}
/**
 * Every authorised text of a card, in priority order, for contextual templates (phase 18.6A).
 * Same level gates as authorizedCopy: title from L2, TEXT from L3; BIG_TEXT, TEXT_LINES, SUB_TEXT/SUMMARY/INFO and
 * public RemoteViews text (Lectura ampliada) only at L4, and only fields Android marked ACCESSIBLE. It never reads another field.
 */
export function authorizedTexts(card: ContentCard): string[] {
  if (card.level < 2 || card.kind === 'removed') return [];
  const title = accessible(card.fields.TITLE) || accessible(card.fields.BIG_TITLE) ||
    (card.level === 4 ? card.advanced?.texts.find(x => x.role === 'TITLE')?.text || '' : '');
  if (card.level < 3) return [title].filter(Boolean);
  const standard = accessible(card.fields.TEXT);
  const lines = card.fields.TEXT_LINES?.access === 'ACCESSIBLE' ? card.fields.TEXT_LINES.values : [];
  const long = card.level === 4 ? [accessible(card.fields.BIG_TEXT), ...lines] : [];
  // Public text read with the user's separate "Lectura ampliada" consent (L4 only); the latest message goes first.
  const visual = card.level === 4 ? [...(card.advanced?.texts ?? [])]
    .sort((a, b) => Number(b.origin === 'MESSAGING_LATEST') - Number(a.origin === 'MESSAGING_LATEST'))
    .filter(x => x.role !== 'TITLE').map(x => x.text) : [];
  const info = card.level === 4 ? [accessible(card.fields.SUB_TEXT), accessible(card.fields.SUMMARY), accessible(card.fields.INFO)] : [];
  return [title, standard, ...long, ...visual, ...info].map(text => text.trim()).filter(Boolean);
}
/** One fallback for every category. Presentation never grants another field. */
export function genericCard(card: ContentCard, count: number, settings: Presentation, notice?: string): string {
  if (card.kind === 'removed') return ['GLANCENATIVE', t('card.allClear'), t('card.none')].join('\n');
  const { title, body } = authorizedCopy(card);
  const content = ['GLANCENATIVE', lines(card.source, 1)[0] || card.app, notice || t('card.notification')];
  if (card.level === 1) content.push(t('hud.newAllowed'));
  else {
    if (title) content.push(...lines(title, 1));
    if (body) content.push(...lines(body, settings.density === 'expanded' ? 3 : 1));
    if (!title && !body) content.push(t('card.noTextAvailable'));
    const seconds = card.structured?.reportedSeconds;
    if (settings.density === 'expanded' && card.level >= 3 && seconds && /^\d{1,5}$/.test(seconds.value) &&
        seconds.fields.every(f => card.fields[f]?.access === 'ACCESSIBLE')) content.push(t('card.published', { seconds: seconds.value }));
    else if (settings.density === 'expanded' && card.level === 4) {
      const info = accessible(card.fields.SUB_TEXT) || accessible(card.fields.SUMMARY) || accessible(card.fields.INFO);
      if (info) content.push(...lines(info, 1));
    }
  }
  return [...content.slice(0, 7), tn('card.active', count)].join('\n');
}

/** The event-capturing text container scrolls on the G2 when the expanded text overflows. */
export function wearableCard(card: ContentCard, count: number, settings: Presentation, notice?: string): string {
  if (card.kind === 'removed') return ['GLANCENATIVE', t('card.allClear'), t('card.none')].join('\n');
  const { title, body } = authorizedCopy(card, settings.density === 'expanded');
  const source = lines(card.source, 1)[0] || card.app;
  const status = tn('card.active', count);
  const content = ['GLANCENATIVE', source + (notice ? ' · ' + notice : ''), ''];
  if (card.level === 1) content.push(t('hud.newAllowed'));
  else {
    if (title) content.push(...lines(title, settings.density === 'expanded' ? 4 : 2));
    if (body) content.push(...lines(body, settings.density === 'expanded' ? 48 : 3));
    if (!title && !body) content.push(t('card.noTextAvailable'));
  }
  return [...content, '', status].join('\n');
}
export class GenericContentReceiver extends ContentReceiver {
  private lastSequence = -1;
  private noticeUntil = 0;
  diagnostic = false;
  constructor(public presentation: Presentation = { ...DEFAULT_PRESENTATION }, private readonly now = () => performance.now(),
    private readonly habitual = false) { super(habitual); }
  get noticePending(): boolean { return this.presentation.notices && this.available && this.now() < this.noticeUntil; }
  override clear(): void { super.clear(); this.lastSequence = -1; this.noticeUntil = 0; }
  override content(): string {
    if (this.available && this.sequence !== this.lastSequence) { this.lastSequence = this.sequence; this.noticeUntil = this.now() + 3000; }
    if (this.diagnostic) return super.content();
    if (!this.available) return ['GLANCENATIVE', t('card.offline'), t('card.pairFromPhone'), t('card.doubleTapExit')].join('\n');
    const card = [...(this.snapshot?.cards ?? [])].reverse().find(c => c.kind !== 'removed');
    if (!card) { this.noticeUntil = 0; return ['GLANCENATIVE', t('card.allClear'), t('card.none'), t('card.connected')].join('\n'); }
    const render = this.habitual ? wearableCard : genericCard;
    return render(card, this.cardCount, this.presentation, this.noticePending ? card.kind === 'created' ? t('card.new') : t('card.updated') : undefined);
  }
}
