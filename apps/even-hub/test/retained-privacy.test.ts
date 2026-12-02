import test from 'node:test';
import assert from 'node:assert/strict';
import fixture from './fixtures/context-hud-created.json';
import { parseDailyEnvelope } from '../src/durable-client';
import { DailyHudReceiver } from '../src/daily-hud';

// 19D.1.3: the plugin keeps no copy that is more permissive than the last snapshot Android sent. Synthetic text only.
const secret = 'Texto privado de prueba';
const absent = { access: 'ABSENT', values: [], truncated: false };
const [base] = fixture.cards;
const l3 = {
  ...base, source: 'org.example.chat', level: 3, version: 1, kind: 'created',
  context: 'MESSAGE', state: 'UNKNOWN', confidence: 'MEDIUM', reason: 'SYNTHETIC', structured: {},
  fields: { TITLE: { access: 'ACCESSIBLE', values: ['Contacto de prueba'], truncated: false },
    TEXT: { access: 'ACCESSIBLE', values: [secret], truncated: false }, BIG_TITLE: absent },
} as Record<string, unknown>;
delete l3.technical;
const l1 = { app: base.app, source: 'org.example.chat', id: base.id, version: 2, kind: 'updated', receivedMs: 0, level: 1, fields: {} };
const snapshot = (sequence: number, cards: unknown[]) => ({ ...fixture, sequence, cards });
const envelope = (content: { cards: unknown[] }, contexts: unknown[] = []) => {
  const shown = content.cards.length ? base.id : null;
  return JSON.stringify({ protocol: 6, omitted: 0, gap: false, content, contexts, icons: [],
    presentation: { mode: 'pinned', pin: shown, primary: shown, pages: shown ? [shown] : [], phoneBattery: null, bubble: null, queued: 0, arrival: 0 } });
};
const message = { id: base.id, version: 1, template: 'MESSAGE', state: null, fields: {}, clockTtlMs: null };

async function show(receiver: DailyHudReceiver, raw: string) {
  const parsed = parseDailyEnvelope(raw);
  assert.notEqual(parsed.protocol, 1);
  if (parsed.protocol !== 1 && receiver.syncPresentation(parsed.presentation)) receiver.redrawNext();
  await receiver.receive(JSON.stringify(parsed.content), async () => {});
  const frame = receiver.frame();
  return [frame.header, frame.body, frame.footer].join('\n');
}

test('case A in the plugin: a held L3 card lowered to L1 shows only L1 at the next snapshot', async () => {
  const receiver = new DailyHudReceiver();
  assert.match(await show(receiver, envelope(snapshot(1, [l3]), [message])), new RegExp(secret));
  const lowered = await show(receiver, envelope(snapshot(2, [l1])));
  assert.doesNotMatch(lowered, new RegExp(secret));
  assert.doesNotMatch(lowered, /Contacto de prueba/);
  // Withdrawn (L0, revoked, excluded): the card is simply absent from the next snapshot.
  const withdrawn = await show(receiver, envelope(snapshot(3, [])));
  assert.doesNotMatch(withdrawn, new RegExp(secret));
  assert.equal(receiver.cardCount, 0);
});

test('a context can never ride on a card below L3, so a lowered card cannot keep its old template', () => {
  assert.throws(() => parseDailyEnvelope(envelope(snapshot(2, [l1]), [{ ...message, version: 2 }])), /context-identity/);
  // An L1 card that still carried L3 text is rejected as a whole.
  const text = (l3.fields as Record<string, unknown>).TEXT;
  assert.throws(() => parseDailyEnvelope(envelope(snapshot(2, [{ ...l1, fields: { TEXT: text } }]))), /policy/);
});

test('pausing or losing the channel erases the held copy instead of hiding it', async () => {
  const receiver = new DailyHudReceiver();
  await show(receiver, envelope(snapshot(1, [l3]), [message]));
  receiver.unavailable();
  assert.equal(receiver.cardCount, 0);
  assert.doesNotMatch(receiver.content(), new RegExp(secret));
});
