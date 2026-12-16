// Notices that must travel with every plugin package (19D.0.1). The texts in apps/even-hub/licenses are verbatim copies:
//   even_hub_sdk-0.0.16.txt  LICENSE of the npm package @evenrealities/even_hub_sdk 0.0.16
//   vite-7.3.8.txt           LICENSE of github.com/vitejs/vite at tag v7.3.8
//   es-module-shims.txt      LICENSE of github.com/guybedford/es-module-shims. Vite's modulePreloadPolyfill.ts (v7.3.8) says it
//                            is adapted from that project and reproduces the same notice without its last line
import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import { createRequire } from 'node:module';
import { fileURLToPath } from 'node:url';
import { resolve } from 'node:path';

const app = resolve(fileURLToPath(new URL('../', import.meta.url)), 'apps/even-hub');
const require = createRequire(resolve(app, 'package.json'));
export const NOTICES_FILE = 'THIRD-PARTY-NOTICES.txt';
const lf = (text) => text.replaceAll('\r\n', '\n').trim();
const text = async (path) => lf(await readFile(path, 'utf8'));

/** Every module in the bundle that is not this project's own source, and the component whose notice covers it. */
export const bundledThirdParty = [
  { id: '\0vite/modulepreload-polyfill.js', component: 'Vite module preload polyfill' },
  { id: 'node_modules/@evenrealities/even_hub_sdk/dist/index.js', component: '@evenrealities/even_hub_sdk' },
];

async function installed(name) {
  // Read from disk: neither package exports its package.json.
  for (const base of require.resolve.paths(name)) {
    try { return { folder: resolve(base, name), version: JSON.parse(await readFile(resolve(base, name, 'package.json'), 'utf8')).version }; }
    catch (error) { if (error.code !== 'ENOENT') throw error; }
  }
  throw new Error(`Package not installed: ${name}`);
}

/** Fails if the installed versions are not the ones whose licences were reviewed. */
export async function thirdPartyNotices() {
  const sdk = await installed('@evenrealities/even_hub_sdk'), vite = await installed('vite');
  assert.equal(sdk.version, '0.0.16', 'Review the Even Hub SDK licence before changing its version');
  assert.equal(vite.version, '7.3.8', 'Review the Vite licence and polyfill before changing its version');
  const sdkLicence = await text(resolve(app, 'licenses/even_hub_sdk-0.0.16.txt'));
  assert.equal(sdkLicence, await text(resolve(sdk.folder, 'LICENSE')), 'The stored SDK licence differs from the installed package');
  const sections = [
    ['@evenrealities/even_hub_sdk 0.0.16', 'Distributed by Even Realities through npm in obfuscated form. Licence text as distributed:', sdkLicence],
    ['Vite 7.3.8', 'Its module preload polyfill is part of the script of this package.', await text(resolve(app, 'licenses/vite-7.3.8.txt'))],
    ['es-module-shims', 'The module preload polyfill of Vite is adapted from https://github.com/guybedford/es-module-shims', await text(resolve(app, 'licenses/es-module-shims.txt'))],
  ];
  return ['THIRD-PARTY NOTICES', 'This package includes the following third-party software.',
    ...sections.map(([name, note, licence]) => `${'-'.repeat(60)}\n${name}\n${note}\n\n${licence}`)].join('\n\n') + '\n';
}

export const escapeHtml = (value) => value.replaceAll('&', '&amp;').replaceAll('<', '&lt;').replaceAll('>', '&gt;');
export const noticesSection = (notices) =>
  `<details id="third-party-notices"><summary data-i18n="page.licenses">Licencias de terceros</summary><pre style="white-space: pre-wrap">${escapeHtml(notices)}</pre></details>\n</main>`;
