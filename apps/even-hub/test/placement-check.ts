// Helper for the JVM test HudPlacementTest (not collected by `npm test`: no `.test.ts` suffix). Synthetic data only.
//   placement <file>: the Kotlin results for every case of fixtures/placement-cases.json must equal the plugin model.
//   design <file>:    designs built by Android (HudDesignStore.wireDesigns) parsed by the production plugin parser.
import { readFileSync } from 'node:fs';
import { isDeepStrictEqual } from 'node:util';
import { parseHudDesign } from '../src/hud-design';

const [mode, file] = process.argv.slice(2);
const rows = JSON.parse(readFileSync(file, 'utf8')) as Record<string, unknown>[];
if (!Array.isArray(rows) || rows.length === 0) throw new Error('no rows');
if (mode === 'placement') {
  const cases = JSON.parse(readFileSync(new URL('./fixtures/placement-cases.json', import.meta.url), 'utf8')) as Record<string, unknown>[];
  if (rows.length !== cases.length) throw new Error(`expected ${cases.length} cases, got ${rows.length}`);
  rows.forEach((row, index) => {
    const expected = cases[index];
    for (const key of ['name', 'placed', 'issues', 'valid'])
      if (!isDeepStrictEqual(row[key], expected[key])) throw new Error(`${String(expected.name)}: ${key} differs: ${JSON.stringify(row[key])} vs ${JSON.stringify(expected[key])}`);
    console.log(`PASS: placement ${String(expected.name)}`);
  });
} else if (mode === 'design') {
  for (const row of rows) {
    const design = parseHudDesign(JSON.parse(String(row.design)), Number(row.protocol) >= 11, row.protocol === 12);
    const layouts = design ? Object.entries(design.layouts).map(([category, layout]) => `${category}:${layout!.length}`).join(',') : 'none';
    console.log(`${design ? "PASS" : "REJECT"}: design ${String(row.name)} ${layouts}${design?.master ? " master:" + design.master.length : ""}`);
  }
} else throw new Error('mode');
