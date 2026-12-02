import type { DailyEnvelope } from './durable-client';
import type { HudFrame } from './daily-hud';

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
    return `${card.id}/v${card.version} · L${card.level} · ${card.kind} · ${context?.template ?? 'sin contexto'}${
      context?.template === 'NAVIGATION' ? ` · ${['turn', 'straight', 'uturn', 'walk'].includes(turn ?? '') ? turn : '?'}${
        direction === 'left' || direction === 'right' ? '/' + direction : ''} · distancia ${context.fields.DISTANCE ? 'sí' : 'no'} · instrucción ${context.fields.INSTRUCTION ? 'sí' : 'no'}` : ''} · campos ${fields.join('/') || '—'}`;
  });
  let text = [`Firma validada · formato ${envelope.protocol} · estado v${envelope.content.sequence} · omitidos ${envelope.omitted} · interrupción ${envelope.gap ? 'sí' : 'no'}${changedInstance ? ' · canal nuevo' : ''}`,
    `Páginas ${p?.pages?.length ?? 0} · burbuja ${p?.bubble?.id ?? '—'}`, ...cards].join('\n');
  if (!official) text += `\nPlugin · consulta y verificación ${Math.round(transitMs)} ms`;
  return text;
}

/** One line per drawing, plus the optional timing line. `contextAccepted` is the painted state of the context icon. */
export function drawingTraceText(frame: HudFrame, operation: string, contextAccepted: boolean, contextImageResult: string, timing?: string): string {
  const notice = frame.notice;
  let text = `Pantalla ${notice ? `${notice.id}/v${notice.version}` : 'sin aviso'} · ${frame.template ?? 'genérica'} · ${frame.mode}${frame.bubble ? ' · con burbuja' : ''} · SDK ${operation}${frame.contextIcon ? ` · icono ${frame.contextIcon}: ${contextAccepted ? 'aceptado' : contextImageResult || 'no enviado'}` : ''}`;
  if (timing) text += '\n' + timing;
  return text;
}
