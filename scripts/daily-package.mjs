import assert from 'node:assert/strict';
import { readFile, writeFile, readdir, stat, mkdir, realpath } from 'node:fs/promises';
import { createHash } from 'node:crypto';
import { execFileSync } from 'node:child_process';
import { fileURLToPath } from 'node:url';
import { resolve, sep } from 'node:path';
import { NOTICES_FILE, escapeHtml, noticesSection, thirdPartyNotices } from './third-party-notices.mjs';

const root = fileURLToPath(new URL('../', import.meta.url));
const app = resolve(root, 'apps/even-hub');
export async function dailyManifest(official = false) {
  const manifest = JSON.parse(await readFile(resolve(app, 'app.official.json'), 'utf8'));
  assert.equal(manifest.package_id, 'com.evenintelligence.official.hub');
  assert.equal(manifest.entrypoint, 'index.html');
  assert.match(manifest.version, /^\d+\.\d+\.\d+$/); assert.equal(manifest.min_sdk_version, '0.0.16'); assert.equal(manifest.min_app_version, '2.2.10');
  assert.equal(manifest.permissions.length, 1); assert.equal(manifest.permissions[0].name, 'network');
  assert.deepEqual(manifest.permissions[0].whitelist, ['http://127.0.0.1:4179']); return manifest;
}
export async function finalizeDaily(directory = resolve(app, 'dist-official'), official = true) {
  const base = await realpath(root), target = await realpath(directory);
  assert.ok(target.toLowerCase().startsWith((base + sep).toLowerCase()));
  const manifest = await dailyManifest(official);
  const buildLabel = 'Build oficial local';
  const buildKey = 'page.buildOfficial';
  // LF always: the package must not depend on the line endings of the checkout (19D.0.1).
  let html = (await readFile(resolve(target, 'daily.html'), 'utf8')).replace(/\r+\n/g, '\n');
  assert.ok(html.includes('EI-F10-DAILY-01') && !html.includes('ei-package-version'));
  html = html.replace('<head>', `<head><meta name="ei-package-version" content="${manifest.version}">`)
    .replace('<summary data-i18n="page.diagnostics">Diagnóstico</summary>', `<summary data-i18n="page.diagnostics">Diagnóstico</summary><p id="package-build" class="details-body"><span data-i18n="${buildKey}">${buildLabel}</span> ${manifest.version} · <span data-i18n="page.dailyConnection">conexión habitual</span></p>`);
  const notices = await thirdPartyNotices();
  assert.equal(html.split('</main>').length, 2); html = html.replace('</main>', () => noticesSection(notices));
  await writeFile(resolve(target, NOTICES_FILE), notices);
  await writeFile(resolve(target, 'daily.html'), html); await writeFile(resolve(target, 'index.html'), html);
}
export async function inspectDaily(directory = resolve(app, 'dist-official'), official = true) {
  const files = new Map();
  async function walk(folder, prefix = '') {
    for (const entry of await readdir(folder, { withFileTypes: true })) {
      if (!prefix && entry.name === 'assets' && entry.isDirectory()) { await walk(resolve(folder, entry.name), 'assets/'); continue; }
      const name = prefix + entry.name;
      // 19A: no image ships in the package (the Even G2 product pictures were removed; no third-party artwork).
      assert.ok(entry.isFile() && (['index.html', 'daily.html', NOTICES_FILE].includes(name) || /^assets\/[A-Za-z0-9_-]+\.(js|css)$/.test(name)), 'Unexpected input');
      const bytes = await readFile(resolve(folder, entry.name)); assert.ok(bytes.length < 512000);
      assert.doesNotMatch(bytes.toString('utf8'), /(?:EI1|EIO)\.[a-f0-9]{32}\.[a-f0-9]{64}\.[a-f0-9]{64}|#ei_probe=[a-f0-9]{64}/, 'Credential embedded in package');
      files.set(name, { bytes, modified: (await stat(resolve(folder, entry.name))).mtimeMs });
    }
  }
  await walk(directory); assert.ok(files.size <= 8);
  const main = files.get('index.html')?.bytes, named = files.get('daily.html')?.bytes; assert.ok(main && named && main.equals(named));
  const html = main.toString('utf8'), manifest = await dailyManifest(official), notices = await thirdPartyNotices();
  assert.equal(files.get(NOTICES_FILE)?.bytes.toString('utf8'), notices, 'Third-party notices missing or altered');
  assert.ok(html.includes(escapeHtml(notices)), 'Third-party notices missing from the page');
  assert.ok(html.includes(`content="${manifest.version}"`) && html.includes(`Build oficial local</span> ${manifest.version}`));
  assert.ok(html.includes('EI-F10-DAILY-01') && !html.includes('pairing-only'));
  if (official) {
    assert.doesNotMatch(html, /Probar giro sintético/);
    const js = [...files].filter(([name]) => name.endsWith('.js')).map(([, value]) => value.bytes.toString('utf8')).join('\n');
    assert.match(js, /com\.evenintelligence\.official\.hub\.durable-density\.v1/);
    const forbidden = js.match(/com\.evenintelligence\.(?!official\.hub\b)[a-z]|PRUEBA SINTETICA|Prueba habitual actualizada|daily-bubble-expired|context-sample-error/);
    assert.ok(!forbidden, `Unexpected code in official bundle: ${forbidden?.[0]}`);
  }
  assert.match(html, /<input type="radio" name="daily-density" value="auto"><span data-i18n="page.automatic">Automática<\/span>/);
  for (const ref of html.matchAll(/(?:src|href)="([^"]+)"/g)) { assert.match(ref[1], /^\.\/assets\/[A-Za-z0-9_-]+\.(js|css)$/); assert.ok(files.has(ref[1].slice(2))); }
  return [...files].map(([path, value]) => ({ path, bytes: value.bytes.length, sha256: createHash('sha256').update(value.bytes).digest('hex'), modified: value.modified }));
}
if (process.argv[1] && resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  if (!process.argv.includes('--official') || !process.argv.includes('--finalize')) throw new Error('Use --official --finalize: this tree only contains the Official plugin.');
  const directory = resolve(app, 'dist-official');
  await finalizeDaily(directory, true);
  await inspectDaily(directory, true);
}
