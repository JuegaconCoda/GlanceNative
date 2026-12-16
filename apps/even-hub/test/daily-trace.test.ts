import test from 'node:test';
import assert from 'node:assert/strict';
import type { DailyEnvelope } from '../src/durable-client';
import type { HudFrame } from '../src/daily-hud';
import { drawingTraceText, snapshotTraceText } from '../src/daily-trace';
import { contextFixture } from './support/fixtures';

// Text of the opt-in navigation trace (phase 18.5B-7). daily-ui.test.ts checks it through the real page; these pin
// the exact format and, above all, that no field value, title, body or route text is ever copied into it.
const card = contextFixture().cards[0];
const navigation = (fields: Record<string, string>) => ({
  protocol: 5, omitted: 0, gap: false,
  content: { build: 'EI-F8B-UNIVERSAL-01', session: 'a'.repeat(32), sequence: 1, cards: [card] },
  presentation: { pin: card.id, primary: card.id, pages: [card.id], mode: 'pinned', bubble: null, queued: 0, arrival: 0, phoneBattery: null,
    contexts: [{ id: card.id, version: card.version, template: 'NAVIGATION', state: 'NAVIGATING', fields, clockTtlMs: null }] },
}) as unknown as DailyEnvelope;
const route = { MANEUVER: 'turn', DIRECTION: 'right', INSTRUCTION: 'Gira a la derecha hacia Ruta privada de prueba', DISTANCE: '150 m' };

test('a signed navigation snapshot is described by alias, level, template and field names only', () => {
  assert.equal(snapshotTraceText(navigation(route), false, 12.4, false), [
    'Firma validada · formato 5 · estado v1 · omitidos 0 · interrupción no',
    'Páginas 1 · burbuja —',
    'n-001/v1 · L4 · created · NAVIGATION · turn/right · distancia sí · instrucción sí · campos TITLE/TEXT',
    'Plugin · consulta y verificación 12 ms',
  ].join('\n'));
});

test('Official omits the plugin timing line and a new channel is flagged', () => {
  assert.equal(snapshotTraceText(navigation(route), true, 12.4, true), [
    'Firma validada · formato 5 · estado v1 · omitidos 0 · interrupción no · canal nuevo',
    'Páginas 1 · burbuja —',
    'n-001/v1 · L4 · created · NAVIGATION · turn/right · distancia sí · instrucción sí · campos TITLE/TEXT',
  ].join('\n'));
});

test('unknown manoeuvres and missing fields are reported without their values', () => {
  // 19E.3: roundabout became a known identifier (Android 0.9.5), so the unknown example is now an invented one.
  const text = snapshotTraceText(navigation({ MANEUVER: 'teleport', DIRECTION: 'north' }), false, 0, true);
  assert.match(text, /NAVIGATION · \? · distancia no · instrucción no/);
  assert.doesNotMatch(text, /teleport|north/);
  for (const known of ['exit', 'roundabout', 'merge']) assert.match(snapshotTraceText(navigation({ MANEUVER: known }), false, 0, true), new RegExp(`NAVIGATION · ${known} · distancia no`));
});

test('protocol 1 has no presentation: no pages and no context', () => {
  const legacy = { protocol: 1, omitted: 2, gap: true, content: { build: 'EI-F8B-UNIVERSAL-01', session: 'a'.repeat(32), sequence: 7, cards: [card] } } as unknown as DailyEnvelope;
  assert.equal(snapshotTraceText(legacy, false, 0, true), [
    'Firma validada · formato 1 · estado v7 · omitidos 2 · interrupción sí',
    'Páginas 0 · burbuja —',
    'n-001/v1 · L4 · created · sin contexto · campos TITLE/TEXT',
  ].join('\n'));
});

test('the snapshot trace never contains notification text, route text or the instruction', () => {
  const text = snapshotTraceText(navigation(route), true, 3, false);
  for (const value of ['Prueba universal', 'Remaining', 'Ruta privada', '150 m', 'Gira a la derecha', card.source])
    assert.equal(text.includes(value), false, value);
});

test('a drawing line reports notice, template, mode, bubble, operation and the context icon outcome', () => {
  const frame = { mode: 'compact', notice: { id: 'n-001', version: 3 }, template: 'NAVIGATION', bubble: 'x', contextIcon: 'right' } as unknown as HudFrame;
  assert.equal(drawingTraceText(frame, 'reconstrucción', false, 'sendFailed'),
    'Pantalla n-001/v3 · NAVIGATION · compact · con burbuja · SDK reconstrucción · icono right: sendFailed');
  assert.equal(drawingTraceText(frame, 'actualización', true, 'sendFailed'),
    'Pantalla n-001/v3 · NAVIGATION · compact · con burbuja · SDK actualización · icono right: aceptado');
  assert.equal(drawingTraceText(frame, 'actualización', false, ''),
    'Pantalla n-001/v3 · NAVIGATION · compact · con burbuja · SDK actualización · icono right: no enviado');
});

test('a drawing without notice, template, bubble or icon, plus the optional timing line', () => {
  const frame = { mode: 'expanded' } as unknown as HudFrame;
  assert.equal(drawingTraceText(frame, 'sin cambio', false, ''), 'Pantalla sin aviso · genérica · expanded · SDK sin cambio');
  assert.equal(drawingTraceText(frame, 'sin cambio', false, '', 'Plugin · cola 1 ms'), 'Pantalla sin aviso · genérica · expanded · SDK sin cambio\nPlugin · cola 1 ms');
});
