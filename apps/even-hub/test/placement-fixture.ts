// Regenerates test/fixtures/placement-cases.json from the plugin model (19B.1A). Run with:
//   npx tsx apps/even-hub/test/placement-fixture.ts
// The Android JVM test HudPlacementTest reads the same file, so both sides must agree on every rectangle and verdict.
import { writeFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { placeHud, placementIssues, validPlacement, type HudLayoutV2 } from '../src/hud-placement';

const body = [84, 96, 464, 118, 26, 68, 48, 1, 4];
const cases: { name: string; layout: number[]; captioned: boolean; pinned: boolean }[] = [
  { name: 'defaults', layout: [...body, 22, 8, 434, 8, 430, 237], captioned: true, pinned: false },
  { name: 'defaults pinned', layout: [...body, 22, 8, 434, 8, 430, 237], captioned: true, pinned: true },
  { name: 'clock left, title right', layout: [...body, 160, 8, 10, 8, 430, 237], captioned: true, pinned: false },
  { name: 'battery group in the top bar', layout: [84, 96, 464, 118, 26, 68, 48, 1, 4, 22, 8, 434, 8, 300, 14], captioned: true, pinned: true },
  { name: 'text block high, generic', layout: [84, 50, 464, 160, 18, 60, 36, 1, 3, 22, 8, 434, 8, 430, 237], captioned: false, pinned: false },
  { name: 'caption would leave the top', layout: [84, 20, 464, 118, 26, 68, 48, 1, 4, 300, 240, 434, 240, 430, 210], captioned: true, pinned: false },
  { name: 'title over text', layout: [...body, 60, 120, 434, 8, 430, 237], captioned: true, pinned: false },
  { name: 'clock over title', layout: [...body, 22, 8, 300, 10, 430, 237], captioned: true, pinned: false },
  { name: 'text over footer', layout: [84, 150, 464, 118, 26, 68, 48, 0, 4, 22, 8, 434, 8, 430, 30], captioned: true, pinned: false },
  { name: 'icon over text is only covered', layout: [84, 96, 464, 118, 100, 110, 36, 1, 4, 22, 8, 434, 8, 430, 237], captioned: true, pinned: false },
  { name: 'body out of the HUD', layout: [400, 96, 240, 118, 26, 68, 48, 1, 4, 22, 8, 434, 8, 430, 237], captioned: true, pinned: false },
  { name: 'title too narrow', layout: [...body, 400, 240, 434, 8, 430, 30], captioned: true, pinned: false },
  { name: 'battery too low', layout: [...body, 22, 8, 434, 8, 430, 260], captioned: true, pinned: false },
  { name: 'clock bottom right', layout: [84, 96, 464, 118, 26, 68, 48, 1, 4, 22, 8, 440, 248, 4, 248], captioned: true, pinned: false },
];
const output = cases.map(item => ({ ...item, placed: placeHud(item.layout as unknown as HudLayoutV2, item.pinned),
  issues: placementIssues(item.layout as unknown as HudLayoutV2, item.captioned), valid: validPlacement(item.layout, item.captioned) }));
writeFileSync(fileURLToPath(new URL('./fixtures/placement-cases.json', import.meta.url)), JSON.stringify(output, null, 1) + '\n');
console.log(output.map(item => `${item.valid ? 'valid  ' : 'invalid'} ${item.name}: ${item.issues.map(i => i.kind + ':' + i.elements.join('+')).join(', ')}`).join('\n'));
