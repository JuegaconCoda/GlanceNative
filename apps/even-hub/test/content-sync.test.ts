import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { ContentReceiver, parseContentSnapshot, CONTENT_BUILD, CONTENT_SESSION_MS } from '../src/content-sync-model';
const golden = readFileSync(new URL('./fixtures/content-created.json', import.meta.url), 'utf8').trim();
function snapshot(sequence = 1, kind = 'created'): string {
  const v = JSON.parse(golden); v.sequence = sequence; v.cards[0].version = sequence; v.cards[0].kind = kind;
  if (kind === 'removed') { for (const f of Object.values(v.cards[0].fields) as { access: string; values: string[] }[]) { f.access = 'NOT_READ_REMOVAL'; f.values = []; } v.cards[0].structured = {}; v.cards[0].state = 'UNKNOWN'; }
  return JSON.stringify(v);
}
test('universal Android golden recognizes a timer from an arbitrary source and respects authorized title/text', async () => {
  const parsed = parseContentSnapshot(golden); assert.equal(parsed.cards[0].context, 'TIMER');
  const r = new ContentReceiver(); let drawn = '';
  await r.receive(golden, async s => { drawn = s; });
  assert.match(drawn, /Prueba universal/); assert.match(drawn, /20 s/); assert.equal(r.cardCount, 1);
  assert.equal(r.ack?.sequence, 1);
});
test('content accepts received times after five minutes up to the ten-minute bound', () => {
  assert.equal(CONTENT_SESSION_MS, 600_000);
  const v = JSON.parse(golden);
  for (const receivedMs of [300_001, 599_999, CONTENT_SESSION_MS]) {
    v.cards[0].receivedMs = receivedMs;
    assert.doesNotThrow(() => parseContentSnapshot(JSON.stringify(v)));
  }
  for (const receivedMs of [-1, CONTENT_SESSION_MS + 1]) {
    v.cards[0].receivedMs = receivedMs;
    assert.throws(() => parseContentSnapshot(JSON.stringify(v)));
  }
});

test('notice/title levels reject body, technical and derived fields, and disabled cards are forbidden', () => {
  for (const level of [1, 2]) {
    const v = JSON.parse(golden); const c = v.cards[0]; c.level = level;
    delete c.fields.TEXT;
    if (level === 1) { c.fields = {}; for (const k of ['context', 'state', 'reason', 'confidence', 'structured']) delete c[k]; }
    else c.structured = {};
    const safe = JSON.stringify(v); assert.doesNotThrow(() => parseContentSnapshot(safe));
    c.fields.TEXT = { access: 'ACCESSIBLE', values: ['must reject'], truncated: false };
    assert.throws(() => parseContentSnapshot(JSON.stringify(v)));
    delete c.fields.TEXT; c.technical = {}; assert.throws(() => parseContentSnapshot(JSON.stringify(v)));
  }
  const v = JSON.parse(golden); v.cards[0].level = 0; assert.throws(() => parseContentSnapshot(JSON.stringify(v)));
});
test('schema rejects unapproved fields, oversized bodies, duplicate identities and invalid provenance', () => {
  const mutations = [
    (v: ReturnType<typeof JSON.parse>) => { v.cards[0].nativeKey = 'private'; },
    (v: ReturnType<typeof JSON.parse>) => { v.cards[0].fields.TEXT.values[0] = 'x'.repeat(257); },
    (v: ReturnType<typeof JSON.parse>) => { v.cards.push(structuredClone(v.cards[0])); },
    (v: ReturnType<typeof JSON.parse>) => { v.cards[0].structured.reportedSeconds.fields = ['BIG_TEXT']; },
    (v: ReturnType<typeof JSON.parse>) => { v.cards[0].fields.TEXT.access = 'REDACTED_BY_USER'; },
    (v: ReturnType<typeof JSON.parse>) => { v.sequence = 0; },
    (v: ReturnType<typeof JSON.parse>) => { v.cards[0].source = 'invalid source'; },
  ];
  for (const change of mutations) { const v = JSON.parse(golden); change(v); assert.throws(() => parseContentSnapshot(JSON.stringify(v))); }
  assert.throws(() => parseContentSnapshot(' '.repeat(12513)));
});
test('create/update/remove retain one identity, reject conflicting versions and ignore old snapshots', async () => {
  const r = new ContentReceiver(); let draws = 0; const draw = async () => { draws++; };
  await r.receive(snapshot(1), draw); await r.receive(snapshot(2, 'updated'), draw);
  assert.equal(r.cardCount, 1); assert.equal(await r.receive(snapshot(2, 'updated'), draw), 'duplicate');
  assert.equal(await r.receive(snapshot(1), draw), 'stale'); assert.equal(draws, 2);
  await assert.rejects(r.receive(snapshot(2, 'removed'), draw));
  await r.receive(snapshot(3, 'removed'), draw); assert.equal(r.cardCount, 0);
  assert.doesNotMatch(r.content(), /Prueba universal/);
});
test('pause/disconnect erase personal RAM snapshots and reconnection redraws an authoritative snapshot', async () => {
  const r = new ContentReceiver(); const draw = async () => {};
  await r.receive(golden, draw); r.unavailable();
  assert.equal(r.ack, undefined); assert.equal(r.cardCount, 0); assert.doesNotMatch(r.content(), /Prueba universal/);
  await r.receive(golden, draw); assert.equal(r.cardCount, 1);
  r.clear(); assert.equal(r.sequence, 0);
  const fresh = JSON.parse(golden); fresh.session = 'b'.repeat(32);
  await r.receive(JSON.stringify(fresh), draw); assert.deepEqual(r.ack, { session: fresh.session, sequence: 1 });
});
test('revocation during SDK drawing prevents late acknowledgement and clears prior content', async () => {
  const r = new ContentReceiver(); let finish = () => {};
  const pending = r.receive(golden, () => new Promise<void>(resolve => { finish = resolve; }));
  r.clear(); finish(); assert.equal(await pending, 'stale'); assert.equal(r.ack, undefined);
  assert.doesNotMatch(r.content(), /Prueba universal/);
});
test('level4 bounded technical fields and action metadata validate without executing actions', () => {
  const v = JSON.parse(golden); const c = v.cards[0]; c.level = 4;
  for (const field of ['BIG_TEXT', 'TEXT_LINES', 'SUB_TEXT', 'SUMMARY', 'INFO']) c.fields[field] = { access: 'ABSENT', values: [], truncated: false };
  c.technical = { category: 'alarm', channel: 'c-001', importance: 3, ongoing: true, chronometer: true,
    countdown: true, referenceOffsetMs: 20000, remainingAtReceiptMs: 20000, timeoutMs: 0, flags: 16, postedAgeMs: 0,
    actions: [{ index: 0, semantic: 1 }], actionsTruncated: false };
  assert.doesNotThrow(() => parseContentSnapshot(JSON.stringify(v)));
  c.technical.chronometer = false; assert.throws(() => parseContentSnapshot(JSON.stringify(v)));
});
test('empty initial state has no private content and multiline control text is rendered as plain text', async () => {
  const r = new ContentReceiver(); await r.receive(JSON.stringify({ build: CONTENT_BUILD, session: 'a'.repeat(32), sequence: 0, cards: [] }), async () => {});
  assert.match(r.content(), /sin notificaciones/);
  const v = JSON.parse(golden); v.cards[0].fields.TEXT.values[0] = '<b>Ficticio</b>\nsegunda\u202efila'; v.cards[0].structured = {};
  await r.receive(JSON.stringify(v), async () => {});
  assert.match(r.content(), /<b>Ficticio<\/b> segunda fila/); assert.doesNotMatch(r.content(), /\u202e/);
});
