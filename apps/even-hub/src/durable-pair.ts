// SPDX-License-Identifier: GPL-3.0-only
export const DURABLE_API = 'http://127.0.0.1:4179/daily/v1';
function keys(namespace: string) {
  return { pair: `${namespace}.durable-pair.v1`, preferences: `${namespace}.durable-preferences.v1` };
}
/**
 * Explicit namespace (the package id, D20): it also protects stable keys if a host shares its native string store.
 * Until 0.1.20 the plugin was `com.evenintelligence.official.hub`; Even Hub keeps each app's storage apart, so 1.0.0
 * starts without a saved pairing and nothing is migrated.
 */
const storageKeys = keys('com.glancenative.hub');
export const PAIR_STORAGE_KEY = storageKeys.pair;
export const PREFERENCES_STORAGE_KEY = storageKeys.preferences;
const hex = (value: ArrayBuffer | Uint8Array) => Array.from(value instanceof Uint8Array ? value : new Uint8Array(value), n => n.toString(16).padStart(2, '0')).join('');
const bytes = (value: string) => Uint8Array.from(value.match(/../g) ?? [], n => parseInt(n, 16));
const text = (value: string) => new TextEncoder().encode(value);
export const randomNonce = () => hex(crypto.getRandomValues(new Uint8Array(16)));
export const digest = async (value: string) => hex(await crypto.subtle.digest('SHA-256', text(value)));
export const durableMessage = {
  hello: (id: string, client: string, origin: string) => `EI-D1\nHELLO\n${id}\n${client}\n${origin}`,
  welcome: (id: string, client: string, origin: string, epoch: string, nonce: string) => `EI-D1\nWELCOME\n${id}\n${client}\n${origin}\n${epoch}\n${nonce}`,
  fetch: (id: string, client: string, origin: string, epoch: string, nonce: string, ack: number) => `EI-D1\nFETCH\n${id}\n${client}\n${origin}\n${epoch}\n${nonce}\n${ack}`,
  snapshot: async (id: string, client: string, origin: string, epoch: string, nonce: string, body: string) => `EI-D1\nSNAPSHOT\n${id}\n${client}\n${origin}\n${epoch}\n${nonce}\n${await digest(body)}`,
};

/** Retained in native SDK storage by explicit user action, never browser localStorage or HTTP. */
export class DurablePair {
  private constructor(readonly id: string, private readonly request: CryptoKey, private readonly response: CryptoKey) {}
  static async parse(code: string): Promise<DurablePair> {
    if (!/^(EI1|EIO)\.[a-f0-9]{32}\.[a-f0-9]{64}\.[a-f0-9]{64}$/.test(code)) throw new Error('pairing-code');
    // Only the Official pairing family (EIO) is accepted. An EI1 code is recognised so the page can say that it
    // belongs to another environment instead of calling it malformed.
    if (!code.startsWith('EIO.')) throw new Error('pairing-environment');
    const [, id, request, response] = code.split('.');
    const keyBytes = bytes(request + response);
    // Domain separator of the EIO family: a protocol constant shared with the Android app, not an identifier.
    const material = Uint8Array.from([...text('com.even.intelligence\n'), ...keyBytes]);
    if (request === response || hex(await crypto.subtle.digest('SHA-256', material)).slice(0, 32) !== id) throw new Error('pairing-code');
    const key = (raw: string) => crypto.subtle.importKey('raw', bytes(raw), { name: 'HMAC', hash: 'SHA-256' }, false, ['sign', 'verify']);
    return new DurablePair(id, await key(request), await key(response));
  }
  async requestProof(value: string): Promise<string> { return hex(await crypto.subtle.sign('HMAC', this.request, text(value))); }
  async verify(value: string, proof: string): Promise<boolean> {
    return /^[a-f0-9]{64}$/.test(proof) && crypto.subtle.verify('HMAC', this.response, bytes(proof), text(value));
  }
  toJSON(): string { return 'DurablePair(credentials withheld)'; }
  toString(): string { return 'DurablePair(credentials withheld)'; }
}

export interface NativePairStore { getLocalStorage(key: string): Promise<string>; setLocalStorage(key: string, value: string): Promise<boolean> }
export async function savePair(store: NativePairStore, code: string): Promise<DurablePair> {
  const pair = await DurablePair.parse(code);
  if (!await store.setLocalStorage(PAIR_STORAGE_KEY, code)) throw new Error('pairing-save');
  return pair;
}
export async function loadPair(store: NativePairStore): Promise<DurablePair | undefined> {
  const code = await store.getLocalStorage(PAIR_STORAGE_KEY);
  return code ? DurablePair.parse(code) : undefined;
}
export async function forgetPair(store: NativePairStore): Promise<void> {
  if (!await store.setLocalStorage(PAIR_STORAGE_KEY, '')) throw new Error('pairing-forget');
}
