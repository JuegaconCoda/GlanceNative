import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import path from 'node:path';

/** GlanceNative for Even G2: manifest, listing and visible texts of the Official plugin. */
const app = path.dirname(path.dirname(fileURLToPath(import.meta.url)));
const json = (name: string) => JSON.parse(readFileSync(path.join(app, name), 'utf8'));

test('the Official plugin manifest has its own registration, loopback origin and SDK minimums', () => {
  const manifest = json('app.official.json'), listing = json('listing.official.json');
  assert.equal(manifest.name, 'GlanceNative');
  // D20: a new Even Hub app; the former `com.evenintelligence.official.hub` registration is left untouched.
  assert.equal(manifest.package_id, 'com.glancenative.hub');
  assert.equal(listing.package_id, manifest.package_id);
  // Even Hub rules: reverse domain, lowercase letters and digits only, and no "even" anywhere in the identity.
  assert.match(manifest.package_id, /^[a-z][a-z0-9]*(\.[a-z][a-z0-9]*)+$/);
  assert.doesNotMatch(manifest.package_id + manifest.name, /even/i);
  assert.deepEqual(manifest.permissions[0].whitelist, ['http://127.0.0.1:4179']);
  assert.equal(manifest.min_sdk_version, '0.0.16');
});

test('1.0.0 (19E.4): English listing within the Even Hub limits, naming the Android app, the demo and independence', () => {
  const listing = json('listing.official.json'), manifest = json('app.official.json');
  assert.equal(manifest.version, '1.0.0');
  assert.deepEqual(manifest.supported_languages, ['en', 'es']);
  assert.equal(listing.tagline, 'Your chosen Android notifications on the G2');
  assert.ok(listing.name.length <= 20 && listing.tagline.length >= 1 && listing.tagline.length <= 50 && listing.description.length <= 2000);
  assert.doesNotMatch(listing.name + listing.tagline, /even/i);
  assert.match(listing.description, /not affiliated with Even Realities/);
  assert.match(listing.description, /github\.com\/JuegaconCoda\/GlanceNative\/releases\/latest/);
  assert.match(listing.description, /demo with invented data/);
  assert.match(listing.description, /GPL-3\.0-only/);
});

test('the HUD and page texts use the GlanceNative brand', () => {
  assert.match(readFileSync(path.join(app, 'src/daily-hud.ts'), 'utf8'), /header: 'GLANCENATIVE'/);
  assert.doesNotMatch(readFileSync(path.join(app, 'daily.html'), 'utf8'), /even[ _-]?intelligence/i);
});
