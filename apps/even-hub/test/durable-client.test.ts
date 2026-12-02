import test from 'node:test';
import assert from 'node:assert/strict';
import { createHmac } from 'node:crypto';
import { DurablePair, durableMessage } from '../src/durable-pair';
import { DurableClient, DurableFailure, DurableRetryBudget, DurableAnchor, MAX_AUTOMATIC_RETRIES, parseDailyEnvelope } from '../src/durable-client';
import { parseContentSnapshot, HABITUAL_LIMITS } from '../src/content-sync-model';
import { GenericContentReceiver } from '../src/generic-card';
import { authVector, contentFixture } from './support/fixtures';

const v = authVector();
const pairing = () => DurablePair.parse(`EI1.${v.id}.${v.request}.${v.response}`);
const mac = (key: string, message: string) => createHmac('sha256', Buffer.from(key, 'hex')).update(message).digest('hex');
const snapshot = (sequence = 0) => ({ build: 'EI-F8B-UNIVERSAL-01' as const, session: v.epoch, sequence, cards: [] });
function host(options: { badWelcome?: boolean; tamper?: boolean; status?: number; fail?: boolean } = {}) {
  const requests: { path: string; headers: Headers }[] = [];
  const send = (async (url: string | URL | Request, init?: RequestInit) => {
    assert.equal(init?.credentials, 'omit'); assert.equal(init?.redirect, 'error'); assert.equal(init?.cache, 'no-store');
    const path = String(url), headers = new Headers(init?.headers); requests.push({ path, headers });
    for (const [name, value] of headers) { assert.ok(!value.includes(v.request) && !value.includes(v.response)); assert.ok(!['authorization', 'cookie'].includes(name)); }
    if (options.fail) throw new Error('connection refused');
    if (options.status) return new Response('', { status: options.status });
    const client = headers.get('X-EI-Client')!;
    if (path.endsWith('/challenge')) {
      assert.equal(headers.get('X-EI-Proof'), mac(v.request, durableMessage.hello(v.id, client, 'null')));
      return new Response(`${v.nonce}.${v.epoch}.${options.badWelcome ? '0'.repeat(64) : mac(v.response, durableMessage.welcome(v.id, client, 'null', v.epoch, v.nonce))}`);
    }
    const ack = Number(headers.get('X-EI-Ack')); assert.equal(headers.get('X-EI-Proof'), mac(v.request, durableMessage.fetch(v.id, client, 'null', v.epoch, v.nonce, ack)));
    const raw = JSON.stringify({ protocol: 1, omitted: 0, gap: false, content: snapshot() });
    return new Response(options.tamper ? raw.replace('false', 'true') : raw, { headers: { 'X-EI-Instance': v.epoch, 'X-EI-Response-Mac': mac(v.response, await durableMessage.snapshot(v.id, client, 'null', v.epoch, v.nonce, raw)) } });
  }) as typeof fetch;
  return { send, requests };
}
test('signed HTTP validates host and body before acceptance; no credential leaves the native store', async () => {
  const h = host(), client = new DurableClient(await pairing(), 'null', h.send);
  const received = await client.poll(undefined, new AbortController().signal);
  assert.equal(received.epoch, v.epoch); assert.equal(received.envelope.content.sequence, 0); assert.equal(h.requests.length, 2);
  assert.equal(h.requests[1].headers.get('X-EI-Ack'), '0');
  await client.poll({ epoch: received.epoch, sequence: 0 }, new AbortController().signal);
  assert.deepEqual([h.requests[1], h.requests[3]].map(r => r.headers.get('Accept')),
    ['application/json; ei-presentation=12', 'application/json; ei-presentation=11']);
});

test('presentation references only active authorized cards and has bounded data', () => {
  const fixture = contentFixture();
  const content = { ...fixture, sequence: 3, cards: [fixture.cards[0], { ...fixture.cards[0], id: 'n-002', version: 2 }] };
  const presentation = { pin: 'n-001', bubble: { id: 'n-002', ticket: 1, remainingMs: 5000 }, queued: 0, arrival: 1 };
  const parse = (value: unknown) => parseDailyEnvelope(JSON.stringify({ protocol: 2, omitted: 0, gap: false, content, presentation: value }));
  assert.equal(parse(presentation).protocol, 2);
  for (const invalid of [
    { ...presentation, pin: 'n-003' },
    { ...presentation, pin: null },
    { ...presentation, queued: 5 },
    { ...presentation, bubble: { ...presentation.bubble, id: 'n-001' } },
    { ...presentation, bubble: { ...presentation.bubble, remainingMs: 8001 } },
    { ...presentation, bubble: { ...presentation.bubble, ticket: 2 } },
    { ...presentation, bubble: { ...presentation.bubble, text: 'Unexpected payload' } },
  ]) assert.throws(() => parse(invalid), DurableFailure);
  const parsePrimary = (value: unknown) => parseDailyEnvelope(JSON.stringify({ protocol: 3, omitted: 0, gap: false, content, presentation: value }));
  assert.equal(parsePrimary({ ...presentation, primary: 'n-001', pin: null }).protocol, 3);
  assert.throws(() => parsePrimary({ ...presentation, primary: 'n-002' }), DurableFailure);
  assert.throws(() => parsePrimary({ ...presentation, primary: 'n-003', pin: null }), DurableFailure);
});

test('format 8 labels are bound to visible revisions and preserve official case', () => {
  const fixture = contentFixture();
  const [first] = fixture.cards;
  const presentation = { pin: first.id, primary: first.id, pages: [first.id], mode: 'pinned',
    bubble: null, queued: 0, arrival: 0, phoneBattery: null };
  const base = { protocol: 8, omitted: 0, gap: false, content: { ...fixture, cards: [first] }, presentation,
    contexts: [], icons: [] };
  const label = { id: first.id, version: first.version, name: 'Komoot · Música' };
  const parse = (labels: unknown) => parseDailyEnvelope(JSON.stringify({ ...base, labels }));
  const accepted = parse([label]);
  assert.equal(accepted.protocol, 8);
  if (accepted.protocol === 8) assert.deepEqual(accepted.presentation.labels, [label]);
  for (const invalid of [[label, label], [{ ...label, id: 'n-999' }], [{ ...label, version: first.version + 1 }],
    [{ ...label, name: 'foo\u202eAndroid' }], [{ ...label, name: 'a'.repeat(65) }]]) {
    assert.throws(() => parse(invalid), DurableFailure);
  }
});

test('browser fetch keeps the global receiver for default and injected implementations', async () => {
  const original = globalThis.fetch;
  try {
    for (const injected of [false, true]) {
      const h = host(); let calls = 0;
      const browserFetch = function (this: unknown, ...args: Parameters<typeof fetch>) {
        assert.equal(this, globalThis, 'Window.fetch must not receive the DurableClient instance');
        calls++; return h.send(...args);
      } as typeof fetch;
      globalThis.fetch = browserFetch;
      const pair = await pairing();
      const client = injected ? new DurableClient(pair, 'null', browserFetch) : new DurableClient(pair, 'null');
      assert.equal((await client.poll(undefined, new AbortController().signal)).envelope.content.sequence, 0);
      assert.equal(calls, 2);
    }
  } finally { globalThis.fetch = original; }
});
test('forged welcome never triggers a snapshot request, and modified signed content is refused', async () => {
  const h = host({ badWelcome: true });
  await assert.rejects(new DurableClient(await pairing(), 'null', h.send).poll(undefined, new AbortController().signal), (e: unknown) => e instanceof DurableFailure && e.kind === 'auth');
  assert.equal(h.requests.length, 1);
  await assert.rejects(new DurableClient(await pairing(), 'null', host({ tamper: true }).send).poll(undefined, new AbortController().signal), (e: unknown) => e instanceof DurableFailure && e.kind === 'auth');
});
test('transport outages and rejected identity remain distinct and abort prevents the second request', async () => {
  for (const [options, kind] of [[{ fail: true }, 'network'], [{ status: 503 }, 'network'], [{ status: 401 }, 'auth']] as const) {
    await assert.rejects(new DurableClient(await pairing(), 'null', host(options).send).poll(undefined, new AbortController().signal), (e: unknown) => e instanceof DurableFailure && e.kind === kind);
  }
  const abort = new AbortController(), h = host(); abort.abort();
  await assert.rejects(new DurableClient(await pairing(), 'null', h.send).poll(undefined, abort.signal)); assert.equal(h.requests.length, 1);
});
for (const stage of ['challenge', 'snapshot'] as const) for (const failure of ['disconnect', 'abort'] as const) {
  test(`a ${failure} while reading the ${stage} body stays retryable and the same pairing can reconnect`, async () => {
    const h = host(), abort = new AbortController(); let interrupted = true;
    const send = (async (...args: Parameters<typeof fetch>) => {
      const response = await h.send(...args);
      if (!interrupted || !String(args[0]).endsWith('/' + stage)) return response;
      let chunks = 0;
      const body = new ReadableStream<Uint8Array>({
        pull(controller) {
          if (chunks++ === 0) { controller.enqueue(new TextEncoder().encode('partial')); return; }
          if (failure === 'abort') { abort.abort(); controller.error(new DOMException('synthetic body timeout', 'AbortError')); }
          else controller.error(new TypeError('synthetic body connection break'));
        },
      });
      return new Response(body, { headers: response.headers });
    }) as typeof fetch;
    const client = new DurableClient(await pairing(), 'null', send);
    await assert.rejects(client.poll(undefined, abort.signal), (error: unknown) => error instanceof DurableFailure && error.kind === 'network');
    assert.equal(h.requests.length, stage === 'challenge' ? 1 : 2, 'An incomplete challenge must not authorize a snapshot');
    interrupted = false;
    assert.equal((await client.poll(undefined, new AbortController().signal)).envelope.content.sequence, 0);
  });
}

for (const stage of ['challenge', 'snapshot'] as const) {
  test(`an oversized ${stage} body remains a terminal protocol error`, async () => {
    const h = host();
    const send = (async (...args: Parameters<typeof fetch>) => {
      const response = await h.send(...args);
      return String(args[0]).endsWith('/' + stage) ? new Response('x'.repeat(stage === 'challenge' ? 257 : 16001), { headers: response.headers }) : response;
    }) as typeof fetch;
    await assert.rejects(new DurableClient(await pairing(), 'null', send).poll(undefined, new AbortController().signal),
      (error: unknown) => error instanceof DurableFailure && error.kind === 'protocol');
  });
}

test('an abort during snapshot verification cannot publish a late verified phase', async () => {
  const pair = await pairing(), verify = pair.verify.bind(pair), phases: string[] = [];
  let verificationStarted!: () => void, finishVerification!: () => void;
  const entered = new Promise<void>(resolve => { verificationStarted = resolve; });
  const delayed = new Promise<void>(resolve => { finishVerification = resolve; });
  pair.verify = async (message, proof) => {
    const valid = await verify(message, proof);
    if (message.startsWith('EI-D1\nSNAPSHOT\n')) { verificationStarted(); await delayed; }
    return valid;
  };
  const abort = new AbortController();
  const pending = new DurableClient(pair, 'null', host().send, phase => { phases.push(phase); }).poll(undefined, abort.signal);
  await entered; abort.abort(); finishVerification();
  await assert.rejects(pending, (error: unknown) => error instanceof DurableFailure && error.kind === 'network');
  assert.deepEqual(phases, ['challenge', 'snapshot']);
});

test('authenticated process change resets ack; stale or conflicting versions cannot resurrect a cleared card', async () => {
  const h = host(); await new DurableClient(await pairing(), 'null', h.send).poll({ epoch: 'f'.repeat(32), sequence: 80 }, new AbortController().signal);
  assert.equal(h.requests[1].headers.get('X-EI-Ack'), '0');
  const anchor = new DurableAnchor(), first = await anchor.check(v.epoch, snapshot(10)); anchor.accepted(first);
  await assert.rejects(anchor.check(v.epoch, snapshot(9)));
  await assert.rejects(anchor.check(v.epoch, { ...snapshot(10), cards: [null] } as never));
  assert.equal((await anchor.check('f'.repeat(32), { ...snapshot(), session: 'f'.repeat(32) })).changedInstance, true);
  assert.equal(anchor.ack?.sequence, 10); anchor.clear(); assert.equal(anchor.ack, undefined);
});
test('the empty legacy projection can be replaced by the richer negotiated format at the same revision', async () => {
  const fixture = contentFixture();
  const content = parseContentSnapshot(JSON.stringify({ ...snapshot(10), cards: fixture.cards }));
  const anchor = new DurableAnchor();
  anchor.accepted(await anchor.check(v.epoch, snapshot(10), 1));
  await assert.rejects(anchor.check(v.epoch, { ...content, sequence: 9 }, 8));
  const negotiated = await anchor.check(v.epoch, content, 8);
  assert.equal(negotiated.changedProjection, true);
  anchor.accepted(negotiated);
  assert.equal((await anchor.check(v.epoch, content, 8)).changedProjection, false);
  await assert.rejects(anchor.check(v.epoch, snapshot(10), 8));
  await assert.rejects(anchor.check(v.epoch, snapshot(10), 1));
});
test('habitual parser has bounded wider versions while legacy validation still rejects them', () => {
  const s = snapshot(101); assert.throws(() => parseContentSnapshot(JSON.stringify(s)));
  assert.equal(parseContentSnapshot(JSON.stringify(s), HABITUAL_LIMITS).sequence, 101);
  assert.equal(parseDailyEnvelope(JSON.stringify({ protocol: 1, gap: true, omitted: 4, content: s })).omitted, 4);
  for (const bad of [{ protocol: 1, gap: true, omitted: -1, content: s }, { protocol: 1, gap: true, omitted: 0, content: s, extra: 'forbidden' }]) assert.throws(() => parseDailyEnvelope(JSON.stringify(bad)));
  assert.throws(() => parseDailyEnvelope(' '.repeat(16001)));
});
test('format 4 requires distinct authorized sources and validates a bubble over an empty HUD', () => {
  const content = contentFixture();
  const first = content.cards[0];
  content.cards.push({ ...first, id: 'n-002' });
  const valid = { protocol: 4, gap: false, omitted: 0, content, presentation: {
    mode: 'pinned', pin: null, primary: null, pages: [], phoneBattery: 0, arrival: 1, queued: 0,
    bubble: { id: first.id, ticket: 1, remainingMs: 800 },
  } };
  assert.equal(parseDailyEnvelope(JSON.stringify(valid)).protocol, 4);
  for (const bad of [
    { phoneBattery: 101 }, { phoneBattery: '20' }, { extra: 'forbidden' },
    { pages: [first.id, 'n-002'], pin: first.id, primary: first.id, bubble: null },
    { pages: ['n-003'], pin: 'n-003', primary: 'n-003', bubble: null },
    { pages: [first.id], pin: first.id, primary: first.id },
    { primary: first.id, bubble: null },
  ]) assert.throws(() => parseDailyEnvelope(JSON.stringify({ ...valid, presentation: { ...valid.presentation, ...bad } })));
});
test('habitual receiver updates one card, deduplicates and clears content while preserving external anchor', async () => {
  const initial = contentFixture();
  initial.sequence = initial.cards[0].version = 123; initial.cards[0].receivedMs = 700000;
  const receiver = new GenericContentReceiver(undefined, () => 1000, true), draws: string[] = [];
  const draw = async (text: string) => { draws.push(text); };
  assert.equal(await receiver.receive(JSON.stringify(initial), draw), 'applied');
  assert.equal(await receiver.receive(JSON.stringify(initial), draw), 'duplicate'); assert.equal(receiver.cardCount, 1); assert.equal(draws.length, 1);
  receiver.clear(); assert.equal(receiver.cardCount, 0); assert.ok(!receiver.content().includes('Remaining:'));
  assert.equal(await receiver.receive(JSON.stringify(initial), draw), 'applied'); assert.equal(receiver.cardCount, 1);
  const empty = { ...initial, sequence: 124, cards: [] }; await receiver.receive(JSON.stringify(empty), draw); assert.equal(receiver.cardCount, 0);
});
test('a privacy clear during an SDK draw cannot advance the durable ACK, and the accepted version can be redrawn', async () => {
  const initial = contentFixture();
  initial.session = v.epoch; initial.sequence = initial.cards[0].version = 123;
  const receiver = new GenericContentReceiver(undefined, () => 1000, true), anchor = new DurableAnchor();
  const first = await anchor.check(v.epoch, initial);
  assert.equal(await receiver.receive(JSON.stringify(initial), async () => {}), 'applied'); anchor.accepted(first);
  const newer = structuredClone(initial); newer.sequence = newer.cards[0].version = 124;
  let finishDraw!: () => void;
  const pendingDraw = new Promise<void>(resolve => { finishDraw = resolve; });
  const candidate = await anchor.check(v.epoch, newer);
  const pending = receiver.receive(JSON.stringify(newer), async () => pendingDraw);
  receiver.clear(); finishDraw();
  assert.equal(await pending, 'stale');
  assert.equal(receiver.ack, undefined); assert.equal(receiver.cardCount, 0);
  assert.equal(anchor.ack?.sequence, 123, 'The interrupted candidate was never accepted');
  assert.equal(candidate.sequence, 124);
  const resumed = await anchor.check(v.epoch, initial);
  assert.equal(await receiver.receive(JSON.stringify(initial), async () => {}), 'applied'); anchor.accepted(resumed);
  assert.equal(receiver.cardCount, 1); assert.equal(anchor.ack?.sequence, 123);
  await assert.rejects(anchor.check(v.epoch, { ...initial, sequence: 122 }), (error: unknown) => error instanceof DurableFailure && error.kind === 'protocol');
  const conflicting = structuredClone(initial); conflicting.cards[0].fields.TEXT.values = ['Different signed content'];
  await assert.rejects(anchor.check(v.epoch, conflicting), (error: unknown) => error instanceof DurableFailure && error.kind === 'protocol');
});

test('slow recovery checks stay bounded, returns do not replenish the hourly budget and clock reversal fails closed', () => {
  let now = 0; const b = new DurableRetryBudget(() => now);
  assert.deepEqual(Array.from({ length: 7 }, () => b.failure()), [1000, 2000, 4000, 8000, 16000, 30000, 30000]);
  assert.equal(b.rearm(), true); assert.equal(b.failure(), 1000);
  for (let i = 8; i < MAX_AUTOMATIC_RETRIES; i++) assert.equal(typeof b.failure(), 'number');
  assert.equal(b.failure(), undefined); assert.equal(b.rearm(), false);
  now = 3600000; assert.equal(b.rearm(), true); assert.equal(b.failure(), 1000); now--; assert.equal(b.failure(), undefined);
});
