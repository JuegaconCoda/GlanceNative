import type { ContentCard } from './content-sync-model';
import { authorizedCopy, authorizedTexts } from './generic-card';

const templates = {
  WORKOUT: { states: ['EXERCISE', 'WORKOUT_ENDED'], fields: ['EXERCISE', 'SET', 'SET_TOTAL', 'REPETITIONS', 'WEIGHT', 'WEIGHT_UNIT'] },
  REST: { states: ['REST_ACTIVE', 'REST_ENDED', 'REST_CANCELLED'], fields: ['REMAINING_SECONDS'] },
  NAVIGATION: { states: ['NAVIGATING', 'ARRIVED'], fields: ['MANEUVER', 'DIRECTION', 'DISTANCE', 'INSTRUCTION', 'NEXT_POINT', 'DESTINATION'] },
  TRANSIT: { states: ['BOARDING', 'ALIGHTING'], fields: ['TRANSPORT_MODE', 'LINE', 'STOP', 'INSTRUCTION', 'DESTINATION'] },
  TIMER: { states: ['TIMER_ACTIVE', 'TIMER_PAUSED', 'TIMER_ENDED'], fields: ['REMAINING_SECONDS', 'DURATION_SECONDS'] },
  MESSAGE: { states: ['MESSAGE_RECEIVED'], fields: [] },
  CALL: { states: ['CALL_INCOMING', 'CALL_ONGOING', 'CALL_MISSED'], fields: [] },
  MEDIA: { states: [], fields: [] },
} as const;

export type TemplateId = keyof typeof templates;
type Field = typeof templates[TemplateId]['fields'][number];
export const legacyConfiguredIcons = ['stop', 'weight', 'call', 'message', 'timer', 'media', 'bank'] as const;
export const configuredIcons = [...legacyConfiguredIcons, 'bus', 'calendar', 'tasks', 'car', 'home', 'parcel', 'weather',
  'download', 'transfer', 'shield', 'email', 'sports', 'notice'] as const;
export type ConfiguredIcon = typeof configuredIcons[number];
export type ContextIcon = ConfiguredIcon | 'rest' | 'clock' | 'check' | 'straight' | 'left' | 'right' | 'uturn' | 'arrival' |
  'train' | 'metro';

export interface HudContext {
  id: string;
  version: number;
  template: TemplateId;
  state: string | null;
  fields: Partial<Record<Field, string>>;
  clockTtlMs: number | null;
}

const record = (v: unknown): v is Record<string, unknown> => !!v && typeof v === 'object' && !Array.isArray(v);
const seconds = (v?: string): number | undefined =>
  v && /^\d{1,5}$/.test(v) && Number(v) > 0 && Number(v) <= 86400 ? Number(v) : undefined;

/** Called only after the signed envelope is verified. Keep unknown layouts on the generic card. */
export function parseHudContexts(raw: unknown, cards: ContentCard[], visible: ReadonlySet<string>, minimumLevel = 4): HudContext[] {
  if (!Array.isArray(raw) || raw.length > 8) throw new Error('context-count');
  const seen = new Set<string>();
  const contexts: HudContext[] = [];
  for (const entry of raw) {
    if (!record(entry) || Object.keys(entry).sort().join(',') !== 'clockTtlMs,fields,id,state,template,version' ||
        typeof entry.id !== 'string' || seen.has(entry.id) || !visible.has(entry.id) ||
        !cards.some(card => card.id === entry.id && card.version === entry.version && card.level >= minimumLevel && card.kind !== 'removed')) {
      throw new Error('context-identity');
    }
    seen.add(entry.id);
    if (typeof entry.template !== 'string' || !Object.hasOwn(templates, entry.template)) continue;
    const template = entry.template as TemplateId;
    const definition = templates[template];
    if ((entry.state !== null && (typeof entry.state !== 'string' || !(definition.states as readonly string[]).includes(entry.state))) ||
        !record(entry.fields) || Object.entries(entry.fields).some(([key, value]) =>
          !(definition.fields as readonly string[]).includes(key) || typeof value !== 'string' || !value.trim() || value.length > 120)) continue;
    const fields = entry.fields as HudContext['fields'];
    const countdown = fields.REMAINING_SECONDS !== undefined;
    const ttl = entry.clockTtlMs;
    if (countdown ? typeof ttl !== 'number' || !Number.isInteger(ttl) || ttl < 1 || ttl > 6000 ||
        seconds(fields.REMAINING_SECONDS) === undefined || !['REST_ACTIVE', 'TIMER_ACTIVE'].includes(String(entry.state))
      : ttl !== null) continue;
    contexts.push({ id: entry.id, version: Number(entry.version), template, state: entry.state, fields, clockTtlMs: ttl as number | null });
  }
  return contexts;
}

export interface ContextView {
  template: TemplateId;
  state: HudContext['state'];
  waitingForContext?: boolean;
  icon: ContextIcon;
  label: string;
  lines: string[];
  brief: string;
}

// Phase 18.6A: "maximum useful, authorised information with minimum visual clutter". A template's own lines stay
// first; the card's authorised text follows, split into sentences and kept only when it adds words not already
// shown. Matching is by word, accent- and case-insensitive, with a few equivalences so "Set 3 of 4" does not repeat
// "Serie 3/4". Nothing is invented and no field beyond authorizedTexts() is read.
const STOP_WORDS = new Set(['a', 'al', 'and', 'con', 'de', 'del', 'e', 'el', 'en', 'for', 'la', 'las', 'los', 'of', 'the', 'to', 'with', 'x', 'y']);
const SAME_WORD: Record<string, string> = { set: 'serie', sets: 'serie', series: 'serie', rep: 'reps', repetitions: 'reps',
  repeticion: 'reps', repeticiones: 'reps', kgs: 'kg', lbs: 'lb' };
// Words that only restate a countdown. Under REST/TIMER a sentence made only of these and numbers repeats the timer
// (often an older value), so it is not shown again.
const TIME_WORDS = new Set(['descanso', 'falta', 'faltan', 'h', 'hora', 'horas', 'hour', 'hours', 'left', 'min', 'mins', 'minuto',
  'minutos', 'minute', 'minutes', 'queda', 'quedan', 'remaining', 'rest', 'restan', 's', 'sec', 'secs', 'second', 'seconds', 'seg',
  'segundo', 'segundos', 'temporizador', 'tiempo', 'time', 'timer']);
// 18.7 (owner's request): show all the authorised text that adds something; Ampliada pages it and Compacta points to
// Ampliada. The signed wire already bounds every field (see content-sync-model), so this is only a defensive bound.
const SECONDARY_BOUND = 32;
const words = (text: string) => text.normalize('NFD').replace(/\p{M}/gu, '').toLowerCase().split(/[^\p{L}\p{N}]+/u)
  .filter(Boolean).map(word => SAME_WORD[word] ?? word).filter(word => !STOP_WORDS.has(word));
const sentences = (text: string) => text.split(/\n+|(?<=[.!?])\s+|\s+[·•|]\s+/u).map(part => part.trim()).filter(Boolean);

export function secondaryLines(card: ContentCard, shown: string[], countdown: boolean): string[] {
  const known = new Set(words(shown.join(' ')));
  const result: string[] = [];
  for (const text of authorizedTexts(card)) for (const sentence of sentences(text)) {
    const tokens = words(sentence);
    if (!tokens.length || tokens.every(word => known.has(word))) continue;
    // A countdown restatement is made only of time words and numbers AND names a time ("Remaining: 20 s", "0:42");
    // a bare number such as a "60 %" progress is kept.
    if (countdown && tokens.every(word => TIME_WORDS.has(word) || /^\d+$/u.test(word)) &&
        (tokens.some(word => TIME_WORDS.has(word)) || /\d:\d\d/u.test(sentence))) continue;
    result.push(sentence);
    tokens.forEach(word => known.add(word));
    if (result.length === SECONDARY_BOUND) return result;
  }
  return result;
}

const clock = (value: number) => {
  const tail = String(value % 60).padStart(2, '0');
  const minutes = Math.floor(value / 60);
  return minutes < 60 ? `${minutes}:${tail}` : `${Math.floor(minutes / 60)}:${String(minutes % 60).padStart(2, '0')}:${tail}`;
};

export function contextualView(card: ContentCard, context: HudContext | undefined, expanded: boolean, fresh: boolean): ContextView | undefined {
  if (!context || card.level < 3 || card.kind === 'removed' || card.id !== context.id || card.version !== context.version) return;
  const { template, fields: f, state } = context;
  const awaitingUpdate = state === null && Object.keys(f).length === 0;
  const view = (icon: ContextIcon, label: string, ...lines: (string | undefined)[]): ContextView => {
    const primary = [...new Set(lines.filter((line): line is string => Boolean(line)))];
    const waitingForContext = awaitingUpdate && (template === 'NAVIGATION' || template === 'TRANSIT' || template === 'WORKOUT');
    // MESSAGE, CALL and MEDIA build their first lines from the authorised copy (latest message first) and, since 18.7,
    // append the rest like every template. A view still waiting for its structured update keeps its placeholder alone,
    // so text of the previous step is not shown as current.
    const secondary = waitingForContext ? [] :
      secondaryLines(card, [label, ...primary], template === 'REST' || template === 'TIMER');
    return { template, state, icon, label, lines: [...primary, ...secondary], brief: primary[0] || label, waitingForContext };
  };
  const time = fresh ? seconds(f.REMAINING_SECONDS) : undefined;
  switch (template) {
    case 'WORKOUT': {
      if (state === 'WORKOUT_ENDED') return view('check', 'Entrenamiento', 'Entrenamiento finalizado');
      if (awaitingUpdate) return view('weight', 'Entrenamiento', 'Esperando actualización');
      const set = /^[1-9]\d{0,2}$/.test(f.SET ?? '') ? Number(f.SET) : undefined;
      const total = /^[1-9]\d{0,2}$/.test(f.SET_TOTAL ?? '') ? Number(f.SET_TOTAL) : undefined;
      if (set !== undefined && total !== undefined && set > total || !f.EXERCISE && set === undefined) return;
      const reps = /^\d{1,3}(?:-\d{1,3})?$/.test(f.REPETITIONS ?? '') ? f.REPETITIONS + ' reps' : '';
      const load = /^\d{1,4}(?:\.\d{1,3})?$/.test(f.WEIGHT ?? '') && /^(kg|lbs?)$/.test(f.WEIGHT_UNIT ?? '')
        ? f.WEIGHT + ' ' + f.WEIGHT_UNIT : '';
      return view('weight', 'Entrenamiento', f.EXERCISE, set === undefined ? undefined : `Serie ${set}${total ? '/' + total : ''}`,
        [reps, load].filter(Boolean).join(' · '));
    }
    case 'REST':
      return view(state === 'REST_ENDED' ? 'check' : time ? 'clock' : 'rest', 'Descanso',
        state === 'REST_ENDED' ? 'Descanso terminado' : state === 'REST_CANCELLED' ? 'Descanso cancelado' :
          time ? 'Restan ' + clock(time) : 'Descanso');
    case 'NAVIGATION': {
      if (state === 'ARRIVED') return view('arrival', 'Navegación', 'Llegada', f.DESTINATION);
      if (awaitingUpdate) return view('stop', 'Navegación', 'Esperando indicación');
      if (state !== 'NAVIGATING' || !f.INSTRUCTION) return;
      const maneuver = f.MANEUVER === 'turn' && (f.DIRECTION === 'left' || f.DIRECTION === 'right') ? f.DIRECTION :
        f.DIRECTION === undefined && (f.MANEUVER === 'straight' || f.MANEUVER === 'uturn' || f.MANEUVER === 'walk') ? f.MANEUVER : undefined;
      if (!maneuver) return;
      const icon = maneuver === 'walk' ? 'straight' : maneuver;
      const label = ({ left: 'Gira a la izquierda', right: 'Gira a la derecha', straight: 'Sigue recto',
        uturn: 'Cambio de sentido', walk: 'Hacia el destino' })[maneuver];
      const distance = /^\d{1,5}(?:[.,]\d{1,2})?\s*(?:m|km)$/i.test(f.DISTANCE ?? '') ? f.DISTANCE : undefined;
      return view(icon, label, distance, f.INSTRUCTION, expanded ? f.NEXT_POINT || f.DESTINATION : undefined);
    }
    case 'TRANSIT': {
      if (awaitingUpdate) return view('stop', 'Transporte', 'Esperando indicación');
      if (!f.LINE && !(state === 'ALIGHTING' && f.STOP)) return;
      const mode = f.TRANSPORT_MODE;
      const icon = mode === 'bus' ? 'bus' : mode === 'train' || mode === 'tram' ? 'train' : mode === 'subway' ? 'metro' : 'stop';
      const label = mode === 'bus' ? 'Autobús' : mode === 'train' ? 'Tren' : mode === 'tram' ? 'Tranvía' :
        mode === 'subway' ? 'Metro' : 'Transporte';
      return view(icon, label, f.LINE && 'Línea ' + f.LINE, f.INSTRUCTION || (f.STOP && 'Parada: ' + f.STOP),
        expanded ? f.DESTINATION : undefined);
    }
    case 'TIMER': {
      const duration = seconds(f.DURATION_SECONDS);
      const filled = duration && time !== undefined && time <= duration ? Math.floor(8 * (duration - time) / duration) : undefined;
      const progress = expanded && filled !== undefined ? '[' + '='.repeat(filled) + '-'.repeat(8 - filled) + ']' : undefined;
      return view(state === 'TIMER_ENDED' ? 'check' : 'timer', 'Temporizador',
        state === 'TIMER_ENDED' ? 'Temporizador terminado' : state === 'TIMER_PAUSED' ? 'Temporizador pausado' :
          time ? 'Restan ' + clock(time) : 'Temporizador', progress);
    }
    case 'MESSAGE':
    case 'CALL':
    case 'MEDIA': {
      const { title, body } = authorizedCopy(card, expanded, template === 'MESSAGE');
      const label = template === 'MESSAGE' ? 'Mensaje' : template === 'MEDIA' ? 'Multimedia' :
        state === 'CALL_INCOMING' ? 'Llamada entrante' : state === 'CALL_ONGOING' ? 'Llamada en curso' :
          state === 'CALL_MISSED' ? 'Llamada perdida' : 'Llamada';
      return view(template === 'MESSAGE' ? 'message' : template === 'MEDIA' ? 'media' : 'call',
        label, title || label, body);
    }
  }
}
