// SPDX-License-Identifier: GPL-3.0-only
import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { DEMO_SCENES, DEMO_SOURCE, DemoPlayer, demoEnvelope } from '../src/demo';
import { parseDailyEnvelope } from '../src/durable-client';
import { setEnvironment } from '../src/i18n';

/** 19E.4 (D18 Q1): the demo scenes are fixed invented data that pass the real parser, in both languages. */
const inLocale = async (locale: 'es' | 'en', run: () => Promise<void>) => {
  setEnvironment({ locale, clock: '24' });
  try { await run(); } finally { setEnvironment({ locale: 'es' }); }
};

test('every demo scene is a valid protocol 14 envelope with invented sources and DEMO labels, in es and en', async () => {
  for (const locale of ['es', 'en'] as const) await inLocale(locale, async () => {
    for (const scene of DEMO_SCENES.filter(item => item !== 'end')) {
      const envelope = parseDailyEnvelope(demoEnvelope(scene, 3));
      if (envelope.protocol !== 14) throw new Error('demo scenes are protocol 14');
      assert.equal(envelope.presentation.locale, locale);
      for (const card of envelope.content.cards) assert.ok(card.source.startsWith(DEMO_SOURCE + '.'), card.source);
      assert.ok(envelope.presentation.labels?.length);
      for (const label of envelope.presentation.labels ?? []) assert.match(label.name, /^DEMO · /);
    }
  });
});

test('the player walks L1, L3, roundabout, exit, rest, transit, two pinned pages and the end screen, then starts again', async () => {
  for (const locale of ['es', 'en'] as const) await inLocale(locale, async () => {
    let now = 0;
    const player = new DemoPlayer('auto', true, () => now);
    await player.go(0);
    const frames = [];
    for (let step = 0; step < 10; step++) { frames.push({ scene: player.scene, ...player.frame() }); await player.next(); }
    assert.deepEqual(frames.map(frame => frame.scene),
      ['messageL1', 'messageL3', 'roundabout', 'exit', 'rest', 'transit', 'pinned', 'pinned', 'end', 'messageL1']);
    for (const frame of frames) assert.match(frame.header, /DEMO/);
    assert.deepEqual(frames.slice(2, 4).map(frame => frame.contextIcon), ['roundabout', 'exit']);
    assert.equal(frames[0].body, locale === 'es' ? 'Nuevo aviso autorizado' : 'New allowed notification', 'L1 shows the notice only');
    assert.match(frames[1].body, /Laura/, 'L3 shows sender and text');
    assert.match(frames[2].body, locale === 'es' ? /300 m/ : /1000 ft/);
    assert.equal(frames[6].pinned, true); assert.match(frames[6].footer, /1\/2/); assert.match(frames[7].footer, /2\/2/);
    assert.match(frames[8].body, /github\.com\/JuegaconCoda\/GlanceNative/);
  });
});

test('the rest countdown moves with time and ends', async () => {
  let now = 0;
  const player = new DemoPlayer('compact', true, () => now);
  await player.go(DEMO_SCENES.indexOf('rest'));
  assert.match(player.frame().body, /Restan 0:45/);
  assert.equal(player.tickMs, 1000);
  now += 2500; await player.apply();
  assert.match(player.frame().body, /Restan 0:43/);
  now += 60_000; await player.apply();
  assert.equal(player.tickMs, undefined);
  assert.doesNotMatch(player.frame().body, /Restan/);
});

test('demo.ts reads nothing from the phone: no network, no storage, no SDK bridge', () => {
  const code = readFileSync(new URL('../src/demo.ts', import.meta.url), 'utf8').replace(/^\s*(\/\/|\*|\/\*\*).*$/gmu, '');
  for (const forbidden of ['fetch', 'Storage', 'bridge', 'XMLHttpRequest', 'WebSocket', 'navigator', 'document', 'import(']) assert.ok(!code.includes(forbidden), forbidden);
});
