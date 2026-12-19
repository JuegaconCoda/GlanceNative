// Phase 19D.2.1: the Official plugin shows where to get the Android app, as plain text only (Even Hub compliance review, link design).
import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { OFFICIAL_DOWNLOAD_HELP, OFFICIAL_DOWNLOAD_STATE, OFFICIAL_DOWNLOAD_URL, transformOfficialDaily } from '../html-transforms';
import { OFFICIAL_GLASSES_ADDRESS, hudContainers, statusFrame } from '../src/daily-hud';

const URL_TEXT = 'https://github.com/JuegaconCoda/GlanceNative/releases/latest';
const daily = readFileSync(new URL('../daily.html', import.meta.url), 'utf8');
const context = { filename: '/repo/apps/even-hub/daily.html' };
const count = (text: string, needle: string) => text.split(needle).length - 1;

test('the Official page shows exactly the releases/latest address, as text, in the unpaired state and in the help', () => {
  assert.equal(OFFICIAL_DOWNLOAD_URL, URL_TEXT);
  const official = transformOfficialDaily(daily, context);
  assert.equal(count(official, URL_TEXT), 2);
  assert.ok(official.includes(OFFICIAL_DOWNLOAD_STATE) && official.includes(OFFICIAL_DOWNLOAD_HELP));
  assert.match(OFFICIAL_DOWNLOAD_STATE, /¿No tienes la app GlanceNative para Android\? Descárgala en: <span class="download-url">https:\/\/github\.com\/JuegaconCoda\/GlanceNative\/releases\/latest<\/span>/);
  // The state text sits inside the pairing block ("Vincular este móvil"); the help text inside "Cómo conectar".
  const pairing = official.match(/<details id="daily-pairing"[\s\S]*?<\/details>/)![0];
  assert.ok(pairing.includes(OFFICIAL_DOWNLOAD_STATE) && !pairing.includes(OFFICIAL_DOWNLOAD_HELP));
  const help = official.match(/<details>\s*<summary data-i18n="page.howTo">Cómo conectar<\/summary>[\s\S]*?<\/details>/)![0];
  assert.ok(help.includes(OFFICIAL_DOWNLOAD_HELP));
});

test('no navigable element is added: no anchor, href, target, window.open or location.href', () => {
  const official = transformOfficialDaily(daily, context);
  for (const html of [official, OFFICIAL_DOWNLOAD_STATE + OFFICIAL_DOWNLOAD_HELP]) assert.doesNotMatch(html, /<a[\s>]/i);
  assert.doesNotMatch(OFFICIAL_DOWNLOAD_STATE + OFFICIAL_DOWNLOAD_HELP, /href=|target=|onclick/i);
  for (const file of ['../src/daily.ts', '../src/daily-hud.ts', '../html-transforms.ts']) {
    const code = readFileSync(new URL(file, import.meta.url), 'utf8').split('\n').filter(line => !/^\s*\/\//.test(line)).join('\n');
    assert.doesNotMatch(code, /window\.open\(|location\.href\s*=|location\.assign|\.navigate\(|navigator\.clipboard|createElement\(['"]a['"]\)/);
  }
});

test('app.json: the network whitelist and permissions are unchanged and no domain was added', () => {
  const manifest = JSON.parse(readFileSync(new URL('../app.official.json', import.meta.url), 'utf8'));
  // 1.0.0 (19E.4): the description is in English, the listing language; the whitelist is still loopback only.
  assert.deepEqual(manifest.permissions, [{ name: 'network',
    desc: 'Revocable local link to the GlanceNative Android app on this same phone (127.0.0.1 only, never the internet).',
    whitelist: ['http://127.0.0.1:4179'] }]);
  assert.ok(manifest.permissions[0].desc.length >= 1 && manifest.permissions[0].desc.length <= 300);
  assert.equal(manifest.version, '1.0.0');
  assert.equal(manifest.package_id, 'com.glancenative.hub');
});

test('the unpaired glasses screen carries the short address; no other state does', () => {
  assert.equal(OFFICIAL_GLASSES_ADDRESS, 'github.com/JuegaconCoda/GlanceNative');
  const frame = statusFrame('compact', 'unpaired', undefined, OFFICIAL_GLASSES_ADDRESS);
  assert.equal(frame.body, `Vincula este movil\nAbre GlanceNative en Android\n${OFFICIAL_GLASSES_ADDRESS}`);
  assert.equal(statusFrame('compact', 'unpaired').body, 'Vincula este movil\nAbre GlanceNative en Android');
  for (const state of ['startup', 'waiting', 'reconnecting', 'paused', 'error'] as const)
    assert.ok(!statusFrame('compact', state, undefined, OFFICIAL_GLASSES_ADDRESS).body.includes('github'), state);
});

test('the unpaired screen renders inside the 576×288 canvas: three short lines in a body region that holds them', () => {
  for (const mode of ['compact', 'expanded'] as const) {
    const regions = hudContainers(statusFrame(mode, 'unpaired', undefined, OFFICIAL_GLASSES_ADDRESS), false, false, false);
    const body = regions.find(region => region.containerName === 'ei-body')!;
    assert.ok(body.xPosition >= 0 && body.yPosition >= 0 && body.xPosition + body.width <= 576 && body.yPosition + body.height <= 288, mode);
    const lines = body.content.split('\n');
    assert.equal(lines.length, 3);
    // The widest line is the address (36 characters). At the observed ~9 px per character of the G2 font that is ~330 px,
    // well inside the usable width of the body region (width minus padding and border).
    const widest = Math.max(...lines.map(line => line.length));
    assert.equal(widest, 36);
    assert.ok(widest * 9 < body.width - 2 * body.paddingLength - 2 * (body.borderWidth ?? 0), mode);
    // Three lines of ~33 px fit the usable height.
    assert.ok(3 * 33 <= body.height - 2 * body.paddingLength - 2 * (body.borderWidth ?? 0), mode);
  }
});

