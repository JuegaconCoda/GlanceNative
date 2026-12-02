import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { contextualView, type HudContext } from '../src/context-hud';
import { parseContentSnapshot } from '../src/content-sync-model';

// Functional limitation recorded in phase 18.5C and fixed in phase 18.6A: the REST template used to render only
// REMAINING_SECONDS and dropped the authorised text of the notification. Since 18.6A every contextual template keeps
// its own lines first and appends the authorised text that adds something (see context-fidelity.test.ts). The rule is
// "keep the most useful, relevant and authorised information", not "show every field".
const fixture = readFileSync(new URL('./fixtures/phase18-6a/rest-with-details.json', import.meta.url), 'utf8');
const [card] = parseContentSnapshot(fixture).cards;
const rest: HudContext = { id: card.id, version: card.version, template: 'REST', state: 'REST_ACTIVE',
  fields: { REMAINING_SECONDS: '42' }, clockTtlMs: 4000 };
const details = ['Press banca', 'Serie 3/4', '20 kg', 'Baja la barra controlada'];

test('the authorised rest details reach the plugin inside the card (contract that must keep holding)', () => {
  assert.equal(card.level, 4);
  const text = Object.values(card.fields).filter(field => field?.access === 'ACCESSIBLE').flatMap(field => field!.values).join('\n');
  for (const detail of details) assert.ok(text.includes(detail), detail);
});

test('18.6A: the rest HUD keeps the next exercise and instruction next to the countdown', () => {
  for (const expanded of [false, true]) {
    const lines = contextualView(card, rest, expanded, true)?.lines ?? [];
    assert.equal(lines[0], 'Restan 0:42', 'the countdown stays first');
    const text = lines.join('\n');
    for (const detail of ['Press banca', 'serie 3 de 4', '20 kg', 'Baja la barra controlada']) assert.ok(text.includes(detail), detail);
    assert.equal(lines.filter(line => line.includes('0:42')).length, 1, 'the countdown is not repeated');
  }
});
