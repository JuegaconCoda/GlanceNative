import test from 'node:test';
import assert from 'node:assert/strict';
import { existsSync } from 'node:fs';
import { mkdtemp, readFile, rm, writeFile } from 'node:fs/promises';
import { fileURLToPath } from 'node:url';
import { join } from 'node:path';
import { build } from 'vite';
// @ts-expect-error plain JavaScript helper shared with the packaging script
import { NOTICES_FILE, bundledThirdParty, thirdPartyNotices } from '../../../scripts/third-party-notices.mjs';
// @ts-expect-error plain JavaScript helper shared with the packaging script
import { finalizeDaily, inspectDaily } from '../../../scripts/daily-package.mjs';

const app = fileURLToPath(new URL('../', import.meta.url));
const modes = ['hub-official'];

test('the notices carry the original copyright lines and the MIT permission text', async () => {
  const text: string = await thirdPartyNotices();
  for (const line of ['Copyright (c) 2025 Yangshun Tay', 'Copyright (c) 2019-present, VoidZero Inc. and Vite contributors', 'Copyright (C) 2018-2021 Guy Bedford'])
    assert.ok(text.includes(line), line);
  assert.equal(text.match(/The above copyright notice and this permission notice shall be included/g)?.length, 3);
  assert.equal(text.match(/THE SOFTWARE IS PROVIDED "AS IS"/g)?.length, 3);
});

for (const mode of modes) test(`${mode}: every third-party module of the bundle is covered, and a package without notices is refused`, async () => {
  const official = mode === 'hub-official', folder = await mkdtemp(join(app, 'dist-notices-'));
  const found = new Set<string>();
  try {
    await build({ root: app, configFile: join(app, 'vite.config.ts'), mode, logLevel: 'silent', build: { outDir: folder, emptyOutDir: true }, plugins: [{
      name: 'collect', generateBundle(_, bundle) {
        for (const chunk of Object.values(bundle)) if (chunk.type === 'chunk') for (const [id, module] of Object.entries(chunk.modules))
          if (module.renderedLength) {
            const path = id.replaceAll('\\', '/');
            if (path.startsWith('\0') || path.includes('/node_modules/')) found.add(path.replace(/^.*\/node_modules\//, 'node_modules/'));
          }
      } }] });
    assert.deepEqual([...found].sort(), bundledThirdParty.map((m: { id: string }) => m.id).sort());
    await finalizeDaily(folder, official); await inspectDaily(folder, official);
    const page = await readFile(join(folder, 'index.html'), 'utf8');
    assert.ok(page.includes('id="third-party-notices"') && !page.includes('\r'));

    const notices = join(folder, NOTICES_FILE), original = await readFile(notices);
    await rm(notices); await assert.rejects(() => inspectDaily(folder, official), 'missing file');
    await writeFile(notices, original.toString().replace('Guy Bedford', '')); await assert.rejects(() => inspectDaily(folder, official), 'altered file');
    await writeFile(notices, original); await inspectDaily(folder, official);
    const stripped = page.replace(/<details id="third-party-notices">[\s\S]*?<\/details>/, '');
    for (const name of ['index.html', 'daily.html']) await writeFile(join(folder, name), stripped);
    await assert.rejects(() => inspectDaily(folder, official), 'notices missing from the page');
  } finally { await rm(folder, { recursive: true, force: true }); }
});
