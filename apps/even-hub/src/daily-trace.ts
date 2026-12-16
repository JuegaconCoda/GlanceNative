import type { DailyEnvelope } from './durable-client';
import type { HudFrame } from './daily-hud';
import { t } from './i18n';

// 19E.3: maneuver identifiers the trace names (codes, not text). exit/roundabout/merge come from Android 0.9.5.
const MANEUVERS = ['turn', 'straight', 'uturn', 'walk', 'exit', 'roundabout', 'merge'];

/**
 * Text of the opt-in navigation trace shown on the phone page (phase 18.5B-7, moved verbatim from daily.ts).
 * It only formats; daily.ts still decides when to trace and where the text goes. Nothing here reaches the glasses.
 *
 * Privacy contract kept: cards are described by alias, version, level, kind, template and the *names* of accessible
 * fields. Instruction and distance are reported only as present/absent, and direction only as left/right; no field
 * value, title, body or pairing material is ever copied into the trace.
 */
export function snapshotTraceText(envelope: DailyEnvelope, changedInstance: boolean, transitMs: number, official: boolean): string {
  const p = envelope.protocol === 1 ? undefined : envelope.presentation;
  const cards = envelope.content.cards.map(card => {
    const context = p?.contexts?.find(candidate => candidate.id === card.id);
    const turn = context?.fields.MANEUVER;
    const direction = context?.fields.DIRECTION;
    const fields = Object.entries(card.fields).filter(([, field]) => field?.access === 'ACCESSIBLE').map(([name]) => name);
    const yes = (value: unknown) => t(value ? 'trace.yes' : 'trace.no');
    return `${card.id}/v${card.version} · L${card.level} · ${card.kind} · ${context?.template ?? t('trace.noContext')}${
      context?.template === 'NAVIGATION' ? ' · ' + t('trace.card', { card: `${MANEUVERS.includes(turn ?? '') ? turn : '?'}${
        direction === 'left' || direction === 'right' ? '/' + direction : ''}`, distance: yes(context.fields.DISTANCE), instruction: yes(context.fields.INSTRUCTION) }) : ''}${
      t('trace.fields', { fields: fields.join('/') || '—' })}`;
  });
  let text = [t('trace.signature', { protocol: envelope.protocol, sequence: envelope.content.sequence, omitted: envelope.omitted,
    gap: t(envelope.gap ? 'trace.yes' : 'trace.no') }) + (changedInstance ? t('trace.newChannel') : ''),
  t('trace.pages', { pages: p?.pages?.length ?? 0, bubble: p?.bubble?.id ?? '—' }), ...cards].join('\n');
  if (!official) text += '\n' + t('trace.transit', { ms: Math.round(transitMs) });
  return text;
}

/** One line per drawing, plus the optional timing line. `contextAccepted` is the painted state of the context icon. */
export function drawingTraceText(frame: HudFrame, operation: string, contextAccepted: boolean, contextImageResult: string, timing?: string): string {
  const notice = frame.notice;
  let text = t('trace.screen', { notice: notice ? `${notice.id}/v${notice.version}` : t('trace.noNotice'), template: frame.template ?? t('trace.genericTemplate'),
    mode: frame.mode }) + (frame.bubble ? t('trace.withBubble') : '') + t('trace.sdk', { operation }) +
    (frame.contextIcon ? t('trace.icon', { icon: frame.contextIcon, result: contextAccepted ? t('trace.accepted') : contextImageResult || t('trace.notSent') }) : '');
  if (timing) text += '\n' + timing;
  return text;
}
