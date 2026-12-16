import fixture from '../fixtures/context-hud-created.json';
import type { HudContext } from '../../src/context-hud';
import { parseContentSnapshot } from '../../src/content-sync-model';

/**
 * Phase 19E.3: the synthetic corpus contexts shared by the Spanish reference (i18n-es-reference.test.ts) and the HUD width
 * measurement (hud-widths.test.ts). They are what Android 0.9.4/0.9.5 sends for RecognitionCorpusTest, plus the imperial
 * distances and the new maneuver values. Place and exercise names are invented; no real notification.
 */
export const [card] = parseContentSnapshot(JSON.stringify(fixture)).cards;
export const bare = { ...card, fields: Object.fromEntries(Object.keys(card.fields).map(name =>
  [name, { access: 'ABSENT' as const, values: [], truncated: false }])) };
export const removed = { ...card, kind: 'removed' as const };
const ctx = (template: HudContext['template'], state: string | null, fields: HudContext['fields'] = {}, clockTtlMs: number | null = null): HudContext =>
  ({ id: card.id, version: card.version, template, state, fields, clockTtlMs });

export const corpusContexts: Record<string, HudContext> = {
  'nav.turn-left-m': ctx('NAVIGATION', 'NAVIGATING', { MANEUVER: 'turn', DIRECTION: 'left', DISTANCE: '300 m', INSTRUCTION: 'En 300 m, gira a la izquierda hacia Calle Prueba', NEXT_POINT: 'Calle Prueba' }),
  'nav.turn-right-km': ctx('NAVIGATION', 'NAVIGATING', { MANEUVER: 'turn', DIRECTION: 'right', DISTANCE: '1,2 km', INSTRUCTION: 'Gira a la derecha hacia Calle Tres' }),
  'nav.straight': ctx('NAVIGATION', 'NAVIGATING', { MANEUVER: 'straight', DISTANCE: '2 km', INSTRUCTION: 'Sigue recto durante 2 km' }),
  'nav.uturn': ctx('NAVIGATION', 'NAVIGATING', { MANEUVER: 'uturn', DISTANCE: '50 m', INSTRUCTION: 'Da la vuelta en 50 m' }),
  'nav.walk': ctx('NAVIGATION', 'NAVIGATING', { MANEUVER: 'walk', INSTRUCTION: 'Dirígete a Plaza Ficticia', NEXT_POINT: 'Plaza Ficticia' }),
  'nav.arrived': ctx('NAVIGATION', 'ARRIVED', { DESTINATION: 'Estación Ficticia' }),
  'nav.waiting': ctx('NAVIGATION', null),
  'nav.en-metric': ctx('NAVIGATION', 'NAVIGATING', { MANEUVER: 'turn', DIRECTION: 'left', DISTANCE: '200 m', INSTRUCTION: 'Turn left in 200 m' }),
  'nav.en-ft': ctx('NAVIGATION', 'NAVIGATING', { MANEUVER: 'turn', DIRECTION: 'right', DISTANCE: '500 ft', INSTRUCTION: 'In 500 ft, turn right' }),
  'nav.en-mi': ctx('NAVIGATION', 'NAVIGATING', { MANEUVER: 'turn', DIRECTION: 'left', DISTANCE: '0.5 mi', INSTRUCTION: 'In 0.5 mi, turn left onto Example Ave', NEXT_POINT: 'Example Ave' }),
  'nav.en-miles': ctx('NAVIGATION', 'NAVIGATING', { MANEUVER: 'turn', DIRECTION: 'left', DISTANCE: '1.2 miles', INSTRUCTION: 'Turn left onto Example Rd' }),
  'nav.en-yd': ctx('NAVIGATION', 'NAVIGATING', { MANEUVER: 'turn', DIRECTION: 'right', DISTANCE: '300 yd', INSTRUCTION: 'Turn right' }),
  'nav.en-quarter': ctx('NAVIGATION', 'NAVIGATING', { MANEUVER: 'turn', DIRECTION: 'left', DISTANCE: '¼ mi', INSTRUCTION: 'Turn left onto Example Ave' }),
  'nav.en-glued': ctx('NAVIGATION', 'NAVIGATING', { MANEUVER: 'turn', DIRECTION: 'right', DISTANCE: '500ft', INSTRUCTION: 'Turn right in 500ft' }),
  'nav.en-exit': ctx('NAVIGATION', 'NAVIGATING', { MANEUVER: 'exit', DISTANCE: '1 mi', INSTRUCTION: 'In 1 mi, take exit 12 toward Example City' }),
  'nav.en-roundabout': ctx('NAVIGATION', 'NAVIGATING', { MANEUVER: 'roundabout', INSTRUCTION: 'At the roundabout, take the 2nd exit' }),
  'nav.en-merge': ctx('NAVIGATION', 'NAVIGATING', { MANEUVER: 'merge', INSTRUCTION: 'Merge onto I-00 N', NEXT_POINT: 'I-00 N' }),
  'nav.unknown-maneuver': ctx('NAVIGATION', 'NAVIGATING', { MANEUVER: 'teleport', INSTRUCTION: 'Synthetic' }),
  'nav.bad-distance': ctx('NAVIGATION', 'NAVIGATING', { MANEUVER: 'turn', DIRECTION: 'left', DISTANCE: '300 leagues', INSTRUCTION: 'Gira a la izquierda' }),
  'transit.bus': ctx('TRANSIT', 'BOARDING', { TRANSPORT_MODE: 'bus', LINE: '27', STOP: 'Parada Ficticia', INSTRUCTION: 'Toma el autobús 27 en Parada Ficticia', DESTINATION: 'Centro Ficticio' }),
  'transit.train': ctx('TRANSIT', 'BOARDING', { TRANSPORT_MODE: 'train', LINE: '5', INSTRUCTION: 'Board the train 5' }),
  'transit.tram': ctx('TRANSIT', null, { TRANSPORT_MODE: 'tram', LINE: 'T1' }),
  'transit.subway': ctx('TRANSIT', null, { TRANSPORT_MODE: 'subway', LINE: '3' }),
  'transit.stop-only': ctx('TRANSIT', 'ALIGHTING', { STOP: 'Example Station' }),
  'transit.labeled': ctx('TRANSIT', null, { LINE: 'L5', STOP: 'Plaza Ficticia' }),
  'transit.waiting': ctx('TRANSIT', null),
  'workout.kg': ctx('WORKOUT', 'EXERCISE', { EXERCISE: 'Remo de prueba', SET: '2', SET_TOTAL: '4', REPETITIONS: '8-10', WEIGHT: '15', WEIGHT_UNIT: 'kg' }),
  'workout.lbs': ctx('WORKOUT', 'EXERCISE', { EXERCISE: 'Squat (Synthetic)', SET: '2', SET_TOTAL: '4', REPETITIONS: '10', WEIGHT: '135', WEIGHT_UNIT: 'lbs' }),
  'workout.set-only': ctx('WORKOUT', null, { SET: '2' }),
  'workout.ended': ctx('WORKOUT', 'WORKOUT_ENDED'),
  'workout.waiting': ctx('WORKOUT', null),
  'rest.active': ctx('REST', 'REST_ACTIVE', { REMAINING_SECONDS: '42' }, 4000),
  'rest.long': ctx('REST', 'REST_ACTIVE', { REMAINING_SECONDS: '3725' }, 4000),
  'rest.plain': ctx('REST', null),
  'rest.ended': ctx('REST', 'REST_ENDED'),
  'rest.cancelled': ctx('REST', 'REST_CANCELLED'),
  'timer.active': ctx('TIMER', 'TIMER_ACTIVE', { REMAINING_SECONDS: '90', DURATION_SECONDS: '300' }, 4000),
  'timer.plain': ctx('TIMER', null),
  'timer.paused': ctx('TIMER', 'TIMER_PAUSED'),
  'timer.ended': ctx('TIMER', 'TIMER_ENDED'),
  'message': ctx('MESSAGE', 'MESSAGE_RECEIVED'),
  'call.incoming': ctx('CALL', 'CALL_INCOMING'),
  'call.ongoing': ctx('CALL', 'CALL_ONGOING'),
  'call.missed': ctx('CALL', 'CALL_MISSED'),
  'call.plain': ctx('CALL', null),
  'media': ctx('MEDIA', null),
};
