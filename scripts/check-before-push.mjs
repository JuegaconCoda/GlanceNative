#!/usr/bin/env node
// Check before push (19E.R). Work now happens directly in this public repository, so nothing private may enter it:
// key and certificate files, passwords and tokens, personal paths, the current Windows user name, development-only
// identifiers and references to private material. The script contains no secret; the user name and any extra private
// patterns are read at run time from the environment, never written here.
//
//   node scripts/check-before-push.mjs                 # current tree (HEAD) + working copy (tracked and new files)
//   node scripts/check-before-push.mjs --history       # every blob and commit reachable from any ref
//   node scripts/check-before-push.mjs --pre-push R U  # as a Git pre-push hook (reads refs on stdin)
//   node scripts/check-before-push.mjs --install-hook  # writes .git/hooks/pre-push in this clone
//   node scripts/check-before-push.mjs --patterns FILE # extra private patterns, one regex per line (outside the repo);
//                                                      # "#" starts a comment, "cs:" makes a line case-sensitive
//
// Extra patterns can also come from the GN_PRIVATE_PATTERNS_FILE environment variable. Exit code 0 = clean,
// 1 = findings (the push is blocked), 2 = the check itself failed.
import { execFileSync, spawnSync } from 'node:child_process';
import { existsSync, readFileSync, writeFileSync, chmodSync } from 'node:fs';
import { join, resolve, dirname } from 'node:path';
import { fileURLToPath } from 'node:url';

const ZERO = /^0+$/;
// This public file holds only generic rules. Names of private repositories, folders, internal builds and registrations
// are never written here: they live in a private patterns file outside the repository, passed with --patterns.

/** Exceptions, each with its reason. A finding is ignored only if rule, path and matched text all fit. */
export const EXCEPTIONS = [
  { rule: 'user-name', text: /^coda$/i, path: /^(README(\.es)?\.md|LICENSE|CHANGELOG(\.es)?\.md|CONTRIBUTING(\.es)?\.md|SECURITY(\.es)?\.md|PRIVACY(\.es)?\.md|site\/.*|docs\/.*)$/,
    why: '«Coda» is the public authorship pseudonym (README, site and documents); it is only a user name on some machines.' },
  { rule: 'user-name', text: /^coda$/i, path: /^<commit>$/, why: 'Public commit author «Coda» with its GitHub noreply address.' },
];

/** Commit identities that may appear in public history. Any other author or committer blocks the push. */
export const PUBLIC_IDENTITIES = [
  'Coda <94537086+JuegaconCoda@users.noreply.github.com>', // owner, GitHub noreply address
  'GlanceNative <glancenative@gmail.com>',                 // public project contact (SECURITY.md)
  'GlanceNative Prototype <prototype@glancenative.invalid>', // early public commits, non-routable address
];

const escape = s => s.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');

export function buildRules(env = process.env, extra = []) {
  const rules = [
    // 1. Key, certificate, signing and build artifacts, by path.
    { id: 'key-file', kind: 'path', re: /(^|\/)[^/]*\.(jks|keystore|bks|p12|pfx|pem|key|der|crt|cer|p8|ppk)$/i },
    { id: 'signing-config', kind: 'path', re: /(^|\/)(signing[^/]*\.json|local\.properties|keystore\.properties|\.env[^/]*|credentials[^/]*)$/i },
    { id: 'build-artifact', kind: 'path', re: /(^|\/)[^/]*\.(apk|aab|ehpk|idsig)$|(^|\/)artifacts\//i },
    // 2. Key material in content, whatever the file is called.
    { id: 'private-key', kind: 'text', re: new RegExp('-----BEGIN ([A-Z0-9]+ )*PRIVATE ' + 'KEY-----') },
    { id: 'keystore-bytes', kind: 'bytes' }, // JKS / JCEKS magic numbers, DER keys and PKCS#12 (see scanBlob)
    { id: 'private-key', kind: 'text', re: /\bMII[A-Za-z0-9+/]{60,}/ }, // base64 DER block (PKCS#8, PKCS#12, certificate)
    // 3. Passwords and tokens.
    { id: 'password', kind: 'text',
      re: /\b(store|key|ks|keystore|signing)[-_ ]?pass(word)?\b["']?\s*[:=]\s*["']?(?!env:|file:|stdin|\$|<|\{|System\.getenv|providers\.)[^\s"'<>,;)]{4,}/i },
    { id: 'password', kind: 'text', re: /\b(password|passwd|pwd)\b["']?\s*[:=]\s*["'][^"'\s]{6,}["']/i },
    { id: 'password', kind: 'text', re: new RegExp('(?<![A-Za-z])pass' + `:(?![\\s(])[^\\s"'<>]{4,}`) },    // apksigner --ks-pass pass:…
    { id: 'password', kind: 'text', re: /-(store|key|src|dest)pass\s+(?!\$|<|env\b)[^\s"'<>]{4,}/i },     // keytool -storepass …
    { id: 'password', kind: 'text', re: /\bsigning\.(store|key)\.password\s*=\s*\S{4,}/i },               // android.injected.signing.*
    { id: 'password', kind: 'text', re: /\b(store|key)Password\s+["'][^"']{4,}["']/i },                  // Groovy: storePassword '…'
    { id: 'token', kind: 'text',
      re: /\b(gh[pousr]_[A-Za-z0-9]{36,}|github_pat_[A-Za-z0-9_]{40,}|npm_[A-Za-z0-9]{36}|AKIA[0-9A-Z]{16}|sk-ant-[A-Za-z0-9_-]{20,}|xox[abprs]-[A-Za-z0-9-]{10,}|AIza[0-9A-Za-z_-]{35})\b/ },
    { id: 'token', kind: 'text', re: /["']?(refresh|access|auth|bearer|api)[-_]?(token|key)["']?\s*[:=]\s*["'][A-Za-z0-9._~+/=-]{20,}["']/i },
    // 4. Personal paths and the current Windows user name.
    { id: 'personal-path', kind: 'text', re: /\b[A-Za-z]:(\\\\|\\|\/)Users(\\\\|\\|\/)(?!Public\b|Default\b|<|%|\$|\{)[^\\/\s"'`<>]+/i },
    { id: 'personal-path', kind: 'text', re: /\/(mnt\/)?[a-z]\/Users\/[^/\s"'`<>]+/i },
  ];
  const user = (env.USERNAME || env.USER || '').trim();
  if (user.length >= 3) rules.push({ id: 'user-name', kind: 'text', re: new RegExp(`(?<![A-Za-z0-9])${escape(user)}(?![A-Za-z0-9])`, 'i') });
  rules.push(
    // 5. Identifiers outside the Official ones. In the former namespace only com.evenintelligence.official.hub (plugin up
    // to 0.1.20, still in the history) and com.evenintelligence.durable.v1 (Android Keystore alias, PublicIdentityTest)
    // are public. The plugin is com.glancenative.hub since 1.0.0 (D20), outside this namespace.
    { id: 'non-official-id', kind: 'text', re: /\bcom\.evenintelligence\.(?!official\.hub\b|durable\.v1\b)[a-z0-9_]+/i },
  );
  // Extra patterns ignore case, except lines that start with "cs:" (case-sensitive).
  for (const line of extra) rules.push({ id: 'private-pattern', kind: 'text',
    re: line.startsWith('cs:') ? new RegExp(line.slice(3)) : new RegExp(line, 'i') });
  return rules;
}

export function loadExtraPatterns(file) {
  if (!file) return [];
  if (!existsSync(file)) throw new Error(`patterns file not found: ${file}`);
  return readFileSync(file, 'utf8').split(/\r?\n/).map(l => l.trim()).filter(l => l && !l.startsWith('#'));
}

const excepted = (rule, path, text) => EXCEPTIONS.some(e => e.rule === rule && e.path.test(path) && e.text.test(text));

/** Scans one file (path + bytes). Returns findings without the matched secret itself: only rule, place and a mask. */
export function scanBlob(rules, path, buf) {
  const out = [];
  for (const r of rules) if (r.kind === 'path' && r.re.test(path)) out.push({ rule: r.id, path, line: 0, sample: path });
  const kind = keyMaterial(buf);
  if (kind) out.push({ rule: 'keystore-bytes', path, line: 0, sample: kind });
  const decoded = decode(buf);
  // Text files: every text rule. Binary files: the rules that would reveal identity or private material, over the
  // Latin-1 and UTF-16LE readings of the bytes (paths or a user name embedded in metadata).
  const views = decoded !== null ? [decoded] : [buf.toString('latin1'), buf.toString('utf16le')];
  const binaryRules = new Set(['user-name', 'personal-path', 'private-pattern', 'non-official-id', 'token', 'private-key', 'password']);
  for (const text of views) {
    const lines = text.split('\n');
    for (const r of rules) {
      if (r.kind !== 'text' || (decoded === null && !binaryRules.has(r.id))) continue;
      lines.forEach((l, i) => {
        const m = l.match(r.re);
        if (m && !excepted(r.id, path, m[0])) out.push({ rule: r.id, path, line: decoded !== null ? i + 1 : 0, sample: mask(m[0]) });
      });
    }
  }
  return out;
}

const OID_PKCS = Buffer.from([0x2a, 0x86, 0x48, 0x86, 0xf7, 0x0d, 0x01]); // 1.2.840.113549.1 (PKCS family)
const OID_EC = Buffer.from([0x2a, 0x86, 0x48, 0xce, 0x3d]);                 // 1.2.840.10045 (EC keys)

/** Recognizes keystores and DER keys by their bytes, whatever the file is called. */
function keyMaterial(buf) {
  if (buf.length < 4) return null;
  const magic = buf.readUInt32BE(0);
  if (magic === 0xfeedfeed) return 'Java keystore (JKS) header';
  if (magic === 0xcececece) return 'Java keystore (JCEKS) header';
  // DER SEQUENCE with a long length (30 82 / 30 83 / 30 80) carrying a PKCS or EC OID near the start: PKCS#12 (.p12/.pfx,
  // the default keystore type since JDK 9), PKCS#8 keys or certificates.
  if (buf[0] === 0x30 && [0x80, 0x81, 0x82, 0x83, 0x84].includes(buf[1])) {
    const head = buf.subarray(0, 96);
    if (head.includes(OID_PKCS) || head.includes(OID_EC)) return 'DER key, certificate or PKCS#12 keystore';
  }
  return null;
}

/** Returns the text of a text file (UTF-8, or UTF-16 with BOM or NUL-interleaved), or null for a binary file. */
function decode(buf) {
  if (buf[0] === 0xff && buf[1] === 0xfe) return buf.subarray(2).toString('utf16le');
  if (buf[0] === 0xfe && buf[1] === 0xff) {
    const be = Buffer.from(buf.subarray(2, 2 + ((buf.length - 2) & ~1)));
    return be.swap16().toString('utf16le');
  }
  const head = buf.subarray(0, 8000);
  if (!head.includes(0)) return buf.toString('utf8');
  // UTF-16LE without BOM: most odd bytes are zero and even bytes are not.
  let odd = 0, even = 0;
  const n = Math.min(head.length & ~1, 2000);
  for (let i = 0; i < n; i += 2) { if (head[i] !== 0) even++; if (head[i + 1] === 0) odd++; }
  if (n >= 8 && odd / (n / 2) > 0.8 && even / (n / 2) > 0.8) return buf.subarray(0, buf.length & ~1).toString('utf16le');
  return null;
}

export function scanCommit(rules, sha, author, committer, message) {
  const out = [];
  for (const who of [author, committer]) if (!PUBLIC_IDENTITIES.includes(who))
    out.push({ rule: 'identity', path: '<commit>', line: 0, sample: `${sha.slice(0, 7)} ${mask(who)}` });
  const text = `${author}\n${committer}\n${message}`;
  for (const r of rules) {
    if (r.kind !== 'text') continue;
    const m = text.match(r.re);
    if (m && !excepted(r.id, '<commit>', m[0])) out.push({ rule: r.id, path: '<commit>', line: 0, sample: `${sha.slice(0, 7)} ${mask(m[0])}` });
  }
  return out;
}

function mask(s) {
  s = s.replace(/\s+/g, ' ');
  return s.length <= 8 ? s.replace(/./g, (c, i) => (i < 2 ? c : '•')) : `${s.slice(0, 6)}…(${s.length})`;
}

// ---- Git access --------------------------------------------------------------------------------------------
function git(cwd, args, input) {
  return execFileSync('git', args, { cwd, input, maxBuffer: 1 << 30 });
}

function readBlobs(cwd, shas) {
  // git cat-file --batch: "<sha> <type> <size>\n<content>\n"
  if (!shas.length) return new Map();
  const out = git(cwd, ['cat-file', '--batch'], shas.join('\n') + '\n');
  const map = new Map();
  let p = 0;
  while (p < out.length) {
    const nl = out.indexOf(10, p);
    const [sha, type, size] = out.subarray(p, nl).toString().split(' ');
    if (type === 'missing') { p = nl + 1; continue; }
    const n = Number(size);
    map.set(sha, out.subarray(nl + 1, nl + 1 + n));
    p = nl + 1 + n + 1;
  }
  return map;
}

function treeEntries(cwd, rev) {
  const raw = git(cwd, ['ls-tree', '-r', '-z', '--full-tree', rev]).toString('utf8');
  return raw.split('\0').filter(Boolean).map(e => {
    const [meta, path] = e.split('\t');
    const [mode, type, sha] = meta.split(' ');
    return { mode, type, sha, path };
  }).filter(e => e.type === 'blob');
}

function commitsInfo(cwd, revArgs) {
  if (!revArgs.length) return [];
  const raw = git(cwd, ['log', '--format=%H%x1f%an <%ae>%x1f%cn <%ce>%x1f%B%x1e', ...revArgs, '--']).toString('utf8');
  return raw.split('\x1e').map(s => s.replace(/^\n/, '')).filter(Boolean).map(s => {
    const [sha, author, committer, message] = s.split('\x1f');
    return { sha, author, committer, message };
  });
}

function blobsIntroduced(cwd, revArgs) {
  // Every blob (with its path) added or modified by the given commits, merges included.
  const raw = git(cwd, ['log', '--format=', '--raw', '-z', '--no-renames', '-m', '--no-abbrev', ...revArgs, '--']).toString('utf8');
  const parts = raw.split('\0');
  const seen = new Map();
  for (let i = 0; i < parts.length; i++) {
    const meta = parts[i].replace(/^\n+/, '');
    if (!meta.startsWith(':')) continue;
    const path = parts[++i];
    const [, , , dst, status] = meta.slice(1).split(' ');
    if (status !== 'D' && !ZERO.test(dst)) seen.set(`${dst}\t${path}`, { sha: dst, path });
  }
  return [...seen.values()];
}

function scanEntries(cwd, rules, entries) {
  const blobs = readBlobs(cwd, [...new Set(entries.map(e => e.sha))]);
  return entries.flatMap(e => scanBlob(rules, e.path, blobs.get(e.sha) ?? Buffer.alloc(0)));
}

export function scanTree(cwd, rules, { workingCopy = true } = {}) {
  const findings = scanEntries(cwd, rules, treeEntries(cwd, 'HEAD'));
  if (workingCopy) {
    // Tracked files as they are on disk now, plus new files Git would let you add (not ignored): catches an edit
    // or a new file before it is committed.
    const files = git(cwd, ['ls-files', '-z', '--cached', '--others', '--exclude-standard']).toString('utf8').split('\0').filter(Boolean);
    for (const f of files) {
      const p = join(cwd, f);
      if (existsSync(p)) findings.push(...scanBlob(rules, f, readFileSync(p)));
    }
  }
  return dedupe(findings);
}

/**
 * Annotated tags: their tagger and message are published too, and `git log` never shows them. Follows nested tags
 * down to the object they point to; returns the findings and that object (a commit, or a blob/tree to scan).
 */
function scanTagChain(cwd, rules, sha) {
  const findings = [];
  const objectType = s => git(cwd, ['cat-file', '-t', s]).toString().trim();
  let type = objectType(sha);
  for (let depth = 0; type === 'tag' && depth < 16; depth++) {
    const raw = git(cwd, ['cat-file', 'tag', sha]).toString('utf8');
    const split = raw.indexOf('\n\n');
    const header = split >= 0 ? raw.slice(0, split) : raw, message = split >= 0 ? raw.slice(split + 2) : '';
    const target = /^object ([0-9a-f]+)$/m.exec(header)?.[1];
    const tagger = /^tagger (.+?>) \d+ [+-]\d{4}$/m.exec(header)?.[1] ?? '<no tagger>';
    const name = /^tag (.+)$/m.exec(header)?.[1] ?? '';
    findings.push(...scanCommit(rules, sha, tagger, tagger, `${name}\n${message}`).map(f => ({ ...f, path: '<tag>' })));
    if (!target) break;
    sha = target; type = objectType(sha);
  }
  if (type === 'blob') findings.push(...scanEntries(cwd, rules, [{ sha, path: '<tagged blob>' }]));
  if (type === 'tree') findings.push(...scanEntries(cwd, rules, treeEntries(cwd, sha)));
  return { findings, target: sha, type };
}

export function scanHistory(cwd, rules) {
  const rev = ['--all'];
  const tags = git(cwd, ['for-each-ref', '--format=%(objectname) %(objecttype)', 'refs/tags']).toString('utf8')
    .split('\n').filter(l => l.endsWith(' tag')).map(l => l.split(' ')[0]);
  return dedupe([
    ...scanEntries(cwd, rules, blobsIntroduced(cwd, rev)),
    ...commitsInfo(cwd, rev).flatMap(c => scanCommit(rules, c.sha, c.author, c.committer, c.message)),
    ...tags.flatMap(t => scanTagChain(cwd, rules, t).findings),
  ]);
}

export function scanPush(cwd, rules, refLines, remote) {
  const findings = [];
  for (const line of refLines) {
    const [localRef, localSha, , remoteSha] = line.trim().split(/\s+/);
    if (!localSha || ZERO.test(localSha)) continue; // deleting a ref: nothing new
    const tag = scanTagChain(cwd, rules, localSha);
    findings.push(...tag.findings);
    if (tag.type !== 'commit') continue; // a tag of a blob or tree: already scanned
    const exclude = remoteSha && !ZERO.test(remoteSha) && objectExists(cwd, remoteSha)
      ? [`^${remoteSha}`] : (remote ? [`--not`, `--remotes=${remote}`] : []);
    const rev = [localSha, ...exclude];
    findings.push(...scanEntries(cwd, rules, blobsIntroduced(cwd, rev)));
    findings.push(...commitsInfo(cwd, rev).flatMap(c => scanCommit(rules, c.sha, c.author, c.committer, c.message)));
    findings.push(...scanEntries(cwd, rules, treeEntries(cwd, localSha))); // full tree being published
    void localRef;
  }
  return dedupe(findings);
}

function objectExists(cwd, sha) {
  return spawnSync('git', ['cat-file', '-e', `${sha}^{commit}`], { cwd }).status === 0;
}

function dedupe(list) {
  const seen = new Set();
  return list.filter(f => { const k = `${f.rule}|${f.path}|${f.line}|${f.sample}`; return !seen.has(k) && seen.add(k); });
}

function report(findings, label) {
  if (!findings.length) { console.log(`check-before-push: ${label}: clean`); return 0; }
  console.error(`check-before-push: ${label}: ${findings.length} finding(s). The push is blocked.`);
  for (const f of findings) console.error(`  [${f.rule}] ${f.path}${f.line ? `:${f.line}` : ''}  ${f.sample}`);
  console.error('Remove them (rewriting only unpushed commits), or add a justified entry to EXCEPTIONS.');
  return 1;
}

function installHook(cwd, patterns) {
  const hooksDir = git(cwd, ['rev-parse', '--git-path', 'hooks']).toString().trim();
  const target = resolve(cwd, hooksDir, 'pre-push');
  const extra = patterns ? ` --patterns "${patterns.replace(/\\/g, '/')}"` : '';
  writeFileSync(target, `#!/bin/sh\n# Installed by scripts/check-before-push.mjs --install-hook (not versioned).\nexec node "$(git rev-parse --show-toplevel)/scripts/check-before-push.mjs" --pre-push "$1" "$2"${extra}\n`);
  try { chmodSync(target, 0o755); } catch { /* Windows */ }
  console.log(`pre-push hook installed: ${target}`);
}

// ---- CLI ---------------------------------------------------------------------------------------------------
async function main(argv) {
  const cwd = git(process.cwd(), ['rev-parse', '--show-toplevel']).toString().trim();
  const pIdx = argv.indexOf('--patterns');
  const patternsFile = pIdx >= 0 ? argv[pIdx + 1] : process.env.GN_PRIVATE_PATTERNS_FILE;
  if (argv.includes('--install-hook')) { installHook(cwd, pIdx >= 0 ? argv[pIdx + 1] : undefined); return 0; }
  const extra = loadExtraPatterns(patternsFile);
  if (!extra.length) console.error('check-before-push: note: no private patterns loaded (--patterns); only generic rules apply.');
  const rules = buildRules(process.env, extra);
  if (argv.includes('--history')) return report(scanHistory(cwd, rules), 'history (all refs)');
  const ppIdx = argv.indexOf('--pre-push');
  if (ppIdx >= 0) {
    const remote = argv[ppIdx + 1];
    const stdin = readFileSync(0, 'utf8');
    return report(scanPush(cwd, rules, stdin.split(/\r?\n/).filter(Boolean), remote), `push to ${remote ?? 'remote'}`);
  }
  return report(scanTree(cwd, rules), 'tree (HEAD + working copy)');
}

if (resolve(process.argv[1] ?? '') === resolve(fileURLToPath(import.meta.url))) {
  main(process.argv.slice(2)).then(code => process.exit(code), e => { console.error(`check-before-push: ${e.message}`); process.exit(2); });
}
void dirname;
