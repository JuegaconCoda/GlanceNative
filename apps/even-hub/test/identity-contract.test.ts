import test from 'node:test';
import assert from 'node:assert/strict';
import { createHash } from 'node:crypto';
import { authVector } from './support/fixtures';

/**
 * Identity contract of the plugin. Every literal below is an immutable external contract: changing one breaks existing
 * pairings or saved state. Synthetic vector only (apps/even-hub/test/fixtures/durable-auth-v1.tsv).
 */
const v = authVector();
const OTHER_ID = 'f818afd37a6dc3bc92fb447310112770';        // sha256(request || response)[0..32]: the EI1 family
const OFFICIAL_ID = '9357658d2da49391dc95126ee77bcf48';     // sha256("com.even.intelligence\n" || request || response)[0..32]

/** Loads durable-pair.ts as the Official build sees it: the flag is a build-time define. */
async function load() {
  const globals = globalThis as Record<string, unknown>;
  const previous = globals.__EI_OFFICIAL_HUB__;
  globals.__EI_OFFICIAL_HUB__ = true;
  const variant = 'official';
  try { return await import(`../src/durable-pair.ts?variant=${variant}`) as typeof import('../src/durable-pair'); }
  finally { if (previous === undefined) delete globals.__EI_OFFICIAL_HUB__; else globals.__EI_OFFICIAL_HUB__ = previous; }
}
const otherCode = `EI1.${OTHER_ID}.${v.request}.${v.response}`;
const officialCode = `EIO.${OFFICIAL_ID}.${v.request}.${v.response}`;

test('the pairing ids of the synthetic vector are the documented ones for both code families', () => {
  const keys = Buffer.from(v.request + v.response, 'hex');
  assert.equal(createHash('sha256').update(keys).digest('hex').slice(0, 32), OTHER_ID);
  assert.equal(v.id, OTHER_ID);
  assert.equal(createHash('sha256').update(Buffer.concat([Buffer.from('com.even.intelligence\n', 'ascii'), keys])).digest('hex').slice(0, 32), OFFICIAL_ID);
});

test('the Official build stores its pairing and preferences under the Official namespace', async () => {
  const official = await load();
  assert.equal(official.officialHub, true);
  assert.equal(official.PAIR_STORAGE_KEY, 'com.evenintelligence.official.hub.durable-pair.v1');
  assert.equal(official.PREFERENCES_STORAGE_KEY, 'com.evenintelligence.official.hub.durable-preferences.v1');
});

test('Official accepts only EIO codes with their derived id', async () => {
  const official = await load();
  assert.equal((await official.DurablePair.parse(officialCode)).id, OFFICIAL_ID);
  // The other family is refused as a different environment, before anything is stored.
  await assert.rejects(official.DurablePair.parse(otherCode), /pairing-environment/);
  // A matching prefix with the other family's derived id is an invalid code, never a silent match.
  await assert.rejects(official.DurablePair.parse(`EIO.${OTHER_ID}.${v.request}.${v.response}`), /pairing-code/);
  for (const bad of [`EI2.${OFFICIAL_ID}.${v.request}.${v.response}`, `eio.${OFFICIAL_ID}.${v.request}.${v.response}`, officialCode.toUpperCase(), `${officialCode} `, '', 'EIO'])
    await assert.rejects(official.DurablePair.parse(bad), /pairing-code/);
});

test('saving a pairing writes only the Official pair key and refuses the other family without touching storage', async () => {
  const official = await load();
  const writes: [string, string][] = [];
  const store = { async getLocalStorage() { return ''; }, async setLocalStorage(key: string, value: string) { writes.push([key, value]); return true; } };
  await official.savePair(store, officialCode);
  assert.deepEqual(writes.map(([key]) => key), ['com.evenintelligence.official.hub.durable-pair.v1']);
  writes.length = 0;
  await assert.rejects(official.savePair(store, otherCode), /pairing-environment/);
  assert.deepEqual(writes, []);
});
