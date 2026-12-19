import test from 'node:test';
import assert from 'node:assert/strict';
import { DurablePair, durableMessage, savePair, loadPair, forgetPair, PAIR_STORAGE_KEY } from '../src/durable-pair';
import { officialAuthVector } from './support/fixtures';

// 19E.4: the plugin accepts only Official (EIO) codes. The Kotlin MAC vectors name the EI1 id in their messages; the
// keys are the same, so the proofs below are computed over those messages.
const v = officialAuthVector();
const code = v.code;
test('WebCrypto matches Kotlin HMAC vector and authenticates server responses without sending keys', async () => {
  const p = await DurablePair.parse(code);
  assert.equal(p.id, v.id);
  assert.equal(await p.requestProof(durableMessage.hello(v.otherId, v.client, v.origin)), v.helloMac);
  assert.equal(await p.requestProof(durableMessage.fetch(v.otherId, v.client, v.origin, v.epoch, v.nonce, 7)), v.fetchMac);
  assert.equal(await p.verify(durableMessage.welcome(v.otherId, v.client, v.origin, v.epoch, v.nonce), v.welcomeMac), true);
  assert.equal(await p.verify(await durableMessage.snapshot(v.otherId, v.client, v.origin, v.epoch, v.nonce, v.body), v.snapshotMac), true);
  assert.equal(await p.verify(await durableMessage.snapshot(v.otherId, v.client, v.origin, v.epoch, v.nonce, 'changed'), v.snapshotMac), false);
  assert.equal(await p.verify(durableMessage.welcome(v.otherId, v.client, 'https://other.invalid', v.epoch, v.nonce), v.welcomeMac), false);
  assert.ok(!JSON.stringify(p).includes(v.request));
  assert.ok(!String(p).includes(v.response));
});
test('only native SDK storage saves the explicit code; restart loads it and forget clears it', async () => {
  const values = new Map<string, string>();
  const store = { async getLocalStorage(k: string) { return values.get(k) ?? ''; }, async setLocalStorage(k: string, value: string) { values.set(k, value); return true; } };
  assert.equal(await loadPair(store), undefined);
  await savePair(store, code);
  assert.equal(values.get(PAIR_STORAGE_KEY), code);
  assert.equal((await loadPair(store))?.id, v.id);
  await forgetPair(store); assert.equal(await loadPair(store), undefined);
});
test('corrupted or unsupported pairing and failed native writes never succeed', async () => {
  for (const bad of ['', code + ' ', code.replace(v.id, '0'.repeat(32)), `EIO.${v.id}.${v.request}.${v.request}`, code.replace('EIO', 'EI2'), `EI1.${v.otherId}.${v.request}.${v.response}`]) await assert.rejects(DurablePair.parse(bad));
  await assert.rejects(savePair({ async getLocalStorage() { return ''; }, async setLocalStorage() { return false; } }, code));
  await assert.rejects(forgetPair({ async getLocalStorage() { return ''; }, async setLocalStorage() { return false; } }));
});
