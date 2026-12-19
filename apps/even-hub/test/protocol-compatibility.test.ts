import test from 'node:test';
import assert from 'node:assert/strict';
import { createHmac } from 'node:crypto';
import { DurablePair, durableMessage } from '../src/durable-pair';
import { DurableClient, parseDailyEnvelope } from '../src/durable-client';
import { officialAuthVector } from './support/fixtures';

/**
 * Characterization of the signed-snapshot compatibility window (protocol 1-14; 11 = 10 + design v2, 19B.1A; 12 = 11 + design v3, 19B.1A.1;
 * 13 = 12 + presentation.locale and presentation.clock, 19E.1; 14 = 13 whose design may name the exit, roundabout and merge
 * glyphs, 19E.4).
 * It documents what the receiver accepts today; it does not decide which versions may be retired.
 * The Android side is DurableProtocolMatrixTest.kt. All data is synthetic.
 */
const v = officialAuthVector();
const content = () => ({ build: 'EI-F8B-UNIVERSAL-01', session: v.epoch, sequence: 0, cards: [] });
const mac = (key: string, message: string) => createHmac('sha256', Buffer.from(key, 'hex')).update(message).digest('hex');

/** Top-level fields each protocol version carries (the receiver rejects any other set). */
const TOP_LEVEL: Record<number, string[]> = {
  1: ['content', 'gap', 'omitted', 'protocol'],
  2: ['content', 'gap', 'omitted', 'presentation', 'protocol'],
  3: ['content', 'gap', 'omitted', 'presentation', 'protocol'],
  4: ['content', 'gap', 'omitted', 'presentation', 'protocol'],
  5: ['content', 'contexts', 'gap', 'omitted', 'presentation', 'protocol'],
  6: ['content', 'contexts', 'gap', 'icons', 'omitted', 'presentation', 'protocol'],
  7: ['content', 'contexts', 'gap', 'icons', 'omitted', 'presentation', 'protocol'],
  8: ['content', 'contexts', 'gap', 'icons', 'labels', 'omitted', 'presentation', 'protocol'],
  9: ['content', 'contexts', 'gap', 'icons', 'labels', 'omitted', 'presentation', 'protocol'],
  10: ['content', 'contexts', 'design', 'gap', 'icons', 'labels', 'omitted', 'presentation', 'protocol'],
  11: ['content', 'contexts', 'design', 'gap', 'icons', 'labels', 'omitted', 'presentation', 'protocol'],
  12: ['content', 'contexts', 'design', 'gap', 'icons', 'labels', 'omitted', 'presentation', 'protocol'],
  13: ['content', 'contexts', 'design', 'gap', 'icons', 'labels', 'omitted', 'presentation', 'protocol'],
  14: ['content', 'contexts', 'design', 'gap', 'icons', 'labels', 'omitted', 'presentation', 'protocol'],
};
/** Fields of the `presentation` object per version. */
const PRESENTATION = (protocol: number) => protocol >= 13 ? ['arrival', 'bubble', 'clock', 'locale', 'mode', 'pages', 'phoneBattery', 'pin', 'primary', 'queued']
  : protocol >= 4 ? ['arrival', 'bubble', 'mode', 'pages', 'phoneBattery', 'pin', 'primary', 'queued']
  : protocol === 3 ? ['arrival', 'bubble', 'pin', 'primary', 'queued'] : ['arrival', 'bubble', 'pin', 'queued'];

function envelope(protocol: number): Record<string, unknown> {
  const value: Record<string, unknown> = { protocol, omitted: 0, gap: false, content: content() };
  if (protocol >= 2) {
    value.presentation = { pin: null, bubble: null, queued: 0, arrival: 0,
      ...(protocol >= 3 && { primary: null }),
      ...(protocol >= 4 && { mode: 'pinned', pages: [], phoneBattery: null }),
      ...(protocol >= 13 && { locale: 'en', clock: '12' }) };
  }
  if (protocol >= 5) value.contexts = [];
  if (protocol >= 6) value.icons = [];
  if (protocol >= 8) value.labels = [];
  if (protocol >= 10) value.design = null;
  return value;
}
const parse = (value: unknown) => parseDailyEnvelope(JSON.stringify(value));

test('every protocol version 1-14 has the documented minimal envelope and parses to the same version', () => {
  for (let protocol = 1; protocol <= 14; protocol++) {
    const sample = envelope(protocol);
    assert.deepEqual(Object.keys(sample).sort(), TOP_LEVEL[protocol], `fixture shape of v${protocol}`);
    assert.equal(parse(sample).protocol, protocol);
    if (protocol >= 2) assert.deepEqual(Object.keys(sample.presentation as object).sort(), PRESENTATION(protocol), `presentation of v${protocol}`);
  }
});

test('each version rejects a missing required field and any field that belongs to another version', () => {
  for (let protocol = 1; protocol <= 14; protocol++) {
    for (const required of TOP_LEVEL[protocol]) {
      const incomplete = envelope(protocol); delete incomplete[required];
      assert.throws(() => parse(incomplete), `v${protocol} without ${required}`);
    }
    assert.throws(() => parse({ ...envelope(protocol), unexpected: [] }), `v${protocol} with an unknown field`);
    // Every field of the other versions that this one does not declare must be refused.
    const foreign = new Set(Object.values(TOP_LEVEL).flat().filter(name => !TOP_LEVEL[protocol].includes(name)));
    for (const name of foreign) assert.throws(() => parse({ ...envelope(protocol), [name]: name === 'design' ? null : [] }), `v${protocol} with v-other field ${name}`);
  }
});

test('presentation fields are exact for every version that carries them', () => {
  for (let protocol = 2; protocol <= 14; protocol++) {
    for (const required of PRESENTATION(protocol)) {
      const sample = envelope(protocol); const p = { ...(sample.presentation as Record<string, unknown>) }; delete p[required];
      assert.throws(() => parse({ ...sample, presentation: p }), `v${protocol} presentation without ${required}`);
    }
    const sample = envelope(protocol);
    assert.throws(() => parse({ ...sample, presentation: { ...(sample.presentation as object), extra: 1 } }), `v${protocol} presentation with an extra field`);
  }
});

test('unknown or malformed protocol numbers are refused instead of treated as a newer version', () => {
  for (const protocol of [0, 15, 16, -1, 1.5, '4', '14', null, undefined, Number.MAX_SAFE_INTEGER])
    assert.throws(() => parse({ ...envelope(10), protocol }), `protocol ${String(protocol)}`);
  assert.throws(() => parseDailyEnvelope('{"protocol":'), 'truncated JSON');
  assert.throws(() => parseDailyEnvelope('[]'), 'array instead of an object');
});

test('design is optional content inside v10: null is accepted and an invalid design does not block the signed notice', () => {
  const sample = envelope(10);
  const plain = parse(sample);
  assert.equal(plain.protocol, 10);
  assert.equal((plain as { presentation: { designInvalid?: boolean } }).presentation.designInvalid, undefined);
  const invalid = parse({ ...sample, design: { v: 2, layouts: {}, icons: {} } });
  assert.equal((invalid as { presentation: { designInvalid?: boolean } }).presentation.designInvalid, true);
});

/** A host that answers every authenticated snapshot with a fixed protocol, like an older Android would. */
function fixedAndroid(answer: (requested: number) => number) {
  const requested: number[] = [];
  const send = (async (url: string | URL | Request, init?: RequestInit) => {
    const path = String(url), headers = new Headers(init?.headers), client = headers.get('X-EI-Client')!;
    if (path.endsWith('/challenge'))
      return new Response(`${v.nonce}.${v.epoch}.${mac(v.response, durableMessage.welcome(v.id, client, 'null', v.epoch, v.nonce))}`);
    const asked = Number(/ei-presentation=(\d+)$/.exec(headers.get('Accept') ?? '')?.[1]); requested.push(asked);
    const raw = JSON.stringify(envelope(answer(asked)));
    return new Response(raw, { headers: { 'X-EI-Instance': v.epoch,
      'X-EI-Response-Mac': mac(v.response, await durableMessage.snapshot(v.id, client, 'null', v.epoch, v.nonce, raw)) } });
  }) as typeof fetch;
  return { send, requested };
}
const polls = async (count: number, answer: (requested: number) => number) => {
  const host = fixedAndroid(answer);
  const client = new DurableClient(await DurablePair.parse(v.code), 'null', host.send);
  let previous: { epoch: string; sequence: number } | undefined;
  for (let n = 0; n < count; n++) { const result = await client.poll(previous, new AbortController().signal); previous = { epoch: result.epoch, sequence: 0 }; }
  return host.requested;
};

test('a new plugin against an Android that only speaks protocol 1 steps down one version per poll and stops at 3', async () => {
  assert.deepEqual(await polls(12, () => 1), [14, 13, 12, 11, 10, 9, 8, 7, 6, 5, 4, 3]);
});

test('a new plugin keeps the version an older Android actually answers once it is 4 or higher', async () => {
  assert.deepEqual(await polls(4, requested => Math.min(requested, 7)), [14, 7, 7, 7]);
  assert.deepEqual(await polls(3, requested => Math.min(requested, 4)), [14, 4, 4]);
});

test('a current Android keeps the plugin at the newest version', async () => {
  assert.deepEqual(await polls(3, requested => requested), [14, 14, 14]);
});

test('design v2 (free placement) is accepted only inside protocol 11; protocol 10 keeps the v1 contract', () => {
  const placed = { v: 2, layouts: { GENERIC: [84, 96, 464, 118, 26, 68, 48, 1, 4, 22, 8, 434, 8, 300, 14] }, icons: {} };
  const v11 = parse({ ...envelope(11), design: placed }) as { presentation: { design?: { layouts: Record<string, number[]> }; designInvalid?: boolean } };
  assert.deepEqual(v11.presentation.design?.layouts.GENERIC, placed.layouts.GENERIC);
  const v10 = parse({ ...envelope(10), design: placed }) as { presentation: { design?: unknown; designInvalid?: boolean } };
  assert.equal(v10.presentation.design, undefined);
  assert.equal(v10.presentation.designInvalid, true);
  const v1 = { v: 1, layouts: { GENERIC: [84, 96, 464, 118, 26, 68, 48, 1, 4] }, icons: {} };
  for (const protocol of [10, 11]) assert.ok((parse({ ...envelope(protocol), design: v1 }) as { presentation: { design?: unknown } }).presentation.design);
  const unreadable = { v: 2, layouts: { GENERIC: [84, 96, 464, 118, 26, 68, 48, 1, 4, 60, 120, 434, 8, 430, 237] }, icons: {} };
  assert.equal((parse({ ...envelope(11), design: unreadable }) as { presentation: { designInvalid?: boolean } }).presentation.designInvalid, true);
});

// 19E.1: protocol 13 adds exactly two presentation fields, with closed values.
test('protocol 13 carries the language and clock; protocol 12 and older refuse them (what plugins up to 0.1.18 do)', () => {
  const v13 = parse(envelope(13)) as { presentation: { locale?: string; clock?: string } };
  assert.equal(v13.presentation.locale, 'en'); assert.equal(v13.presentation.clock, '12');
  for (const [locale, clock] of [['es', '24'], ['en', '24'], ['es', '12']]) {
    const sample = envelope(13);
    const parsed = parse({ ...sample, presentation: { ...(sample.presentation as object), locale, clock } }) as { presentation: { locale?: string; clock?: string } };
    assert.deepEqual([parsed.presentation.locale, parsed.presentation.clock], [locale, clock]);
  }
  for (const [locale, clock] of [['fr', '24'], ['ES', '24'], ['es-ES', '24'], ['', '24'], [null, '24'], ['es', '12h'], ['es', 24], ['es', null], ['es', '']]) {
    const sample = envelope(13);
    assert.throws(() => parse({ ...sample, presentation: { ...(sample.presentation as object), locale, clock } }), `v13 locale=${String(locale)} clock=${String(clock)}`);
  }
  for (let protocol = 4; protocol <= 12; protocol++) {
    const sample = envelope(protocol), p = sample.presentation as object;
    assert.throws(() => parse({ ...sample, presentation: { ...p, locale: 'es', clock: '24' } }), `v${protocol} with locale and clock`);
    assert.throws(() => parse({ ...sample, presentation: { ...p, locale: 'es' } }), `v${protocol} with locale`);
    const plain = parse(sample) as { presentation: { locale?: string; clock?: string } };
    assert.equal(plain.presentation.locale, undefined); assert.equal(plain.presentation.clock, undefined);
  }
  // A top-level locale is not the v13 contract either.
  assert.throws(() => parse({ ...envelope(13), locale: 'es' }));
});

test('case F: a new plugin against Android 0.9.x (speaks up to 12) settles on 12 and never receives a language', async () => {
  const host = fixedAndroid(requested => requested > 12 ? 1 : requested);
  const client = new DurableClient(await DurablePair.parse(v.code), 'null', host.send);
  let previous: { epoch: string; sequence: number } | undefined;
  const seen: Array<{ protocol: number; locale?: string }> = [];
  for (let n = 0; n < 4; n++) {
    const result = await client.poll(previous, new AbortController().signal);
    previous = { epoch: result.epoch, sequence: 0 };
    seen.push({ protocol: result.envelope.protocol, locale: result.envelope.protocol === 1 ? undefined : result.envelope.presentation.locale });
  }
  // 19E.4: the plugin asks for 14 first, so Android 0.9.x answers 1 twice (14 and 13) before it settles on 12.
  assert.deepEqual(host.requested, [14, 13, 12, 12]);
  assert.deepEqual(seen, [{ protocol: 1, locale: undefined }, { protocol: 1, locale: undefined }, { protocol: 12, locale: undefined }, { protocol: 12, locale: undefined }]);
});

// 19E.4: protocol 14 only widens the icon slots a design may name. Android 0.9.5 (protocol 13) answers 1 to 14 and the
// plugin settles on 13 at the second poll; Android 0.9.6 answers 14.
test('protocol 14: Android 0.9.5 makes the plugin settle on 13, Android 0.9.6 keeps 14', async () => {
  assert.deepEqual(await polls(3, requested => requested > 13 ? 1 : requested), [14, 13, 13]);
  assert.deepEqual(await polls(3, requested => Math.min(requested, 14)), [14, 14, 14]);
});

test('protocol 14 carries a design with the exit, roundabout and merge icon slots', () => {
  const pixels = 'f'.repeat(144);
  const design = { v: 3, master: null, layouts: {}, icons: { 'NAVIGATION/exit': pixels, 'NAVIGATION/roundabout': pixels, 'NAVIGATION/merge': pixels } };
  const parsed = parse({ ...envelope(14), design }) as { presentation: { design?: { icons: Record<string, string> }; designInvalid?: boolean } };
  assert.deepEqual(Object.keys(parsed.presentation.design?.icons ?? {}).sort(), ['NAVIGATION/exit', 'NAVIGATION/merge', 'NAVIGATION/roundabout']);
  assert.equal(parsed.presentation.designInvalid, undefined);
});
