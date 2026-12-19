// Tests for check-before-push.mjs (19E.R): one trap file per rule, each must be found, and a push that contains it
// must be blocked by the real pre-push entry point. Trap strings are assembled at run time so this file itself
// passes the check. Run: node --test scripts/check-before-push.test.mjs
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { execFileSync, spawnSync } from 'node:child_process';
import { mkdtempSync, writeFileSync, mkdirSync, rmSync, readFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join, dirname } from 'node:path';
import { fileURLToPath } from 'node:url';
import { buildRules, scanBlob, scanCommit, PUBLIC_IDENTITIES } from './check-before-push.mjs';

const SCRIPT = join(dirname(fileURLToPath(import.meta.url)), 'check-before-push.mjs');
const FAKE_USER = 'trapuser' + '19er';
const env = { USERNAME: FAKE_USER };
// Private names are never written in this public file: the tests use synthetic stand-ins passed as extra patterns,
// exactly as the real private patterns file is passed with --patterns.
const SYNTHETIC_PRIVATE = ['tr' + 'ap-extra-[0-9]+', 'Synthetic' + 'PrivateRepo', 'synthetic' + '-keys-folder', 'cs:Camel' + 'OnlyName'];
const rules = buildRules(env, SYNTHETIC_PRIVATE);
const j = (...p) => p.join('');

/** [rule, path, content]: one trap per pattern. */
const TRAPS = [
  ['key-file', 'release/official.jks', 'x'],
  ['key-file', 'certs/upload.p12', 'x'],
  ['key-file', 'certs/cert.pem', 'x'],
  ['signing-config', j('signing', '.local.json'), '{}'],
  ['signing-config', 'apps/android/local.properties', 'sdk.dir=x'],
  ['signing-config', '.env.production', 'A=1'],
  ['build-artifact', 'out/GlanceNative-0.9.5.apk', 'x'],
  ['build-artifact', 'out/plugin.ehpk', 'x'],
  ['build-artifact', 'artifacts/notes.txt', 'x'],
  ['private-key', 'notes/key.txt', j('-----BEGIN ', 'RSA ', 'PRIVATE ', 'KEY-----\nMIIE\n')],
  ['keystore-bytes', 'docs/innocent.bin', Buffer.from([0xfe, 0xed, 0xfe, 0xed, 0, 0, 0, 2])],
  // PKCS#12 (keytool's default type): SEQUENCE, version 3, ContentInfo with the pkcs7-data OID.
  ['keystore-bytes', 'docs/release.dat', Buffer.from([0x30, 0x82, 0x0a, 0x10, 0x02, 0x01, 0x03, 0x30, 0x82, 0x09, 0xc6, 0x06, 0x09,
    0x2a, 0x86, 0x48, 0x86, 0xf7, 0x0d, 0x01, 0x07, 0x01, 0xa0, 0x82])],
  ['private-key', 'docs/b64.txt', j('MII', 'EvQIBADANBgkqhkiG9w0BAQEFAASCBKcwggSjAgEAAoIBAQC7', 'x'.repeat(30))],
  ['password', 'apps/android/sign.gradle.kts', j('storePass', 'word = "hunter2hunter2"')],
  ['password', 'config.json', j('{ "pass', 'word": "s3cr3t-value" }')],
  ['password', 'docs/sign.md', j('apksigner sign --ks-pass ', 'pa', 'ss:Hunter2Hunter2')],
  ['password', 'docs/keytool.md', j('keytool -list -store', 'pass Hunter2Hunter2')],
  ['password', 'gradle.properties.txt', j('android.injected.signing.store.pass', 'word=Hunter2Hunter2')],
  ['password', 'app/build.gradle', j('storePass', "word 'Hunter2Hunter2'")],
  ['token', 'notes/token.md', j('gh', 'p_', 'A'.repeat(36))],
  ['token', 'notes/npm.md', j('np', 'm_', 'b'.repeat(36))],
  ['token', 'notes/refresh.json', j('{"refresh', '_token": "', 'abcdefghij'.repeat(3), '"}')],
  ['personal-path', 'docs/env.md', j('C:', '\\Users\\', 'someone\\Projects')],
  ['personal-path', 'docs/env2.md', j('/c/', 'Users/', 'someone/x')],
  ['user-name', 'docs/who.md', `built by ${FAKE_USER.toUpperCase()} today`],
  ['user-name', 'docs/utf16.txt', Buffer.concat([Buffer.from([0xff, 0xfe]), Buffer.from(`owner: ${FAKE_USER}`, 'utf16le')])],
  ['user-name', 'docs/utf16-nobom.txt', Buffer.from(`owner: ${FAKE_USER}`, 'utf16le')],
  ['personal-path', 'docs/zero-prefixed.bin', Buffer.concat([Buffer.from([0, 1, 2]), Buffer.from(j('C:', '\\Users\\', 'someone\\x'), 'latin1')])],
  ['non-official-id', 'apps/hub.json', j('"package_id": "com.evenintelligence', '.other.hub"')],
  ['private-pattern', 'docs/p.md', j('see Synthetic', 'PrivateRepo/docs')],
  ['private-pattern', 'docs/k.md', j('D:/synthetic', '-keys-folder/x')],
  ['private-pattern', 'docs/e.md', j('tr', 'ap-extra-42')],
];

for (const [rule, path, content] of TRAPS) {
  test(`trap for ${rule}: ${path}`, () => {
    const found = scanBlob(rules, path, Buffer.isBuffer(content) ? content : Buffer.from(content));
    assert.ok(found.some(f => f.rule === rule), `${rule} not detected in ${path}: ${JSON.stringify(found)}`);
    for (const f of found) assert.ok(!String(content).includes(f.sample) || f.sample === path || f.sample.length <= 8,
      'findings must not print the whole secret');
  });
}

test('Official identifiers and public text are not findings', () => {
  const clean = [
    ['apps/even-hub/app.official.json', '"package_id": "com.glancenative.hub"'],
    ['CHANGELOG.md', 'The plugin was com.evenintelligence.official.hub until 0.1.20'],
    ['apps/android/Store.kt', 'const val KEY_ALIAS = "com.evenintelligence.durable.v1"'],
    ['apps/android/A.kt', 'package com.glancenative.advanced'],
    ['README.md', 'The certificate SHA-256 is 0d0b881bf19accaef82ed5a3a798c01634410a3af8199ac59ae09ace1157ff1e'],
    ['docs/building.md', 'Set ANDROID_HOME, or apksigner --ks-pass env:GN_PASS'],
  ];
  for (const [p, c] of clean) assert.deepEqual(scanBlob(rules, p, Buffer.from(c)), [], `${p}: ${c}`);
});

test('the «Coda» authorship is an exception in README and the site only', () => {
  const coda = buildRules({ USERNAME: 'Coda' });
  assert.deepEqual(scanBlob(coda, 'README.md', Buffer.from('Made by Coda')), []);
  assert.deepEqual(scanBlob(coda, 'site/index.html', Buffer.from('Coda')), []);
  assert.ok(scanBlob(coda, 'apps/android/X.kt', Buffer.from('// Coda')).some(f => f.rule === 'user-name'));
});

test('a "cs:" pattern is case-sensitive, the others are not', () => {
  assert.ok(scanBlob(rules, 'a.md', Buffer.from(j('the Camel', 'OnlyName repo'))).some(f => f.rule === 'private-pattern'));
  assert.deepEqual(scanBlob(rules, 'a.md', Buffer.from(j('com.camel', 'onlyname.hub'))), []);
  assert.ok(scanBlob(rules, 'a.md', Buffer.from(j('SYNTHETIC', 'PRIVATEREPO'))).some(f => f.rule === 'private-pattern'));
});

test('commit identity and message are checked', () => {
  assert.deepEqual(scanCommit(rules, 'a'.repeat(40), PUBLIC_IDENTITIES[0], PUBLIC_IDENTITIES[0], 'Plugin 0.1.20'), []);
  assert.ok(scanCommit(rules, 'a'.repeat(40), 'Someone <me@example.com>', PUBLIC_IDENTITIES[0], 'x').some(f => f.rule === 'identity'));
  assert.ok(scanCommit(rules, 'a'.repeat(40), PUBLIC_IDENTITIES[0], PUBLIC_IDENTITIES[0], j('from Synthetic', 'PrivateRepo')).some(f => f.rule === 'private-pattern'));
});

test('the pre-push entry point blocks a push that contains a trap, and lets a clean one through', () => {
  const dir = mkdtempSync(join(tmpdir(), 'gn-prepush-'));
  try {
    const g = (...a) => execFileSync('git', a, { cwd: dir, encoding: 'utf8' }).trim();
    g('init', '-q', '-b', 'main');
    g('config', 'user.name', 'Coda'); g('config', 'user.email', '94537086+JuegaconCoda@users.noreply.github.com');
    g('config', 'commit.gpgsign', 'false');
    writeFileSync(join(dir, 'README.md'), 'clean\n');
    g('add', '.'); g('commit', '-q', '-m', 'clean');
    const patterns = join(mkdtempSync(join(tmpdir(), 'gn-patterns-')), 'private-patterns.txt');
    writeFileSync(patterns, '# synthetic\n' + SYNTHETIC_PRIVATE.join('\n') + '\n');
    const run = sha => spawnSync(process.execPath, [SCRIPT, '--pre-push', 'origin', 'https://example.invalid/r.git', '--patterns', patterns],
      { cwd: dir, input: `refs/heads/main ${sha} refs/heads/main ${'0'.repeat(40)}\n`, encoding: 'utf8', env: { ...process.env, ...env } });
    const ok = run(g('rev-parse', 'HEAD'));
    assert.equal(ok.status, 0, ok.stderr);
    for (const [rule, path, content] of TRAPS) {
      mkdirSync(join(dir, dirname(path)), { recursive: true });
      writeFileSync(join(dir, path), content);
      g('add', '-f', path); g('commit', '-q', '-m', `trap ${rule}`);
      const blocked = run(g('rev-parse', 'HEAD'));
      assert.equal(blocked.status, 1, `push with ${rule} (${path}) was not blocked`);
      assert.match(blocked.stderr, new RegExp(`\\[${rule}\\]`));
      g('reset', '-q', '--hard', 'HEAD~1');
      rmSync(join(dir, path), { force: true });
    }
  } finally { rmSync(dir, { recursive: true, force: true }); }
});

test('the installed hook blocks a real git push, also of an annotated tag', () => {
  const root = mkdtempSync(join(tmpdir(), 'gn-hook-'));
  const work = join(root, 'work'), bare = join(root, 'remote.git');
  try {
    execFileSync('git', ['init', '-q', '--bare', bare]);
    mkdirSync(work);
    const gEnv = { ...process.env, ...env, GIT_TERMINAL_PROMPT: '0' };
    const g = (...a) => execFileSync('git', a, { cwd: work, encoding: 'utf8', env: gEnv }).trim();
    const push = (...a) => spawnSync('git', ['push', ...a], { cwd: work, encoding: 'utf8', env: gEnv });
    g('init', '-q', '-b', 'main');
    g('config', 'user.name', 'Coda'); g('config', 'user.email', '94537086+JuegaconCoda@users.noreply.github.com');
    g('config', 'commit.gpgsign', 'false'); g('config', 'tag.gpgsign', 'false');
    g('remote', 'add', 'origin', bare);
    mkdirSync(join(work, 'scripts'));
    for (const f of ['check-before-push.mjs']) writeFileSync(join(work, 'scripts', f), readFileSync(SCRIPT));
    execFileSync(process.execPath, [join(work, 'scripts', 'check-before-push.mjs'), '--install-hook'], { cwd: work });
    writeFileSync(join(work, 'README.md'), 'clean\n');
    g('add', '.'); g('commit', '-q', '-m', 'clean');
    const clean = push('-q', 'origin', 'main');
    assert.equal(clean.status, 0, clean.stderr);
    // A commit with a personal path is refused and does not reach the remote.
    writeFileSync(join(work, 'notes.md'), j('C:', '\\Users\\', 'someone\\x\n'));
    g('add', '.'); g('commit', '-q', '-m', 'leak');
    const leak = push('-q', 'origin', 'main');
    assert.notEqual(leak.status, 0); assert.match(leak.stderr, /\[personal-path\]/);
    g('reset', '-q', '--hard', 'HEAD~1');
    // Annotated tag: message with the user name, and a tagger that is not a public identity.
    g('-c', 'user.name=Leak', '-c', 'user.email=leak@example.com', 'tag', '-a', 't1', '-m', `tag by ${FAKE_USER}`);
    const tag = push('-q', 'origin', 't1');
    assert.notEqual(tag.status, 0); assert.match(tag.stderr, /\[(user-name|identity)\]/);
    const remoteTags = execFileSync('git', ['--git-dir', bare, 'tag'], { encoding: 'utf8' }).trim();
    assert.equal(remoteTags, '', 'the tag must not reach the remote');
  } finally { rmSync(root, { recursive: true, force: true }); }
});
