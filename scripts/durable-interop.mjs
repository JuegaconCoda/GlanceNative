// Public synthetic vector only. Invoked by the JVM test against its owned ephemeral loopback port.
import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import { createHash } from 'node:crypto';
import { GenericContentReceiver } from '../apps/even-hub/src/generic-card.ts';
import { DailyHudReceiver, hudContainers } from '../apps/even-hub/src/daily-hud.ts';

const port = Number(process.argv[2]); assert.ok(Number.isInteger(port) && port > 1024 && port <= 65535);
const lifecycle = process.argv[3] === '--lifecycle';
const presentation = process.argv[3] === '--presentation';
const origin = lifecycle ? process.argv[4] : 'null';
const official = process.argv[5] === 'official';
globalThis.__EI_OFFICIAL_HUB__ = official;
const { DurablePair } = await import('../apps/even-hub/src/durable-pair.ts');
const { DurableClient } = await import('../apps/even-hub/src/durable-client.ts');
assert.ok(['null', 'https://hub.example.invalid'].includes(origin));
const v = Object.fromEntries((await readFile(new URL('../apps/even-hub/test/fixtures/durable-auth-v1.tsv', import.meta.url), 'utf8')).split(/\r?\n/).filter(l => l && !l.startsWith('#')).map(l => l.split('\t')));
const peer = official ? createHash('sha256').update('com.even.intelligence\n')
  .update(Buffer.from(v.request + v.response, 'hex')).digest('hex').slice(0, 32) : v.id;
const pair = await DurablePair.parse(`${official ? 'EIO' : 'EI1'}.${peer}.${v.request}.${v.response}`);
const send = async (url, options) => {
  const endpoint = new URL(url); assert.equal(endpoint.origin, 'http://127.0.0.1:4179'); endpoint.port = String(port);
  if (lifecycle) {
    // The browser excludes this CORS-safelisted Accept value from its preflight.
    const allowedHeaders = Object.entries(options.headers)
      .filter(([name, value]) => name.toLowerCase() !== 'accept' || !/^application\/json; ei-presentation=([3-9]|1[0-3])$/.test(value))
      .map(([name]) => name.toLowerCase()).sort();
    const preflight = await fetch(endpoint, { method: 'OPTIONS', headers: { Origin: origin,
      'Access-Control-Request-Method': 'GET', 'Access-Control-Request-Headers': allowedHeaders.join(',') } });
    assert.equal(preflight.status, 204); assert.equal(preflight.headers.get('access-control-allow-origin'), origin);
    assert.equal(preflight.headers.get('access-control-allow-credentials'), null);
    const admitted = preflight.headers.get('access-control-allow-headers').split(',').map(s => s.trim());
    assert.ok(allowedHeaders.every(name => admitted.includes(name)));
  }
  const response = await fetch(endpoint, { ...options, headers: { ...options.headers, Origin: origin } });
  if (lifecycle) {
    assert.equal(response.headers.get('access-control-allow-origin'), origin);
    assert.equal(response.headers.get('access-control-allow-credentials'), null);
    if (url.endsWith('/snapshot')) {
      const exposed = response.headers.get('access-control-expose-headers').toLowerCase();
      assert.ok(exposed.includes('x-ei-instance') && exposed.includes('x-ei-response-mac'));
    }
  }
  return response;
};
const client = new DurableClient(pair, origin, send);
if (presentation) {
  let ack, ticket;
  const receiver = new DailyHudReceiver();
  const expected = [false, true, true, false, true, false];
  for (const [step, hasBubble] of expected.entries()) {
    const { epoch, envelope } = await client.poll(ack, AbortSignal.timeout(8000));
    assert.equal(envelope.protocol, 13);
    // 19E.1: protocol 13 always carries the language and the 12/24 h setting (Kotlin fallback here: no app context).
    assert.equal(envelope.presentation.locale, 'es'); assert.equal(envelope.presentation.clock, '24');
    assert.equal(envelope.presentation.contexts[0]?.template, 'WORKOUT');
    assert.equal(envelope.presentation.pin, 'n-001');
    assert.equal(envelope.presentation.primary, 'n-001');
    if (step === 1) ticket = envelope.presentation.bubble?.ticket;
    if (step === 2) assert.equal(envelope.presentation.bubble?.ticket, ticket);
    if (step === 3 || step === 5) assert.equal(envelope.presentation.bubble, null);
    if (receiver.syncPresentation(envelope.presentation)) receiver.redrawNext();
    await receiver.receive(JSON.stringify(envelope.content), async () => {});
    const frame = receiver.frame();
    assert.equal(frame.header, 'org.example.workout');
    assert.equal(frame.contextIcon, 'weight');
    assert.match(frame.body, /Sentadilla de prueba/);
    if (hasBubble) assert.match(frame.bubble, /^\+ org\..*chat/);
    else assert.equal(frame.bubble, undefined);
    ack = { epoch, sequence: envelope.content.sequence };
  }
  console.log('PASS: signed pinned primary, grouped arrival, expiry and removal.');
  const withSource = await client.poll(ack, AbortSignal.timeout(8000));
  assert.equal(withSource.epoch, ack.epoch);
  assert.equal(withSource.envelope.presentation.pin, 'n-001');
  assert.equal(withSource.envelope.content.cards.find(card => card.source === 'org.example.music').level, 1);
  const reduced = await client.poll({ epoch: ack.epoch, sequence: withSource.envelope.content.sequence }, AbortSignal.timeout(8000));
  assert.equal(reduced.epoch, ack.epoch);
  const reducedCard = reduced.envelope.content.cards.find(card => card.source === 'org.example.workout');
  assert.deepEqual(reduced.envelope.presentation.pages, [reducedCard.id]);
  assert.equal(reducedCard.level, 1);
  assert.deepEqual(reducedCard.fields, {});
  assert.deepEqual(reduced.envelope.presentation.contexts, []);
  assert.deepEqual(reduced.envelope.presentation.icons, [{ id: reducedCard.id, version: reducedCard.version, icon: 'weight' }]);
  receiver.syncPresentation(reduced.envelope.presentation);
  await receiver.receive(JSON.stringify(reduced.envelope.content), async () => {});
  assert.equal(receiver.frame().contextIcon, 'weight');
  assert.match(receiver.frame().body, /Nuevo aviso autorizado/);
  const revoked = await client.poll({ epoch: ack.epoch, sequence: reduced.envelope.content.sequence }, AbortSignal.timeout(8000));
  assert.equal(revoked.epoch, ack.epoch);
  assert.ok(revoked.envelope.content.sequence > reduced.envelope.content.sequence);
  assert.deepEqual(revoked.envelope.content.cards, []);
  assert.equal(revoked.envelope.presentation.primary, null);
  assert.equal(revoked.envelope.presentation.bubble, null);
  assert.deepEqual(revoked.envelope.presentation.contexts, []);
  console.log('PASS: hot policy edits add a source, reduce a pin to L1, and revoke all content in the same signed instance.');
  ack = { epoch: revoked.epoch, sequence: revoked.envelope.content.sequence };
  let notice, revision;
  const navigationCases = [
    ['notice', /Gira a la derecha/i], ['right', /Gira a la derecha/i], ['straight', /Dirígete a Punto de prueba/],
    ['left', /75 m/], ['straight', /recto/i], ['weight', /Serie 2\/5/],
    ['weight', /Esperando actualización/], [undefined, /^$/],
  ];
  for (const [index, [icon, expected]] of navigationCases.entries()) {
    const { epoch, envelope } = await client.poll(ack, AbortSignal.timeout(8000));
    assert.equal(envelope.protocol, 13);
    if (receiver.syncPresentation(envelope.presentation)) receiver.redrawNext();
    await receiver.receive(JSON.stringify(envelope.content), async () => {});
    const frame = receiver.frame();
    assert.equal(frame.contextIcon, icon);
    assert.match(hudContainers(frame, false, false, Boolean(icon)).find(item => item.containerID === 2).content, expected);
    if (frame.hasContent) {
      notice ??= frame.notice.id;
      assert.equal(frame.notice.id, notice);
      assert.equal(frame.header, 'Mapa de Prueba');
    }
    if (index === 0) revision = frame.notice.version;
    if (index === 1) {
      assert.equal(frame.notice.version, revision);
      assert.ok(envelope.content.sequence > ack.sequence);
    }
    ack = { epoch, sequence: envelope.content.sequence };
  }
  for (const icon of ['straight', 'right', undefined]) {
    const { epoch, envelope } = await client.poll(ack, AbortSignal.timeout(8000));
    if (receiver.syncPresentation(envelope.presentation)) receiver.redrawNext();
    await receiver.receive(JSON.stringify(envelope.content), async () => {});
    assert.equal(receiver.frame().contextIcon, icon);
    assert.equal(envelope.content.cards[0]?.level, icon ? 3 : undefined);
    ack = { epoch, sequence: envelope.content.sequence };
  }
  console.log('PASS: signed navigation from Kotlin extraction and classification to native HUD model; turns, fallback and removal.');
  let chatAlias;
  for (const icon of ['message', 'call', 'email', 'notice', undefined]) {
    const { epoch, envelope } = await client.poll(ack, AbortSignal.timeout(8000));
    if (receiver.syncPresentation(envelope.presentation)) receiver.redrawNext();
    await receiver.receive(JSON.stringify(envelope.content), async () => {});
    const frame = receiver.frame();
    assert.equal(frame.contextIcon, icon);
    if (icon) {
      chatAlias ??= frame.notice.id;
      assert.equal(frame.notice.id, chatAlias);
      assert.equal(envelope.content.cards.length, 1);
    } else assert.equal(frame.hasContent, false);
    ack = { epoch, sequence: envelope.content.sequence };
  }
  console.log('PASS: signed multi-filter icons for one notice, generic fallback and withdrawal.');
  process.exit(0);
}
if (lifecycle) {
  let ack, alias;
  const receiver = new GenericContentReceiver(undefined, () => performance.now(), true);
  for (let sequence = 0; sequence <= 3; sequence++) {
    const response = await client.poll(ack, AbortSignal.timeout(8000));
    assert.equal(response.envelope.content.sequence, sequence);
    assert.equal(response.envelope.content.cards.length, sequence === 0 ? 0 : 1);
    await receiver.receive(JSON.stringify(response.envelope.content), async () => {});
    assert.equal(receiver.cardCount, sequence === 0 || sequence === 3 ? 0 : 1);
    if (sequence !== 0) {
      const card = response.envelope.content.cards[0];
      assert.equal(card.kind, ['created', 'updated', 'removed'][sequence - 1]);
      assert.match(card.id, /^n-[0-9]{3}$/);
      if (alias) assert.equal(card.id, alias); else alias = card.id;
    }
    if (sequence === 1 || sequence === 2) assert.deepEqual(response.envelope.content.cards[0].fields.TEXT.values, [`Prueba sintética 00${sequence}`]);
    ack = { epoch: response.epoch, sequence };
  }
  console.log('PASS: signed empty v0 then one created/updated/removed card; synthetic preflight and exact CORS, no browser claim.');
  process.exit(0);
}
const first = await client.poll(undefined, AbortSignal.timeout(8000));
assert.equal(first.envelope.content.sequence, 1); assert.equal(first.envelope.content.cards.length, 1);
assert.deepEqual(first.envelope.content.cards[0].fields.TEXT.values, ['Prueba sintética 001']);
const next = await client.poll({ epoch: first.epoch, sequence: 1 }, AbortSignal.timeout(8000));
assert.equal(next.epoch, first.epoch); assert.equal(next.envelope.content.sequence, 2);
assert.deepEqual(next.envelope.content.cards[0].fields.TEXT.values, ['Prueba sintética 002']);
console.log('PASS: real Kotlin HTTP ↔ TypeScript WebCrypto; synthetic UTF-8, signed snapshot and ACK.');
