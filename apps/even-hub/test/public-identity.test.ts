import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import path from 'node:path';

/** GlanceNative for Even G2: manifest, listing and visible texts of the Official plugin. */
const app = path.dirname(path.dirname(fileURLToPath(import.meta.url)));
const json = (name: string) => JSON.parse(readFileSync(path.join(app, name), 'utf8'));

test('the Official plugin manifest keeps its registration, loopback origin and SDK minimums', () => {
  const manifest = json('app.official.json');
  assert.equal(manifest.name, 'GlanceNative');
  assert.equal(manifest.package_id, 'com.evenintelligence.official.hub'); // existing Even Hub registration
  assert.deepEqual(manifest.permissions[0].whitelist, ['http://127.0.0.1:4179']);
  assert.equal(manifest.min_sdk_version, '0.0.16');
});

test('the listing names the edition and states independence from Even Realities', () => {
  const listing = json('listing.official.json');
  assert.equal(listing.tagline, 'GlanceNative for Even G2');
  assert.ok(listing.name.length <= 20 && listing.tagline.length <= 50);
  assert.match(listing.description, /sin afiliación con Even Realities/);
});

test('the HUD and page texts use the GlanceNative brand', () => {
  assert.match(readFileSync(path.join(app, 'src/daily-hud.ts'), 'utf8'), /header: 'GLANCENATIVE'/);
  assert.doesNotMatch(readFileSync(path.join(app, 'daily.html'), 'utf8'), /even[ _-]?intelligence/i);
});
