import test from 'node:test';
import assert from 'node:assert/strict';
import { createContext, runInContext } from 'node:vm';
import { createHash, createHmac, webcrypto } from 'node:crypto';
import { setTimeout as wait } from 'node:timers/promises';
import { fileURLToPath } from 'node:url';
import { build } from 'vite';
import { PAIR_STORAGE_KEY, PREFERENCES_STORAGE_KEY, durableMessage } from '../src/durable-pair';
import type { DailyPresentation } from '../src/durable-client';
import { BATTERY_STALE_MS, HudBatteries, batterySignature } from '../src/hud-battery';
import { authVector, contentFixture, contextFixture } from './support/fixtures';

// The production entry is bundled unchanged. Only the official host API and DOM are simulated.
// No browser rendering, actual Even App storage, phone, account or real network is claimed.
const sdk = `
export const waitForEvenAppBridge=async()=>globalThis.__dailyHost;
export class CreateStartUpPageContainer { constructor(v){Object.assign(this,v);} }
export class RebuildPageContainer { constructor(v){Object.assign(this,v);} }
export class TextContainerProperty { constructor(v){Object.assign(this,v);} }
export class TextContainerUpgrade { constructor(v){Object.assign(this,v);} }
export class ImageContainerProperty { constructor(v){Object.assign(this,v);} }
export class ImageRawDataUpdate { constructor(v){Object.assign(this,v);} }
export const ImageRawDataUpdateResult={success:'success'};
export const OsEventTypeList={CLICK_EVENT:0,SCROLL_TOP_EVENT:1,SCROLL_BOTTOM_EVENT:2,DOUBLE_CLICK_EVENT:3,FOREGROUND_ENTER_EVENT:4,FOREGROUND_EXIT_EVENT:5,SYSTEM_EXIT_EVENT:7,ABNORMAL_EXIT_EVENT:6};
export const DeviceModel={G2:'g2',Ring1:'ring1'};
export const DeviceConnectType={Connecting:'connecting',Connected:'connected',Disconnected:'disconnected',ConnectionFailed:'connectionFailed'};
`;
async function bundle() {
  const built = await build({ configFile: false, logLevel: 'silent',
    plugins: [{ name: 'daily-test-host', enforce: 'pre',
      resolveId(id) { if (id === '@evenrealities/even_hub_sdk') return '\0daily-test-host'; },
      load(id) { if (id === '\0daily-test-host') return sdk; },
    }], build: { write: false, minify: false, lib: { entry: fileURLToPath(new URL('../src/daily.ts', import.meta.url)), name: 'DailyEntry', formats: ['iife'] } } });
  const outputs = Array.isArray(built) ? built[0].output : 'output' in built ? built.output : [];
  const chunk = outputs.find(row => row.type === 'chunk');
  assert.ok(chunk?.type === 'chunk', 'Daily entry bundle missing');
  return chunk.code;
}
// 19E.4: the plugin has a single (Official) build, so every page runs the same bundle with an EIO pairing code.
const source = await bundle();
const v = authVector();
const officialPeer = createHash('sha256').update('com.even.intelligence\n').update(Buffer.from(v.request + v.response, 'hex')).digest('hex').slice(0, 32);
const officialCode = `EIO.${officialPeer}.${v.request}.${v.response}`;
const code = officialCode;
// A code of the other (EI1) pairing family, which the plugin refuses as another environment.
const otherCode = `EI1.${v.id}.${v.request}.${v.response}`;
const sign = (key: string, message: string) => createHmac('sha256', Buffer.from(key, 'hex')).update(message).digest('hex');
const flush = async () => { await wait(2); };
async function until(check: () => boolean, label: string): Promise<void> {
  const end = Date.now() + 2000;
  while (!check() && Date.now() < end) await flush();
  assert.ok(check(), label);
}
class Element extends EventTarget {
  disabled = true; hidden = false; value = ''; checked = false; open = false; className = '';
  readonly dataset: Record<string, string> = {};
  readonly messages: string[] = [];
  private text = '';
  get textContent() { return this.text; }
  set textContent(value: string) { this.text = value; this.messages.push(value); }
}
class Clock {
  now = 0; private serial = 0;
  private tasks = new Map<number, { at: number; run: () => void }>();
  set = (run: () => void, ms = 0) => { const id = ++this.serial; this.tasks.set(id, { at: this.now + ms, run }); return id; };
  clear = (id?: number) => { if (id) this.tasks.delete(id); };
  suspend(ms: number) { this.now += ms; }
  async advance(ms: number) {
    const end = this.now + ms;
    for (let count = 0; count < 100; count++) {
      const due = [...this.tasks].sort((a, b) => a[1].at - b[1].at)[0];
      if (!due || due[1].at > end) break;
      this.now = Math.max(this.now, due[1].at); this.tasks.delete(due[0]); due[1].run(); await flush();
    }
    this.now = end; await flush();
  }
}
// 19E.3 (P2): #daily-density is a <fieldset> of radio buttons. `value` reads the checked choice; setting it checks that
// choice as a tap would (the caller then dispatches the change event that bubbles from the input to the group).
class DensityGroup extends Element {
  readonly choices: Element[];
  constructor(values: string[]) {
    super();
    this.choices = values.map(value => Object.assign(new Element(), { value, disabled: false }));
    Object.defineProperty(this, 'value', {
      get: () => this.choices.find(choice => choice.checked)?.value ?? '',
      set: (value: string) => { for (const choice of this.choices) choice.checked = choice.value === value; },
    });
  }
  querySelectorAll() { return this.choices; }
}
type DeviceStatus = { sn: string; connectType: string; batteryLevel?: number };
type DeviceInfo = { model: string; sn: string; status: DeviceStatus };
type HubEvent = { sysEvent: { eventType: number } };
type Region = { containerID: number; content: string; height: number; width: number; xPosition: number; yPosition: number; borderWidth?: number; isEventCapture: number };
type ImageRegion = { containerID: number; containerName: string; xPosition: number; yPosition: number; width: number; height: number };
type Options = {
  official?: boolean; origin?: string; secureContext?: boolean; noSubtle?: boolean;
  storage?: Map<string, string>; network?: boolean | (() => boolean); failedWrite?: boolean; pendingWrite?: Promise<boolean>; pendingRead?: Promise<string>;
  challengeStatus?: number;
  pendingPreferenceWrite?: Promise<boolean>; rejectPreferenceRead?: boolean;
  drawAllowed?: () => boolean | Promise<boolean>;
  imageResult?: string | ((containerID: number) => string | Promise<string>);
  content?: () => { sequence: number; cards: unknown[] };
  holdSnapshot?: () => Promise<void> | undefined;
  presentation?: () => DailyPresentation;
  design?: () => unknown;
  shutdown?: boolean | Promise<boolean>; rejectShutdown?: boolean; deviceInfo?: DeviceInfo | Promise<DeviceInfo | null>;
  wallStart?: number;
  navigatorLanguage?: string;
};
async function page(options: Options = {}) {
  const clock = new Clock(), storage = options.storage ?? new Map<string, string>();
  const origin = options.origin ?? 'https://hub.example.invalid';
  const ids = ['daily-status','daily-next','daily-preview','daily-device','daily-connect','daily-pause','daily-exit','daily-save','daily-forget','daily-code','daily-hidden','daily-form','daily-pairing','daily-settings','daily-density','daily-generic','daily-render-status','daily-performance','daily-diagnostics','daily-nav-trace','daily-nav-trace-result','daily-motion','daily-download','daily-demo','daily-demo-next','daily-demo-exit','daily-demo-badge','daily-demo-note'];
  const densityChoices = ['compact', 'expanded', 'auto'];
  const nodes = new Map(ids.map(id => [id, id === 'daily-density' ? new DensityGroup(densityChoices) : new Element()]));
  const element = (id: string) => { const node = nodes.get(id); assert.ok(node); return node; };
  element('daily-pairing').open = true;
  // 19E.3: a few marked static texts (data-i18n) and the document language, as the real page has them.
  const marked = [
    { attributes: new Map([['data-i18n', 'page.settings']]), childNodes: [{ nodeType: 3, nodeValue: 'Ajustes' }] },
    { attributes: new Map([['data-i18n', 'page.hidden']]), childNodes: [{ nodeType: 1 }, { nodeType: 3, nodeValue: ' Permitir recepción con Even App oculta o pantalla bloqueada' }] },
    { attributes: new Map([['data-i18n-aria', 'page.previewLabel'], ['aria-label', 'Vista previa G2']]), childNodes: [] },
  ].map(item => ({ ...item, getAttribute: (name: string) => item.attributes.get(name) ?? null, setAttribute: (name: string, value: string) => { item.attributes.set(name, value); } }));
  const document = Object.assign(new EventTarget(), { hidden: false, getElementById: element,
    documentElement: { lang: 'es' }, title: 'GlanceNative · conexión habitual', marked,
    querySelectorAll: (selector: string) => marked.filter(item => item.attributes.has(selector.slice(1, -1))),
    createElement: () => ({ getContext: () => ({ fillRect() {} }), toDataURL: () => 'data:image/png;base64,iVBORw0KGgo=' }),
  });
  const window = new EventTarget();
  const calls = { starts: 0, exits: 0, exitModes: [] as number[], requests: 0, snapshots: 0, snapshotBytes: 0,
    writes: 0, draws: [] as string[], layouts: [] as Region[][], upgrades: [] as { content: string; containerID?: number; textColor?: number }[],
    imageLayouts: [] as ImageRegion[][], images: [] as { containerID: number; containerName: string; imageData: Uint8Array }[],
    navigations: 0, storedReads: [] as string[], storedWrites: [] as string[], logs: [] as string[] };
  const listeners = { launch: new Set<(source: string) => void>(), hub: new Set<(event: HubEvent) => void>(), device: new Set<(status: DeviceStatus) => void>() };
  const host = {
    async createStartUpPageContainer(value: { textObject: Region[] }) { calls.starts++; calls.layouts.push(value.textObject); return 0; },
    async rebuildPageContainer(value: { textObject: Region[]; imageObject: ImageRegion[] }) { calls.layouts.push(value.textObject); calls.imageLayouts.push(value.imageObject); calls.draws.push(value.textObject.map(region => region.content).join('\n')); return options.drawAllowed?.() ?? true; },
    async updateImageRawData(value: typeof calls.images[number]) {
      const region = calls.imageLayouts.at(-1)?.find(item => item.containerID === value.containerID && item.containerName === value.containerName);
      assert.ok(region, 'SDK image must target an existing native container');
      assert.equal(value.imageData.byteLength, region.width * region.height / 2, 'SDK image must be packed Gray4');
      calls.images.push(value);
      return typeof options.imageResult === 'function' ? options.imageResult(value.containerID) : options.imageResult ?? 'success';
    },
    async textContainerUpgrade(value: { content: string; containerID?: number; textColor?: number }) {
      calls.draws.push(value.content); calls.upgrades.push(value); return options.drawAllowed?.() ?? true;
    },
    async shutDownPageContainer(mode: number) {
      calls.exits++; calls.exitModes.push(mode);
      if (options.rejectShutdown) throw new Error('synthetic shutdown rejection');
      return options.shutdown ?? true;
    },
    async getLocalStorage(key: string) {
      calls.storedReads.push(key);
      if (options.rejectPreferenceRead && key.endsWith('.durable-preferences.v1')) throw new Error('synthetic preference read failure');
      return key === PAIR_STORAGE_KEY && options.pendingRead ? options.pendingRead : storage.get(key) ?? '';
    },
    async setLocalStorage(key: string, value: string) {
      calls.writes++;
      calls.storedWrites.push(key);
      if (options.failedWrite) return false;
      if (key === PAIR_STORAGE_KEY && options.pendingWrite && !await options.pendingWrite) return false;
      if (key === PREFERENCES_STORAGE_KEY && options.pendingPreferenceWrite && !await options.pendingPreferenceWrite) return false;
      storage.set(key, value); return true;
    },
    async getDeviceInfo() { return options.deviceInfo ?? null; },
    onLaunchSource(callback: (source: string) => void) { listeners.launch.add(callback); return () => { listeners.launch.delete(callback); }; },
    onEvenHubEvent(callback: (event: HubEvent) => void) { listeners.hub.add(callback); return () => { listeners.hub.delete(callback); }; },
    onDeviceStatusChanged(callback: (status: DeviceStatus) => void) { listeners.device.add(callback); return () => { listeners.device.delete(callback); }; },
  };
  const fetcher = async (url: string, init: RequestInit) => {
    calls.requests++; assert.ok(url.startsWith('http://127.0.0.1:4179/daily/v1/'));
    if (!(typeof options.network === 'function' ? options.network() : options.network)) throw new Error('synthetic connection refused');
    const headers = new Headers(init.headers), client = headers.get('X-EI-Client')!;
    const peer = officialPeer;
    assert.equal(headers.get('X-EI-Peer'), peer);
    if (url.endsWith('/challenge')) {
      if (options.challengeStatus) return new Response(null, { status: options.challengeStatus });
      assert.equal(headers.get('X-EI-Proof'), sign(v.request, durableMessage.hello(peer, client, origin)));
      return new Response(`${v.nonce}.${v.epoch}.${sign(v.response, durableMessage.welcome(peer, client, origin, v.epoch, v.nonce))}`);
    }
    const supplied = options.presentation?.();
    const { contexts, labels, ...presentation } = supplied ?? {};
    const protocol = options.design ? 10 : labels ? 9 : contexts ? 5 : supplied?.pages ? 4 : supplied ? (Object.hasOwn(presentation, 'primary') ? 3 : 2) : 1;
    const accept = headers.get('accept');
    assert.match(accept ?? '', /^application\/json; ei-presentation=([3-9]|10|11|12|13|14)$/);
    const raw = JSON.stringify({ protocol, omitted: 0, gap: false, content: {
      build: 'EI-F8B-UNIVERSAL-01', session: v.epoch, ...(options.content?.() ?? { sequence: 0, cards: [] }),
    }, ...(supplied ? { presentation } : {}), ...(contexts || labels || options.design ? { contexts: contexts ?? [] } : {}),
      ...(labels || options.design ? { labels: labels ?? [], icons: [] } : {}), ...(options.design ? { design: options.design() } : {}) });
    calls.snapshots++;
    calls.snapshotBytes += Buffer.byteLength(raw);
    assert.equal(headers.get('X-EI-Proof'), sign(v.request, durableMessage.fetch(peer, client, origin, v.epoch, v.nonce, Number(headers.get('X-EI-Ack')))));
    await options.holdSnapshot?.();
    return new Response(raw, { headers: { 'X-EI-Instance': v.epoch, 'X-EI-Response-Mac': sign(v.response, await durableMessage.snapshot(peer, client, origin, v.epoch, v.nonce, raw)) } });
  };
  const wallStart = options.wallStart ?? new Date(2026, 10, 11, 12, 0, 5).getTime();
  class WallDate extends Date {
    constructor() { super(wallStart + clock.now); }
    static override now() { return wallStart + clock.now; }
  }
  const context = createContext({ __dailyHost: host, document, window, Date: WallDate,
    location: { hostname: new URL(origin).hostname, search: '', origin, replace() { calls.navigations++; throw new Error('navigation forbidden'); }, assign() { calls.navigations++; throw new Error('navigation forbidden'); } },
    isSecureContext: options.secureContext ?? true, crypto: options.noSubtle ? {} : webcrypto,
    fetch: fetcher, URLSearchParams, TextEncoder, TextDecoder, Headers, Response, AbortController, structuredClone, atob,
    performance: { now: () => clock.now }, setTimeout: clock.set, clearTimeout: clock.clear,
    ...(options.navigatorLanguage ? { navigator: { language: options.navigatorLanguage } } : {}),
    console: { log: (...values: unknown[]) => calls.logs.push(values.join(' ')) },
  });
  runInContext(source, context);
  const submit = () => { element('daily-form').dispatchEvent(new Event('submit', { cancelable: true })); };
  const click = (id: string) => { const node = element(id); assert.equal(node.disabled, false, `${id} must be clickable`); node.dispatchEvent(new Event('click')); };
  const close = () => { const event = new Event('pagehide'); Object.defineProperty(event,'persisted',{value:false}); window.dispatchEvent(event); };
  const hub = (type: number) => { for (const callback of [...listeners.hub]) callback({ sysEvent: { eventType: type } }); };
  const launch = (source: string) => { for (const callback of [...listeners.launch]) callback(source); };
  const device = (status: DeviceStatus) => { for (const callback of [...listeners.device]) callback(status); };
  if (!options.pendingRead) await until(() => !element('daily-save').disabled ||
    element('daily-status').textContent.includes('requiere'), 'Initial native load must finish or be blocked');
  return { clock, storage, calls, element, document, window, submit, click, close, hub, launch, device, listeners };
}

// Each variant's own detail key, derived from its pairing key as the page does.
const densityKey = (official: boolean) => official ? 'com.glancenative.hub.durable-density.v1'
  : PAIR_STORAGE_KEY.replace(/\.durable-pair\.v1$/u, '.durable-density.v1');

async function connectedPage(options: Options = {}) {
  const storage = options.storage ?? new Map([[PAIR_STORAGE_KEY, code], [PREFERENCES_STORAGE_KEY, '{"auto":true,"hidden":false}']]);
  const p = await page({ network: true, ...options, storage });
  await until(() => p.element('daily-status').textContent.startsWith('HTTP firmado OK'), 'Initial signed snapshot must finish');
  return p;
}

test('Other and Official keep a valid link and require manual connection when preferences cannot be read', async () => {
  for (const official of [true]) {
    const pairKey = official ? 'com.glancenative.hub.durable-pair.v1' : PAIR_STORAGE_KEY;
    const preferenceKey = official ? 'com.glancenative.hub.durable-preferences.v1' : PREFERENCES_STORAGE_KEY;
    const savedCode = official ? officialCode : code;
    for (const preferences of ['missing', 'invalid', 'rejected']) {
      const storage = new Map([[pairKey, savedCode]]);
      if (preferences === 'invalid') storage.set(preferenceKey, '{');
      const p = await page({ official, storage, network: true, rejectPreferenceRead: preferences === 'rejected' });
      try {
        assert.match(p.element('daily-status').textContent, /Vínculo recuperado.*pulsa Conectar/);
        assert.equal(p.element('daily-hidden').checked, false);
        assert.equal(p.calls.requests, 0);
        assert.deepEqual(p.calls.storedWrites, []);
        p.click('daily-connect');
        await until(() => p.element('daily-status').textContent.startsWith('HTTP firmado OK'), 'Existing pairing reaches signed state');
        assert.equal(storage.get(pairKey), savedCode);
        assert.deepEqual(p.calls.storedWrites, [preferenceKey]);
      } finally { p.close(); }
    }
  }
});

test('stored preferences outside the exact format are treated as unreadable; key order and up to 128 characters are accepted', async () => {
  // Characterisation (18.5B-7) of the persisted `{auto, hidden}` contract read at startup. Behaviour before any extraction.
  const valid = '{"auto":true,"hidden":false}';
  const rejected = [valid.slice(0, -1) + ',"x":1}', '{"auto":"yes","hidden":false}', '{"auto":true}', 'null', '[]',
    valid + ' '.repeat(129 - valid.length)];
  for (const official of [true]) {
    const pairKey = official ? 'com.glancenative.hub.durable-pair.v1' : PAIR_STORAGE_KEY;
    const preferenceKey = official ? 'com.glancenative.hub.durable-preferences.v1' : PREFERENCES_STORAGE_KEY;
    const savedCode = official ? officialCode : code;
    for (const stored of rejected) {
      const p = await page({ official, storage: new Map([[pairKey, savedCode], [preferenceKey, stored]]), network: true });
      try {
        assert.match(p.element('daily-status').textContent, /Vínculo recuperado.*pulsa Conectar/, stored);
        assert.equal(p.element('daily-hidden').checked, false);
        assert.equal(p.calls.requests, 0);
        assert.deepEqual(p.calls.storedWrites, []);
      } finally { p.close(); }
    }
    for (const stored of ['{"hidden":false,"auto":true}', valid + ' '.repeat(128 - valid.length)]) {
      const p = await page({ official, storage: new Map([[pairKey, savedCode], [preferenceKey, stored]]), network: true });
      try {
        await until(() => p.element('daily-status').textContent.startsWith('HTTP firmado OK'), 'Accepted preference resumes automatically');
        assert.equal(p.element('daily-hidden').checked, false);
        assert.deepEqual(p.calls.storedWrites, []);
      } finally { p.close(); }
    }
    const paused = await page({ official, storage: new Map([[pairKey, savedCode], [preferenceKey, '{"auto":false,"hidden":true}']]), network: true });
    try {
      assert.equal(paused.element('daily-status').textContent, 'Vínculo recuperado de Even App.');
      assert.equal(paused.element('daily-hidden').checked, true);
      assert.equal(paused.calls.requests, 0);
    } finally { paused.close(); }
  }
});

test('controls(): visible phone state across the session lifecycle in Other and Official (characterisation)', async () => {
  // Phase 18.5C. controls() is not refactored; this pins what each lifecycle state shows on the phone page so a
  // later extraction can be checked against it. One row per state: next-step text, then [disabled, hidden] per button.
  type Page = Awaited<ReturnType<typeof page>>;
  const ui = (p: Page) => {
    const e = (id: string) => p.element(id);
    // The simulated Element does not declare `hidden`; daily.ts assigns it at runtime on these two buttons.
    const shown = (id: string) => (e(id) as unknown as { hidden?: boolean }).hidden;
    return { next: e('daily-next').textContent, device: e('daily-device').className,
      connect: [e('daily-connect').disabled, shown('daily-connect')], pause: [e('daily-pause').disabled, shown('daily-pause')],
      exit: e('daily-exit').disabled, save: e('daily-save').disabled, forget: e('daily-forget').disabled,
      hidden: e('daily-hidden').disabled };
  };
  const sn = 'synthetic-g2';
  for (const official of [true]) {
    const unpaired = await page({ official, network: true });
    try {
      await until(() => unpaired.element('daily-next').textContent === 'Vincula este móvil para continuar.', 'Unpaired settles');
      assert.deepEqual(ui(unpaired), { next: 'Vincula este móvil para continuar.', device: '', connect: [true, true], pause: [true, true],
        exit: false, save: false, forget: true, hidden: false }, `unpaired official=${official}`);
      // 19D.2.1: only the Official plugin shows where to get the Android app (as text), on the page and on the glasses.
      await until(() => unpaired.calls.draws.some(line => line.includes('Vincula este movil')), 'Unpaired screen is drawn');
      assert.equal(unpaired.calls.draws.join(' ').includes('github.com/JuegaconCoda/GlanceNative'), official, `glasses address official=${official}`);
      if (official) assert.equal(unpaired.element('daily-download').hidden, false);
    } finally { unpaired.close(); }

    const insecure = await page({ official, noSubtle: true, secureContext: false, network: true });
    try {
      assert.equal(ui(insecure).next, 'Abre el plugin en un contexto seguro de Even App.');
      assert.equal(ui(insecure).save, true);
    } finally { insecure.close(); }

    const pairKey = official ? 'com.glancenative.hub.durable-pair.v1' : PAIR_STORAGE_KEY;
    const preferenceKey = official ? 'com.glancenative.hub.durable-preferences.v1' : PREFERENCES_STORAGE_KEY;
    const p = await connectedPage({ official, deviceInfo: { model: 'g2', sn, status: { sn, connectType: 'connected' } },
      storage: new Map([[pairKey, official ? officialCode : code], [preferenceKey, '{"auto":true,"hidden":false}']]) });
    try {
      const connected = { next: 'Sesión conectada', device: 'device-connected', connect: [true, true], pause: [false, false],
        exit: false, save: false, forget: false, hidden: false };
      assert.deepEqual(ui(p), connected, `connected official=${official}`);

      p.device({ sn, connectType: 'disconnected' });
      assert.deepEqual(ui(p), { ...connected, next: 'Conecta las G2 desde Even App.', device: '', connect: [true, false], pause: [false, true] });
      p.device({ sn, connectType: 'connecting' });
      assert.deepEqual(ui(p), { ...connected, next: 'Conectando las G2…', device: 'device-reconnecting', connect: [true, false], pause: [false, true] });
      p.device({ sn, connectType: 'connected' });
      await until(() => ui(p).next === 'Sesión conectada', 'Reconnection resumes the session');
      assert.deepEqual(ui(p), connected);

      p.hub(4);
      assert.deepEqual(ui(p), { ...connected, next: 'Cierra el menú de las gafas para continuar.', device: '', connect: [true, false], pause: [false, true] });
      p.hub(5);
      await until(() => ui(p).next === 'Sesión conectada', 'Closing the overlay resumes');

      p.document.hidden = true; p.document.dispatchEvent(new Event('visibilitychange'));
      assert.deepEqual(ui(p), { ...connected, next: 'Vuelve a esta página para reanudar.', device: '', connect: [true, false], pause: [false, true] });
      p.document.hidden = false; p.document.dispatchEvent(new Event('visibilitychange'));
      await until(() => ui(p).next === 'Sesión conectada', 'Visible page resumes');

      p.click('daily-pause');
      // Pausing also saves the preference: while that native write is pending the session controls are locked.
      assert.deepEqual(ui(p), { ...connected, next: 'Comprobando vínculo', device: '', connect: [true, false], pause: [true, true],
        save: true, forget: true, hidden: true });
      await until(() => ui(p).next !== 'Comprobando vínculo', 'Preference write settles');
      assert.deepEqual(ui(p), { ...connected, next: 'Sesión pausada o detenida. Consulta Diagnóstico si hubo un error.', device: '',
        connect: [false, false], pause: [false, true] });
    } finally { p.close(); }
  }
});

test('Both packaged environments start the SDK but neither touches the link without WebCrypto', async () => {
  for (const official of [true]) {
    const p = await page({ official, noSubtle: true, secureContext: false, network: true });
    try {
      assert.equal(p.calls.starts, 1);
      assert.match(p.element('daily-status').textContent, /requiere.*WebCrypto/);
      assert.equal(p.element('daily-code').disabled, true);
      p.element('daily-code').value = official ? officialCode : code;
      p.submit();
      assert.deepEqual([p.calls.storedReads.length, p.calls.writes, p.calls.requests], [0, 0, 0]);
    } finally { p.close(); }
  }
});

test('signed editor changes update the same live card and reject invalid geometry with a local fallback', async () => {
  const { cards: [sample] } = contextFixture();
  let sequence = 1;
  let bodyX = 100;
  let invalid = false;
  const pixels = 'a'.repeat(144);
  const p = await connectedPage({
    content: () => ({ sequence, cards: [{ ...sample, version: sequence }] }),
    presentation: () => ({ pin: sample.id, primary: sample.id, pages: [sample.id], mode: 'pinned', bubble: null,
      arrival: 0, queued: 0, phoneBattery: null, contexts: [{ id: sample.id, version: sequence, template: 'TIMER', state: 'TIMER_ACTIVE',
        fields: { REMAINING_SECONDS: String(45 - sequence) }, clockTtlMs: 6000 }] }),
    design: () => ({ v: 1, layouts: { TIMER: [invalid ? 550 : bodyX, 100, 440, 118, 20, 65, 36, 0, 3] },
      icons: { 'TIMER/timer': pixels } }),
  });
  try {
    const latestBody = () => p.calls.layouts.at(-1)?.find(region => region.containerID === 2);
    assert.equal(latestBody()?.xPosition, 100);
    assert.equal(p.calls.images.at(-1)?.imageData[0], 0xaa);
    assert.equal(p.calls.imageLayouts.at(-1)?.find(region => region.containerID === 7)?.width, 36);
    const starts = p.calls.starts, layouts = p.calls.layouts.length, images = p.calls.images.length;
    sequence = 2;
    await p.clock.advance(1000);
    await until(() => p.element('daily-status').textContent.includes('versión 2'), 'A live time revision is applied');
    assert.equal(p.calls.layouts.length, layouts);
    assert.equal(p.calls.images.length, images);
    bodyX = 110;
    await p.clock.advance(1000);
    await until(() => latestBody()?.xPosition === 110, 'Geometry updates without a new session');
    await flush();
    invalid = true;
    await p.clock.advance(1000);
    await until(() => p.element('daily-status').textContent.includes('se usa el original'), 'Invalid design retains the live channel');
    assert.notEqual(latestBody()?.xPosition, 110);
    assert.equal(p.calls.starts, starts);
  } finally { p.close(); }
});

test('measures static traffic and renders live revisions from an arbitrary app without rebuilding', async t => {
  const { cards: [sample] } = contextFixture();
  const source = 'net.synthetic.' + 'a'.repeat(180);
  const label = 'Vídeos & Viajes 東京';
  const card = { ...sample, source };
  let sequence = 1;
  const base = () => ({ pin: card.id, primary: card.id, pages: [card.id], mode: 'pinned' as const,
    bubble: null, arrival: 0, queued: 0, phoneBattery: null, labels: [{ id: card.id, version: sequence, name: label }] });
  const fixed = await connectedPage({ content: () => ({ sequence, cards: [card] }), presentation: base });
  try {
    assert.ok(fixed.element('daily-preview').textContent.includes(label));
    const drawing = fixed.calls.draws.length;
    const readTimes = [1000, 2000, 3000, 5000, 7000, 9000, 11000, 13000, 15000, 17000, 19000];
    for (const [i, at] of readTimes.entries()) {
      await fixed.clock.advance(at - fixed.clock.now);
      await until(() => fixed.calls.snapshots === i + 2, `Static signed snapshot ${i + 2}`);
      await flush();
    }
    await fixed.clock.advance(999);
    assert.equal(fixed.calls.snapshots, 12);
    assert.equal(fixed.calls.requests, 24);
    assert.equal(fixed.calls.draws.length - drawing, 0);
    const bytes = fixed.calls.snapshotBytes;
    assert.equal(bytes % 12, 0);
    t.diagnostic(`20 s static, fixed 1 Hz reference/adaptive: snapshots 20/12, requests 40/24, JSON bytes ${bytes / 12 * 20}/${bytes}, additional SDK paints 0.`);
  } finally { fixed.close(); }

  const moving = await connectedPage({ content: () => ({ sequence, cards: [{ ...card, version: sequence }] }),
    presentation: () => ({ ...base(), contexts: [{ id: card.id, version: sequence, template: 'TRANSIT', state: 'BOARDING',
      fields: { TRANSPORT_MODE: 'bus', LINE: 'B12', INSTRUCTION: `Parada de prueba ${sequence}` }, clockTtlMs: null }] }),
  });
  try {
    const layouts = moving.calls.layouts.length, images = moving.calls.images.length;
    const drawing = moving.calls.draws.length;
    for (let i = 1; i <= 6; i++) {
      if (i > 3) sequence++;
      await moving.clock.advance(1000);
      await until(() => moving.calls.snapshots === i + 1, `Live snapshot ${i + 1}`);
      await until(() => moving.element('daily-preview').textContent.includes(`Parada de prueba ${sequence}`), `Live revision ${sequence}`);
    }
    assert.equal(moving.calls.layouts.length, layouts);
    assert.equal(moving.calls.images.length, images);
    assert.equal(moving.calls.draws.length - drawing, 3);
    t.diagnostic('Transit at 1 Hz: 3 identical replies then 3 changes, 3 text updates, 0 page rebuilds and 0 icon retransmissions.');
  } finally { moving.close(); }
});

test('published 1 Hz rest updates reuse the icon and a changed navigation direction updates in place', async () => {
  const { cards: [sample] } = contextFixture();
  let sequence = 1;
  let left = true;
  const p = await connectedPage({
    content: () => ({ sequence, cards: [{ ...sample, version: sequence }] }),
    presentation: () => ({ pin: sample.id, primary: sample.id, pages: [sample.id], mode: 'pinned',
      bubble: null, arrival: 0, queued: 0, phoneBattery: null, contexts: [{
        id: sample.id, version: sequence, template: sequence < 4 ? 'REST' : 'NAVIGATION',
        state: sequence < 4 ? 'REST_ACTIVE' : 'NAVIGATING', clockTtlMs: sequence < 4 ? 6000 : null,
        fields: sequence < 4 ? { REMAINING_SECONDS: String(11 - sequence) } :
          { MANEUVER: 'turn', DIRECTION: left ? 'left' : 'right', INSTRUCTION: left ? 'A la izquierda' : 'A la derecha' },
      }] }),
  });
  assert.match(p.element('daily-preview').textContent, /Restan 0:10/);
  const layouts = p.calls.layouts.length;
  const images = p.calls.images.length;
  assert.equal(p.calls.images.filter(image => image.containerID === 7).length, 1);
  for (sequence = 2; sequence <= 3; sequence++) {
    await p.clock.advance(1000);
    await until(() => p.element('daily-status').textContent.includes(`versión ${sequence} aceptada`), 'Accepted signed clock');
  }
  assert.equal(p.calls.layouts.length, layouts);
  assert.equal(p.calls.images.length, images);
  await p.clock.advance(1000);
  await until(() => p.element('daily-status').textContent.includes('versión 4 aceptada'), 'Accepted left turn');
  const beforeRight = p.calls.layouts.length;
  left = false;
  sequence = 5;
  await p.clock.advance(1000);
  await until(() => p.element('daily-status').textContent.includes('versión 5 aceptada'), 'Accepted right turn');
  assert.equal(p.calls.layouts.length, beforeRight);
  assert.match(p.element('daily-preview').textContent, /derecha/);
  assert.equal(p.calls.images.filter(image => image.containerID === 7).length, 3);
  p.close();
});

test('Other and Official return from a standalone rest alert on a presentation-only change', async () => {
  const { cards: [sample] } = contextFixture();
  const end = { ...sample, id: 'n-002', version: 2 };
  for (const official of [true]) {
    let ended = true;
    const pairKey = official ? 'com.glancenative.hub.durable-pair.v1' : PAIR_STORAGE_KEY;
    const preferenceKey = official ? 'com.glancenative.hub.durable-preferences.v1' : PREFERENCES_STORAGE_KEY;
    const storage = new Map([[pairKey, official ? officialCode : code], [preferenceKey, '{"auto":true,"hidden":false}']]);
    const p = await connectedPage({
      official, storage,
      content: () => ({ sequence: 2, cards: [sample, end] }),
      presentation: () => {
        const card = ended ? end : sample;
        return { pin: card.id, primary: card.id, pages: [card.id], mode: 'pinned', bubble: null, arrival: 0, queued: 0,
          phoneBattery: null, contexts: [{ id: card.id, version: card.version, clockTtlMs: null,
            template: ended ? 'REST' : 'WORKOUT', state: ended ? 'REST_ENDED' : null,
            fields: ended ? {} : { EXERCISE: 'Ejercicio de prueba', SET: '2' } }] };
      },
    });
    try {
      assert.match(p.element('daily-preview').textContent, /Descanso terminado/);
      ended = false;
      await p.clock.advance(1000);
      await until(() => /Ejercicio de prueba/.test(p.element('daily-preview').textContent), 'Returned to workout');
      assert.doesNotMatch(p.element('daily-preview').textContent, /Descanso terminado/);
      assert.match(p.element('daily-status').textContent, /versión 2 aceptada/);
    } finally { p.close(); }
  }
});

test('Other and Official resume into the latest mode without repainting an in-flight older phase', async () => {
  const { cards: [sample] } = contextFixture();
  for (const official of [true]) {
    const pairKey = official ? 'com.glancenative.hub.durable-pair.v1' : PAIR_STORAGE_KEY;
    const preferenceKey = official ? 'com.glancenative.hub.durable-preferences.v1' : PREFERENCES_STORAGE_KEY;
    const storage = new Map([[pairKey, official ? officialCode : code], [preferenceKey, '{"auto":true,"hidden":true}']]);
    let sequence = 1;
    let hold: Promise<void> | undefined;
    let releaseOld!: () => void;
    const p = await connectedPage({ official, storage, holdSnapshot: () => hold,
      content: () => ({ sequence, cards: [{ ...sample, version: sequence }] }),
      presentation: () => ({ pin: sample.id, primary: sample.id, pages: [sample.id], mode: 'pinned',
        bubble: null, arrival: 0, queued: 0, phoneBattery: null, contexts: [{
          id: sample.id, version: sequence, template: sequence < 3 ? 'NAVIGATION' : sequence === 3 ? 'REST' : 'WORKOUT',
          state: sequence < 3 ? 'NAVIGATING' : sequence === 3 ? 'REST_ACTIVE' : 'EXERCISE',
          clockTtlMs: sequence === 3 ? 6000 : null,
          fields: sequence < 3 ? { MANEUVER: 'straight', DISTANCE: '10 km', INSTRUCTION: 'Recorrido de prueba ' + sequence } :
            sequence === 3 ? { REMAINING_SECONDS: '300' } : { EXERCISE: 'Ejercicio de prueba', SET: '2' },
        }] }),
    });
    try {
      const preview = () => p.element('daily-preview').textContent;
      const status = () => p.element('daily-status').textContent;
      assert.match(preview(), /10 km/);
      p.document.hidden = true;
      p.document.dispatchEvent(new Event('visibilitychange'));
      hold = new Promise(resolve => { releaseOld = resolve; });
      sequence = 2;
      await p.clock.advance(1000);
      await until(() => p.calls.snapshots === 2, 'The intermediate signed response has started');
      hold = undefined;
      sequence = 3;
      const paints = p.calls.draws.length;
      const layouts = p.calls.layouts.length;
      p.clock.suspend(30_000);
      p.document.hidden = false;
      p.document.dispatchEvent(new Event('visibilitychange'));
      await until(() => status().includes('versión 3 aceptada'), 'A new poll runs without advancing any timers');
      releaseOld();
      await flush();
      assert.match(preview(), /Restan 5:00/);
      assert.equal(p.calls.layouts.length, layouts + 1);
      assert.ok(p.calls.draws.slice(paints).every(frame => !/Recorrido|10 km/.test(frame)));
      sequence = 4;
      await p.clock.advance(1000);
      await until(() => status().includes('versión 4 aceptada'), 'The next mode updates on the existing channel');
      assert.match(p.calls.draws.at(-1) ?? '', /Ejercicio de prueba/);
      assert.doesNotMatch(p.calls.draws.at(-1) ?? '', /Restan|Recorrido|10 km/);
      assert.equal(p.calls.layouts.length, layouts + 2);
      assert.deepEqual([p.calls.starts, p.calls.writes], [1, 0]);
    } finally { releaseOld?.(); p.close(); }
  }
});

test('a native write that finishes after its timeout cannot overwrite a newer phase', async () => {
  let sequence = 1, blocked: Promise<boolean> | undefined, resolveWrite!: (accepted: boolean) => void;
  const { cards: [sample] } = contextFixture();
  const p = await connectedPage({
    drawAllowed: () => blocked ?? true,
    content: () => ({ sequence, cards: [{ ...sample, version: sequence }] }),
    presentation: () => ({ pin: sample.id, primary: sample.id, pages: [sample.id], mode: 'pinned',
      bubble: null, arrival: 0, queued: 0, phoneBattery: null, contexts: [{
        id: sample.id, version: sequence, template: sequence === 2 ? 'REST' : 'WORKOUT',
        state: sequence === 2 ? 'REST_ENDED' : 'EXERCISE', clockTtlMs: null,
        fields: sequence === 2 ? {} : { EXERCISE: 'Serie vigente ' + sequence },
      }] }),
  });
  try {
    blocked = new Promise(resolve => { resolveWrite = resolve; });
    const layouts = p.calls.layouts.length;
    sequence = 2;
    await p.clock.advance(1000);
    await until(() => p.calls.layouts.length === layouts + 1, 'Native SDK is still applying the old rest page');
    sequence = 3;
    await p.clock.advance(6000);
    await flush();
    assert.equal(p.calls.layouts.length, layouts + 1, 'No newer page can overtake a native command');
    blocked = undefined; resolveWrite(true);
    await p.clock.advance(1000);
    await until(() => p.element('daily-status').textContent.includes('versión 3 aceptada'), 'Recover using only the current signed revision');
    assert.match(p.calls.draws.at(-1) ?? '', /Serie vigente 3/);
    assert.doesNotMatch(p.calls.draws.at(-1) ?? '', /Descanso/);
  } finally { resolveWrite?.(true); p.close(); }
});

test('floating messages show the newest authorized text before the conversation title or old summary', async () => {
  const { cards: [sample] } = contextFixture();
  const primary = { ...sample, source: 'org.example.workout' };
  const chat = { ...sample, id: 'n-002', source: 'org.example.messages', context: 'MESSAGE', structured: {},
    fields: { ...sample.fields, TITLE: { access: 'ACCESSIBLE', values: ['Título de conversación'], truncated: false },
      TEXT: { access: 'ACCESSIBLE', values: ['mensaje viejo'], truncated: false } },
    advanced: { version: 1, texts: [{ origin: 'MESSAGING_LATEST', role: 'MESSAGE', text: 'mensaje nuevo' }] } };
  let sequence = 1;
  const p = await connectedPage({
    content: () => ({ sequence, cards: sequence === 1 ? [primary] : [primary, { ...chat, version: sequence }] }),
    presentation: () => ({ pin: primary.id, primary: primary.id, pages: [primary.id], mode: 'pinned',
      bubble: sequence === 1 ? null : { id: chat.id, ticket: 1, remainingMs: 5000 },
      arrival: sequence - 1, queued: 0, phoneBattery: null }),
  });
  try {
    sequence = 2;
    await p.clock.advance(1000);
    await until(() => /mensaje nuevo/.test(p.element('daily-preview').textContent), 'The active bubble uses the current authorized structured text');
    assert.doesNotMatch(p.element('daily-preview').textContent, /mensaje viejo|Título de conversación/);
  } finally { p.close(); }
});

test('a rejected contextual image leaves the authorized text and a diagnostic', async () => {
  const { cards: [sample] } = contextFixture();
  const p = await connectedPage({ imageResult: 'failure', content: () => ({ sequence: 1, cards: [sample] }),
    presentation: () => ({ pin: sample.id, primary: sample.id, pages: [sample.id], mode: 'pinned', bubble: null, arrival: 0, queued: 0,
      phoneBattery: null, contexts: [{ id: sample.id, version: sample.version, template: 'CALL', state: 'CALL_INCOMING',
        clockTtlMs: null, fields: {} }] }),
  });
  assert.equal(p.calls.imageLayouts.at(-1)?.length, 0);
  assert.match(p.element('daily-preview').textContent, /Llamada entrante/);
  assert.match(p.element('daily-render-status').textContent, /imagen no está disponible/);
  p.close();
});

test('a transient image failure recovers on the next maneuver and leaves unchanged polls alone', async () => {
  const { cards: [sample] } = contextFixture();
  let sequence = 1, iconAttempts = 0;
  const p = await connectedPage({
    imageResult: id => id === 7 && ++iconAttempts === 1 ? 'sendFailed' : 'success',
    content: () => ({ sequence, cards: [{ ...sample, version: sequence }] }),
    presentation: () => ({ pin: sample.id, primary: sample.id, pages: [sample.id], mode: 'pinned', bubble: null, arrival: 0, queued: 0,
      phoneBattery: null, contexts: [{ id: sample.id, version: sequence, template: 'NAVIGATION', state: 'NAVIGATING', clockTtlMs: null,
        fields: sequence === 1 ? { MANEUVER: 'walk', INSTRUCTION: 'Dirígete a Punto de prueba' } :
          { MANEUVER: 'turn', DIRECTION: 'right', INSTRUCTION: 'Gira a la derecha' } }] }),
  });
  try {
    assert.match(p.element('daily-preview').textContent, /Dirígete a Punto/);
    assert.equal(iconAttempts, 1);
    assert.equal(p.calls.imageLayouts.at(-1)?.some(region => region.containerID === 7), false);
    await p.clock.advance(1000);
    assert.equal(iconAttempts, 1);
    sequence = 2;
    await p.clock.advance(1000);
    await until(() => iconAttempts === 2, 'New turn retries the image');
    assert.equal(p.calls.imageLayouts.at(-1)?.some(region => region.containerID === 7), true);
    assert.match(p.element('daily-preview').textContent, /derecha/);
    await p.clock.advance(1000);
    assert.equal(iconAttempts, 2);
  } finally { p.close(); }
});

test('a native image transfer that outlives its JS timeout keeps the slot occupied: text continues and no second transfer overlaps it', async () => {
  const { cards: [sample] } = contextFixture();
  let sequence = 1, iconAttempts = 0, releaseNative!: (result: string) => void;
  const native = new Promise<string>(resolve => { releaseNative = resolve; });
  const maneuver = () => sequence === 2 ? { MANEUVER: 'turn', DIRECTION: 'right', INSTRUCTION: 'Gira a la derecha' }
    : { MANEUVER: 'walk', INSTRUCTION: 'Dirígete a Punto de prueba' };
  const p = await page({ network: true, storage: new Map([[PAIR_STORAGE_KEY, code], [PREFERENCES_STORAGE_KEY, '{"auto":true,"hidden":false}']]),
    imageResult: id => id === 7 && ++iconAttempts === 1 ? native : 'success',
    content: () => ({ sequence, cards: [{ ...sample, version: sequence }] }),
    presentation: () => ({ pin: sample.id, primary: sample.id, pages: [sample.id], mode: 'pinned', bubble: null, arrival: 0, queued: 0,
      phoneBattery: null, contexts: [{ id: sample.id, version: sequence, template: 'NAVIGATION', state: 'NAVIGATING', clockTtlMs: null, fields: maneuver() }] }),
  });
  try {
    await until(() => iconAttempts === 1, 'The first icon transfer starts and the SDK never answers');
    await p.clock.advance(1500);
    await until(() => p.element('daily-status').textContent.startsWith('HTTP firmado OK'), 'The JS timeout degrades to text instead of blocking the signed session');
    assert.match(p.element('daily-preview').textContent, /Dirígete a Punto/);
    assert.equal(p.calls.imageLayouts.at(-1)?.some(region => region.containerID === 7), false, 'No icon container while the transfer is unresolved');
    sequence = 2;
    await p.clock.advance(2000);
    await until(() => p.element('daily-status').textContent.includes('versión 2 aceptada'), 'A newer maneuver is still drawn as text');
    assert.match(p.element('daily-preview').textContent, /derecha/);
    assert.equal(iconAttempts, 1, 'A JS timeout does not cancel the native transfer, so the slot stays occupied');
    releaseNative('success');
    await flush();
    sequence = 3;
    await p.clock.advance(2000);
    await until(() => iconAttempts === 2, 'After the SDK settles the next change may use the image slot again');
    assert.equal(p.calls.imageLayouts.at(-1)?.some(region => region.containerID === 7), true);
  } finally { releaseNative('success'); p.close(); }
});

test('signed pages keep manual focus through priority changes, arrivals, bubbles and reconnect', async () => {
  const { cards: [sample] } = contentFixture();
  const one = { ...sample, id: 'n-001', source: 'org.example.maps' };
  const two = { ...sample, id: 'n-002', source: 'org.example.hevy' };
  const three = { ...sample, id: 'n-003', source: 'org.example.clock' };
  const temporary = { ...sample, id: 'n-004', source: 'org.example.chat' };
  let sequence = 1, cards = [one, two], pages = [one.id, two.id], network = true, arrival = 0;
  let bubble: DailyPresentation['bubble'] = null;
  const p = await connectedPage({ network: () => network, content: () => ({ sequence, cards }),
    presentation: () => ({ mode: 'pinned', pages, pin: pages[0], primary: pages[0], phoneBattery: null, bubble, arrival, queued: 0 }) });
  const preview = () => p.element('daily-preview').textContent;
  try {
    assert.match(preview(), /maps/);
    p.hub(0);
    await until(() => /hevy/.test(preview()), 'Tap selects the next pinned app');
    await until(() => p.calls.layouts.at(-1)?.some(region => region.containerID === 3 && region.content === '2/2 Toca') === true,
      'The native card and its selected page replace the previous card together');
    const beforeArrival = { layouts: p.calls.layouts.length, images: p.calls.images.length, draws: p.calls.draws.length };
    sequence++; pages = [three.id, one.id, two.id]; cards = [one, two, { ...three, version: sequence }];
    await p.clock.advance(1000);
    await until(() => p.element('daily-status').textContent.includes('versión 2 aceptada'), 'The new page count is accepted by the SDK');
    assert.match(preview(), /hevy/);
    assert.match(preview(), /3\/3 Toca/);
    assert.equal(p.calls.layouts.length, beforeArrival.layouts);
    assert.equal(p.calls.images.length, beforeArrival.images);
    assert.deepEqual(p.calls.draws.slice(beforeArrival.draws), ['3/3 Toca']);
    sequence++; cards.push({ ...temporary, version: sequence }); arrival = 1;
    bubble = { id: temporary.id, ticket: arrival, remainingMs: 5000 };
    await p.clock.advance(1000);
    await until(() => /\+ org\..*chat/.test(preview()), 'Bubble overlays the selected app');
    p.hub(0);
    await until(() => /hevy/.test(preview()) && !/\+ org\..*chat/.test(preview()), 'First tap dismisses without changing app');
    network = false;
    await p.clock.advance(1000);
    await until(() => /Reconectando|Recuperando conexion/.test(preview()), 'Lost transport erases content');
    assert.doesNotMatch(preview(), /hevy/);
    network = true;
    await p.clock.advance(1000);
    await until(() => /hevy/.test(preview()), 'Reconnection keeps the authorized selection');
    sequence++; cards = cards.filter(card => card.id !== two.id); pages = [three.id, one.id];
    await p.clock.advance(1000);
    await until(() => /clock/.test(preview()), 'Removal selects the first remaining page');
    const layoutsBefore = p.calls.layouts.length;
    sequence++; cards = cards.filter(card => card.id !== one.id); pages = [three.id];
    await p.clock.advance(1000);
    await until(() => p.calls.layouts.length > layoutsBefore, 'The native page must replace the old footer on 2 → 1');
    assert.equal(p.calls.layouts.at(-1)?.find(region => region.containerID === 3)?.content, '');
    assert.doesNotMatch(preview(), /\d\/\d Toca/);
    p.hub(0);
    assert.match(preview(), /clock/);
  } finally { p.close(); }
});

test('both modes expire ordinary notices while the Android card remains active', async () => {
  const { cards: [sample] } = contentFixture();
  let sequence = 0, automatic = false;
  const p = await connectedPage({ content: () => ({ sequence, cards: sequence ? [sample] : [] }),
    presentation: () => ({ mode: automatic ? 'automatic' : 'pinned', pages: [], pin: null,
      primary: null, phoneBattery: null, arrival: sequence >= 3 ? 2 : Math.min(sequence, 1), queued: 0,
      bubble: sequence === 1 || sequence === 3 ? { id: sample.id, ticket: sequence === 1 ? 1 : 2, remainingMs: 1600 } : null }) });
  const preview = () => p.element('daily-preview').textContent;
  try {
    assert.match(preview(), /\d+:\d+/);
    sequence = 1; await p.clock.advance(5000);
    await until(() => /Toca para ocultar/.test(preview()), 'Ordinary bubble appears over empty HUD');
    sequence = 2; await p.clock.advance(1650);
    await until(() => /^\d+:\d+[^\n]*$/.test(preview()), 'Empty HUD restored after timeout');
    automatic = true; sequence = 3; await p.clock.advance(1000);
    await until(() => /Toca para ocultar/.test(preview()), 'Automatic mode gives the ordinary notice the main area temporarily');
    assert.doesNotMatch(preview(), /\+ shell/);
    // The local timer must erase it even if the host repeats the last signed response.
    await p.clock.advance(1650);
    await until(() => /^\d+:\d+[^\n]*$/.test(preview()), 'Automatic card expires without deleting the Android notice');
  } finally { p.close(); }
});

test('battery image updates only across a threshold with independent signed mobile opt-in', async () => {
  let phone: number | null = 60;
  const p = await connectedPage({
    deviceInfo: { model: 'g2', sn: 'synthetic-g2', status: { sn: 'synthetic-g2', connectType: 'connected', batteryLevel: 62 } },
    presentation: () => ({ mode: 'pinned', pages: [], primary: null, pin: null, phoneBattery: phone, arrival: 0, queued: 0, bubble: null }),
  });
  try {
    const preview = () => p.element('daily-preview').textContent;
    assert.match(preview(), /G \|\|\|\.   M \|\|\|\./);
    const before = p.calls.layouts.length;
    const images = p.calls.images.filter(image => image.containerID === 6);
    assert.equal(images.length, 1);
    assert.equal(p.calls.imageLayouts.at(-1)?.[0].width, 124);
    p.device({ sn: 'unknown-ring', connectType: 'connected', batteryLevel: 100 });
    p.device({ sn: 'synthetic-g2', connectType: 'connected', batteryLevel: 64 });
    await flush();
    assert.equal(p.calls.images.length, 1);
    p.device({ sn: 'synthetic-g2', connectType: 'connected', batteryLevel: 76 });
    await until(() => p.calls.images.length === 2, 'New battery segment is sent');
    assert.equal(p.calls.layouts.length, before);
    p.element('daily-density').value = 'expanded';
    p.element('daily-density').dispatchEvent(new Event('change'));
    await until(() => p.calls.images.length === 3, 'The new layout receives the same battery image');
    assert.equal(p.calls.images[1].imageData, p.calls.images[2].imageData, 'Same battery segments reuse encoded pixels');
    phone = null; await p.clock.advance(5000);
    await until(() => !preview().includes('M |'), 'Mobile indicator follows its signed preference');
  } finally { p.close(); }
});

test('typed ring reading can coexist with glasses and phone and is removed on disconnect or expiry', () => {
  const batteries = new HudBatteries();
  batteries.identify('G', 'g2', true, 51, 10);
  batteries.identify('R', 'r1', true, 0, 10);
  batteries.update('unknown', true, 100, 11);
  assert.equal(batterySignature(batteries.bars(11, 100)), 'G3R0M4');
  batteries.update('r1', true, undefined, 12);
  assert.equal(batterySignature(batteries.bars(12, null)), 'G3R0');
  assert.deepEqual(batteries.bars(10 + BATTERY_STALE_MS, null), []);
  batteries.update('r1', false, 0, 13);
  assert.equal(batterySignature(batteries.bars(13, 100)), 'G3M4');
  batteries.update('r1', true, undefined, 14);
  assert.equal(batterySignature(batteries.bars(14, -1)), 'G3');
});

test('the signed format 5 mobile battery falls back to text and clears after opt-out', async () => {
  let phone: number | null = 61;
  const p = await connectedPage({ imageResult: id => id === 6 ? 'sendFailed' : 'success',
    presentation: () => ({ mode: 'pinned', pages: [], primary: null, pin: null, phoneBattery: phone,
      arrival: 0, queued: 0, bubble: null, contexts: [] }),
  });
  try {
    const layouts = p.calls.layouts;
    assert.equal(layouts.at(-1)?.find(region => region.containerID === 9)?.content, 'M|||.');
    assert.equal(p.calls.images.filter(image => image.containerID === 6).length, 1);
    phone = null;
    await p.clock.advance(5000);
    await until(() => layouts.at(-1)?.every(region => region.containerID !== 9) === true, 'Opt-out removes the text region');
    assert.doesNotMatch(p.element('daily-preview').textContent, /M \|/);
  } finally { p.close(); }
});

test('signed pin survives reconnect and returns after a new bubble without replay or deadline extension', async () => {
  const fixture = contentFixture();
  let sequence = 2, deadline = 0;
  const principal = { ...fixture.cards[0], version: 1 };
  const another = { ...fixture.cards[0], id: 'n-002', version: 2, fields: { ...fixture.cards[0].fields,
    TITLE: { access: 'ACCESSIBLE', values: ['TEMPORAL'], truncated: false } } };
  let presentation: DailyPresentation = { pin: principal.id, bubble: { id: another.id, ticket: 1, remainingMs: 4000 }, queued: 0, arrival: 1 };
  const p = await connectedPage({ content: () => ({ sequence, cards: [principal, another] }), presentation: () => ({
    ...presentation, bubble: deadline && p.clock.now >= deadline ? null : presentation.bubble,
  }) });
  const preview = () => p.element('daily-preview').textContent;
  try {
    assert.equal(p.element('daily-preview').dataset.pin, 'true');
    assert.doesNotMatch(preview(), /TEMPORAL/);
    sequence = 3;
    another.id = 'n-003'; another.version = 3;
    presentation = { ...presentation, arrival: 2, bubble: { id: another.id, ticket: 2, remainingMs: 2200 } };
    deadline = 3200;
    await p.clock.advance(1000);
    await until(() => /\+ .*TEMPORAL/.test(preview()), 'New authorized bubble must appear above the pinned card');
    assert.match(preview(), /TEMPORAL/);
    assert.match(preview(), /Prueba/);
    const overlay = p.calls.layouts.at(-1)!;
    assert.ok(overlay[0].yPosition + overlay[0].height < overlay[1].yPosition);
    assert.equal(overlay[0].borderWidth, 1);
    assert.equal(overlay[1].isEventCapture, 1);
    sequence = 4; principal.version = 4; principal.kind = 'updated';
    principal.fields = { ...principal.fields, TEXT: { access: 'ACCESSIBLE', values: ['PRINCIPAL ACTUALIZADA'], truncated: false } };
    await p.clock.advance(1000);
    await until(() => /PRINCIPAL ACTUALIZADA/.test(preview()), 'The signed update draws before the bubble expires');
    await p.clock.advance(1000);
    assert.match(preview(), /TEMPORAL/);
    assert.match(preview(), /PRINCIPAL ACTUALIZADA/);
    assert.equal(p.calls.layouts.at(-1), overlay, 'An update under the bubble does not rebuild the page');
    await p.clock.advance(210);
    await until(() => /PRINCIPAL ACTUALIZADA/.test(preview()), 'Timeout must restore the latest pinned revision');
    assert.equal(p.element('daily-preview').dataset.pin, 'true');
    assert.doesNotMatch(preview(), /TEMPORAL/);
    p.hub(4); p.hub(5);
    await until(() => p.element('daily-preview').dataset.pin === 'true', 'Pin must restore after the host overlay closes');
    assert.doesNotMatch(preview(), /TEMPORAL/);
  } finally { p.close(); }
});

test('single tap dismisses only the current bubble and the existing swipe handler still pages', async () => {
  const fixture = contentFixture();
  const principal = { ...fixture.cards[0], version: 1, fields: { ...fixture.cards[0].fields,
    TEXT: { access: 'ACCESSIBLE', values: ['Detalle principal. '.repeat(10)], truncated: false } } };
  const temporary = { ...fixture.cards[0], id: 'n-002', version: 2, fields: { ...fixture.cards[0].fields,
    TEXT: { access: 'ACCESSIBLE', values: ['Texto largo. '.repeat(15)], truncated: false } } };
  let bubble = false;
  const p = await connectedPage({ content: () => ({ sequence: bubble ? 2 : 1, cards: bubble ? [principal, temporary] : [principal] }),
    presentation: () => ({ pin: principal.id, arrival: Number(bubble), queued: 0,
      bubble: bubble ? { id: temporary.id, ticket: 1, remainingMs: 5000 } : null }) });
  const preview = () => p.element('daily-preview').textContent;
  try {
    const density = p.element('daily-density'); density.value = 'expanded'; density.dispatchEvent(new Event('change'));
    bubble = true; await p.clock.advance(1000);
    await until(() => /Toca para ocultar/.test(preview()), 'Bubble is visible in expanded mode');
    assert.match(preview(), /1\/2/);
    p.hub(2); await until(() => /2\/2/.test(preview()), 'Swipe moves the principal while the bubble is visible');
    p.hub(0); await until(() => p.element('daily-preview').dataset.pin === 'true', 'Tap dismisses the bubble locally');
    assert.match(preview(), /2\/2/);
    await p.clock.advance(1000);
    assert.equal(p.element('daily-preview').dataset.pin, 'true');
    assert.equal(p.calls.exits, 0);
  } finally { p.close(); }
});

test('compact and expanded put the native pixel pin beside the source and clear it on unpin', async () => {
  const { cards: [sample] } = contentFixture();
  const card = { ...sample, source: 'org.example.workout' };
  let fixed = true;
  const p = await connectedPage({ content: () => ({ sequence: 1, cards: [card] }), presentation: () => ({
    primary: card.id, pin: fixed ? card.id : null, arrival: 0, queued: 0, bubble: null,
  }) });
  try {
    await until(() => p.calls.images.length === 1, 'Compact mode must upload the pin image');
    const checkPin = () => {
      const [image] = p.calls.imageLayouts.at(-1)!;
      const [header, body] = p.calls.layouts.at(-1)!;
      const data = Buffer.from(p.calls.images.at(-1)!.imageData);
      assert.deepEqual([image.width, image.height], [20, 20]);
      assert.equal(p.calls.images.at(-1)!.containerID, image.containerID);
      assert.equal(data.length, 200);
      assert.equal(data[3 * 10 + 5], 0x0f, 'An odd-position pin pixel occupies the low nibble');
      assert.equal(header.content, 'org.example.workout');
      assert.ok(image.yPosition >= header.yPosition && image.yPosition + image.height <= header.yPosition + header.height);
      assert.equal(body.isEventCapture, 1);
      assert.doesNotMatch(p.element('daily-preview').textContent, /FIJADA/);
    };
    checkPin();
    const density = p.element('daily-density'); density.value = 'expanded'; density.dispatchEvent(new Event('change'));
    await until(() => p.calls.images.length === 2, 'Expanded mode must upload the pin image');
    checkPin();
    await p.clock.advance(1000);
    assert.equal(p.calls.images.length, 2, 'Unchanged polls must not upload the image again');
    fixed = false;
    await p.clock.advance(1000);
    await until(() => p.calls.imageLayouts.at(-1)?.length === 0, 'Unpin must remove the image container');
    assert.equal(p.element('daily-preview').dataset.pin, 'false');
  } finally { p.close(); }
});

test('a rejected image uses an ASCII fallback and preserves signed content', async () => {
  const { cards: [card] } = contentFixture();
  const p = await connectedPage({ imageResult: 'sendFailed', content: () => ({ sequence: 1, cards: [card] }),
    presentation: () => ({ pin: card.id, bubble: null, queued: 0, arrival: 0 }) });
  try {
    await until(() => p.calls.layouts.at(-1)?.[0].content.startsWith('T  ') === true, 'Failed image needs an ASCII fallback');
    assert.equal(p.calls.imageLayouts.at(-1)?.length, 0);
    assert.equal(p.calls.images.length, 1);
    assert.match(p.element('daily-status').textContent, /HTTP firmado OK/);
  } finally { p.close(); }
});


test('the navigation trace matches the signed revision with the actual fallback and never repeats route text', async () => {
  const { cards: [card] } = contextFixture();
  const p = await connectedPage({ imageResult: 'sendFailed', content: () => ({ sequence: 1, cards: [card] }),
    presentation: () => ({ pin: card.id, primary: card.id, pages: [card.id], mode: 'pinned', bubble: null, queued: 0,
      arrival: 0, phoneBattery: null, contexts: [{ id: card.id, version: card.version, template: 'NAVIGATION', state: 'NAVIGATING',
        fields: { MANEUVER: 'turn', DIRECTION: 'right', INSTRUCTION: 'Gira a la derecha hacia Ruta privada de prueba', DISTANCE: '150 m' }, clockTtlMs: null }] }) });
  try {
    const trace = p.element('daily-nav-trace');
    const report = p.element('daily-nav-trace-result');
    assert.equal(report.textContent, '');
    trace.checked = true; trace.dispatchEvent(new Event('change'));
    await p.clock.advance(1000);
    await until(() => report.textContent.includes('icono right: sendFailed'), 'Correlate signed notice with the host rejection');
    assert.match(report.textContent, /formato 5.*estado v1/);
    assert.match(report.textContent, /turn\/right/);
    assert.doesNotMatch(report.textContent, /Ruta privada|150 m|EI1/);
    trace.checked = false; trace.dispatchEvent(new Event('change'));
    assert.equal(report.textContent, '');
  } finally { p.close(); }
});

test('priority can show a newer ticket first and reconnect does not replay old pending tickets', async () => {
  const { cards: [sample] } = contentFixture();
  const normal = { ...sample, id: 'n-002', version: 2, source: 'org.example.normal' };
  const preferred = { ...sample, id: 'n-003', version: 3, source: 'org.example.prioritaria' };
  let cards = [sample];
  let arrival = 0;
  let bubble: DailyPresentation['bubble'] = null;
  const p = await connectedPage({ content: () => ({ sequence: cards.length, cards }), presentation: () => ({
    primary: sample.id, pin: sample.id, pages: [sample.id], mode: 'pinned', phoneBattery: null, bubble, queued: 0, arrival,
    labels: bubble ? [{ id: bubble.id, version: bubble.ticket === 2 ? 3 : 2, name: bubble.ticket === 2 ? 'prioritaria' : 'normal' }] : [],
  }) });
  const preview = () => p.element('daily-preview').textContent;
  try {
    cards = [sample, normal, preferred]; arrival = 2;
    bubble = { id: preferred.id, ticket: 2, remainingMs: 5000 };
    await p.clock.advance(1000);
    await until(() => /\+ prioritaria/.test(preview()), 'Newer priority ticket must show');
    bubble = { id: normal.id, ticket: 1, remainingMs: 5000 };
    await p.clock.advance(1000);
    await until(() => /\+ normal/.test(preview()), 'Older normal ticket still gets its turn');
    p.hub(4); p.hub(5);
    await until(() => p.element('daily-preview').dataset.pin === 'true', 'Reconnect restores the pin');
    assert.doesNotMatch(preview(), /\+ normal|\+ prioritaria/);
  } finally { p.close(); }
});

test('an unpinned workout returns after a grouped message expires or is removed', async () => {
  const { cards: [sample] } = contentFixture();
  const workout = { ...sample, source: 'org.example.workout', id: 'n-001' };
  const message = { ...sample, source: 'org.example.chat', id: 'n-002', version: 2 };
  let sequence = 1, cards = [workout], ticket = 0;
  let bubble: DailyPresentation['bubble'] = null;
  const p = await connectedPage({ content: () => ({ sequence, cards }), presentation: () => ({
    primary: workout.id, pin: null, bubble, queued: 0, arrival: ticket,
  }) });
  const preview = () => p.element('daily-preview').textContent;
  try {
    assert.match(preview(), /workout/);
    assert.doesNotMatch(preview(), /Compacta|avisos? activos?/);
    cards = [workout, message]; sequence = 2; ticket = 1;
    bubble = { id: message.id, ticket, remainingMs: 1400 };
    await p.clock.advance(1000);
    await until(() => /\+ org\..*chat/.test(preview()), 'Message should appear over the unpinned workout');
    await p.clock.advance(1500);
    await until(() => /workout/.test(preview()), 'Workout should return while the chat notice remains active');
    assert.doesNotMatch(preview(), /chat|FIJADA/);

    const next = { ...message, id: 'n-003', version: 3 };
    cards = [workout, message, next]; sequence = 3; ticket = 2;
    bubble = { id: next.id, ticket, remainingMs: 5000 };
    await p.clock.advance(500);
    await until(() => /\+ org\..*chat/.test(preview()), 'A new message should appear above the workout again');
    // The group summary remains active after the child is dismissed.
    cards = [workout, message]; sequence = 4; bubble = null;
    await p.clock.advance(1000);
    await until(() => /workout/.test(preview()), 'Removing the temporary child should return to the workout');
    assert.doesNotMatch(preview(), /chat/);
  } finally { p.close(); }
});

test('active cards receive signed one-second updates and return to five seconds when empty', async () => {
  const fixture = contentFixture();
  let sequence = 1, active = true;
  const p = await connectedPage({ content: () => ({
    sequence, cards: active ? [{ ...fixture.cards[0], kind: sequence === 1 ? 'created' : 'updated', version: sequence }] : [],
  }) });
  const status = () => p.element('daily-status').textContent;
  try {
    const requests = p.calls.requests;
    sequence++;
    await p.clock.advance(999);
    assert.equal(p.calls.requests, requests);
    await p.clock.advance(1);
    await until(() => status().includes('versión 2'), 'Active card update must arrive after one second');
    sequence++;
    active = false;
    await p.clock.advance(1000);
    await until(() => status().includes('versión 3'), 'Empty snapshot must arrive on the next active poll');
    const idleRequests = p.calls.requests;
    await p.clock.advance(4999);
    assert.equal(p.calls.requests, idleRequests);
    await p.clock.advance(1);
    await until(() => p.calls.requests === idleRequests + 2, 'Idle polling must remain at five seconds');
  } finally { p.close(); }
});

test('the connected empty HUD shows only local time and changes a single region at the minute boundary', async () => {
  const p = await connectedPage({ wallStart: new Date(2026, 10, 11, 12, 14, 58).getTime() });
  try {
    const idle = p.calls.layouts.at(-1)!;
    assert.deepEqual(Array.from(idle.slice(0, 3), region => region.content), ['', '', '']);
    assert.equal(idle[1].borderWidth, 0);
    assert.equal(idle[1].isEventCapture, 1);
    assert.match(idle[3].content, /12:14/);
    const requests = p.calls.requests, draws = p.calls.draws.length;
    await p.clock.advance(1999);
    assert.equal(p.calls.draws.length, draws);
    await p.clock.advance(1);
    await until(() => /12:15/.test(p.element('daily-preview').textContent), 'Clock uses the next local minute');
    assert.equal(p.calls.requests, requests);
    assert.equal(p.calls.layouts.at(-1), idle);
    assert.equal(p.calls.draws.length, draws + 1);
    const updates = p.element('daily-status').messages.length;
    const guideUpdates = p.element('daily-next').messages.length;
    await p.clock.advance(3000);
    await until(() => p.calls.requests === requests + 2, 'The idle session still polls');
    await flush();
    assert.equal(p.element('daily-status').messages.length, updates);
    assert.equal(p.element('daily-next').messages.length, guideUpdates);
    p.click('daily-pause');
    await until(() => /pausada/i.test(p.element('daily-preview').textContent), 'Pause clears the connected state');
    await p.clock.advance(60_000);
    assert.doesNotMatch(p.element('daily-preview').textContent, /12:16/);
  } finally { p.close(); }
});

test('the product photo follows host device and signed session states', async () => {
  const sn = 'synthetic-g2';
  const p = await connectedPage({ deviceInfo: { model: 'g2', sn, status: { sn, connectType: 'connected' } } });
  const photo = p.element('daily-device');
  try {
    assert.equal(photo.className, 'device-connected');
    p.device({ sn, connectType: 'connecting' });
    assert.equal(photo.className, 'device-reconnecting');
    p.device({ sn, connectType: 'disconnected' });
    assert.equal(photo.className, '');
    p.device({ sn, connectType: 'connected' });
    await until(() => photo.className === 'device-connected', 'Signed reconnection opens the photo');
    p.click('daily-pause');
    assert.equal(photo.className, '');
  } finally { p.close(); }
});

test('switching presentation rebuilds the native layout and swipes send bounded pages without changing the signed session', async () => {
  const fixture = contentFixture();
  const long = 'Primer detalle de prueba. '.repeat(8) + 'Ultimo renglon de prueba.';
  const card = { ...fixture.cards[0], fields: { ...fixture.cards[0].fields, TEXT: { access: 'ACCESSIBLE', values: [long], truncated: false } } };
  // 19E.3: a stored Compacta (a new user starts in Automática, P1).
  const storage = new Map([[PAIR_STORAGE_KEY, code], [PREFERENCES_STORAGE_KEY, '{"auto":true,"hidden":false}'], [densityKey(false), 'compact']]);
  const p = await connectedPage({ content: () => ({ sequence: 1, cards: [card] }), storage });
  try {
    const compact = p.calls.layouts.at(-1)!;
    assert.deepEqual(Array.from(compact, region => region.isEventCapture), [0, 1, 0, 0]);
    assert.match(compact[2].content, /Abre Ampliada/);
    const requests = p.calls.requests;
    const density = p.element('daily-density'); density.value = 'expanded'; density.dispatchEvent(new Event('change'));
    await until(() => p.calls.layouts.at(-1)![1].height > compact[1].height, 'SDK received the expanded layout');
    const expanded = p.calls.layouts.at(-1)!;
    assert.match(expanded[2].content, /1\/2/);
    const beforeSwipe = p.calls.draws.length;
    p.hub(2);
    // Body and footer, then (Other, 18.8) two more body steps of the short vertical scroll; no page rebuild.
    await until(() => p.calls.draws.length === beforeSwipe + 4, 'Swipe should send only text writes for body and footer');
    assert.equal(p.calls.layouts.at(-1), expanded, 'a swipe never rebuilds the page');
    assert.match(p.calls.draws.at(-1)!, /Ultimo renglon/, 'the scroll ends exactly on the final page');
    assert.match(p.element('daily-preview').textContent, /Ultimo renglon/);
    p.hub(1);
    await until(() => /1\/2/.test(p.element('daily-preview').textContent), 'Reverse swipe returns to the first page');
    assert.equal(p.calls.layouts.at(-1), expanded);
    assert.equal(p.calls.requests, requests);
    assert.equal(p.storage.get(PAIR_STORAGE_KEY), code);
    p.click('daily-pause');
    await until(() => p.calls.layouts.at(-1)![1].content.includes('Contenido borrado'), 'Pause should replace every private region');
    assert.doesNotMatch(p.calls.layouts.at(-1)!.map(region => region.content).join(' '), /Primer detalle|Ultimo renglon/);
  } finally { p.close(); }
});

// 19E.3 P1 (case B): with no stored choice the detail starts in Automática; a stored choice is restored, never migrated.
for (const official of [true]) test(`${official ? 'Official' : 'Other'} starts in Automática for a new user and keeps a stored choice (P1)`, async () => {
  const text = 'Contenido sintético largo. '.repeat(8), sample = contentFixture().cards[0];
  const content = () => ({ sequence: 1, cards: [{ ...sample, version: 1,
    fields: { ...sample.fields, TEXT: { access: 'ACCESSIBLE', values: [text], truncated: false } } }] });
  const keys = official ? { pair: 'com.glancenative.hub.durable-pair.v1', preferences: 'com.glancenative.hub.durable-preferences.v1' }
    : { pair: PAIR_STORAGE_KEY, preferences: PREFERENCES_STORAGE_KEY };
  const key = densityKey(official);
  const base = () => new Map([[keys.pair, official ? officialCode : code], [keys.preferences, '{"auto":true,"hidden":false}']]);
  for (const [stored, shown, picture] of [[undefined, 'auto', /Desliza/], ['compact', 'compact', /Abre Ampliada/],
    ['expanded', 'expanded', /Desliza/], ['auto', 'auto', /Desliza/]] as const) {
    const storage = base();
    if (stored) storage.set(key, stored);
    const p = await connectedPage({ official, content, storage });
    try {
      await until(() => p.element('daily-density').value === shown && picture.test(p.element('daily-preview').textContent), `${stored ?? 'nothing stored'} shows ${shown}`);
      assert.equal(p.calls.writes, 0, 'opening never writes (no migration of a stored choice, no default written)');
      assert.equal(storage.get(key), stored, 'the stored value is untouched');
    } finally { p.close(); }
  }
});
for (const official of [true]) test(`19E.3 case C (${official ? 'Official' : 'Other'}): a stored English environment turns the page and the glasses to English`, async () => {
  const prefix = official ? 'com.glancenative.hub' : PAIR_STORAGE_KEY.replace(/\.durable-pair\.v1$/u, '');
  const storage = new Map([[`${prefix}.durable-pair.v1`, official ? officialCode : code],
    [`${prefix}.durable-preferences.v1`, '{"auto":false,"hidden":false}'], [`${prefix}.durable-locale.v1`, '{"clock":"24","locale":"en"}']]);
  const p = await page({ official, storage, network: false });
  await until(() => p.document.documentElement.lang === 'en', 'the stored English environment must reach the page');
  assert.equal(p.document.title, 'GlanceNative · daily connection');
  assert.deepEqual(p.document.marked.map(item => item.childNodes.find(node => node.nodeType === 3)?.nodeValue ?? item.attributes.get('aria-label')),
    ['Settings', ' Allow receiving notifications while Even App is hidden or the screen is locked', 'G2 preview']);
  assert.equal(p.document.marked[1].childNodes[0].nodeType, 1, 'the checkbox stays inside its label');
  await until(() => p.element('daily-next').textContent === 'Session paused or stopped. Check Diagnostics if there was an error.', 'the next step must be English');
  assert.match(p.element('daily-status').textContent, /^Pairing restored/);
  await until(() => p.calls.draws.some(text => text.includes('Connection paused\nContent cleared')), 'the glasses must redraw the paused screen in English');
  assert.ok(!p.calls.draws.slice(-2).some(text => /Conexion pausada|Pausada/.test(text)), 'the last drawing must not stay in Spanish');
  p.close();
});

// 19E.3 (v1-plan): a new plugin with an Android that sends no locale (protocol 12 or older; this fake answers 1-10)
// follows the WebView language; anything other than English stays Spanish, as 0.1.19 did.
for (const [language, english] of [['en-US', true], ['en-GB', true], ['fr-FR', false], ['es-ES', false]] as const)
  test(`19E.3: no locale from Android and navigator.language ${language} gives ${english ? 'English' : 'Spanish'}`, async () => {
    const p = await page({ network: true, navigatorLanguage: language,
      storage: new Map([[PAIR_STORAGE_KEY, code], [PREFERENCES_STORAGE_KEY, '{"auto":true,"hidden":false}']]) });
    try {
      await until(() => /^(Signed HTTP OK|HTTP firmado OK)/.test(p.element('daily-status').textContent), 'the signed snapshot must finish');
      assert.equal(p.document.documentElement.lang, english ? 'en' : 'es');
      assert.match(p.element('daily-status').textContent, english ? /^Signed HTTP OK/ : /^HTTP firmado OK/);
      assert.equal(p.calls.requests > 0, true);
    } finally { p.close(); }
  });


// 19E.3 P2 (case A): 60 cycles of opening and closing every section, each followed by a different choice. The fake DOM
// cannot show the native <select> popup the fix removed; it proves the page logic never loses the control: every cycle
// the choice is applied, stored and drawn on the HUD.
for (const official of [true]) test(`${official ? 'Official' : 'Other'} detail choice keeps responding after 60 cycles of opening and closing sections (P2)`, async () => {
  const text = 'Contenido sintético largo. '.repeat(8), sample = contentFixture().cards[0];
  const content = () => ({ sequence: 1, cards: [{ ...sample, version: 1,
    fields: { ...sample.fields, TEXT: { access: 'ACCESSIBLE', values: [text], truncated: false } } }] });
  const keys = official ? { pair: 'com.glancenative.hub.durable-pair.v1', preferences: 'com.glancenative.hub.durable-preferences.v1' }
    : { pair: PAIR_STORAGE_KEY, preferences: PREFERENCES_STORAGE_KEY };
  const key = densityKey(official);
  const storage = new Map([[keys.pair, official ? officialCode : code], [keys.preferences, '{"auto":true,"hidden":false}'], [key, 'compact']]);
  const p = await connectedPage({ official, content, storage });
  const sections = ['daily-settings', 'daily-pairing', 'daily-diagnostics'];
  const order = ['expanded', 'compact', 'auto', 'compact', 'expanded', 'auto'] as const;
  try {
    for (let cycle = 0; cycle < 60; cycle++) {
      for (const id of sections.slice(0, 1 + cycle % sections.length)) for (const open of [true, false, true]) {
        const section = p.element(id); section.open = open; section.dispatchEvent(new Event('toggle'));
      }
      const value = order[cycle % order.length], before = p.calls.layouts.length;
      const density = p.element('daily-density');
      density.value = value; density.dispatchEvent(new Event('change'));
      await until(() => storage.get(key) === value, `cycle ${cycle}: ${value} stored`);
      assert.equal(density.value, value, `cycle ${cycle}: the choice stays checked`);
      const expected = value === 'compact' ? /Abre Ampliada/ : /Desliza/;
      await until(() => expected.test(p.element('daily-preview').textContent), `cycle ${cycle}: ${value} reaches the HUD picture`);
      const previous = order[(cycle + order.length - 1) % order.length];
      // Compacta <-> Ampliada/Automática changes the HUD shape, so the glasses page is rebuilt with the new detail.
      if (cycle > 0 && (previous === 'compact') !== (value === 'compact')) {
        await until(() => p.calls.layouts.length > before, `cycle ${cycle}: the glasses receive the ${value} page`);
        assert.equal(p.calls.layouts.at(-1)!.map(region => region.content).join(' ').includes('Abre Ampliada'), value === 'compact');
      }
    }
  } finally { p.close(); }
});

test('official overlay lifecycle 4 then 5 returns to the same page without requiring another foreground event', async () => {
  const p = await connectedPage();
  try {
    p.hub(4); await flush();
    const requests = p.calls.requests;
    p.hub(5);
    await p.clock.advance(5000);
    await until(() => p.calls.requests > requests && p.element('daily-status').textContent.startsWith('HTTP firmado OK'), 'Closing a native overlay must restore polling, not strand the mounted page');
    assert.equal(p.calls.starts, 1); assert.equal(p.calls.navigations, 0);
  } finally { p.close(); }
});

test('cancelling the native exit overlay 4 then 5 keeps the saved pairing and reconnects repeatedly', async () => {
  const p = await connectedPage();
  try {
    for (let cycle = 0; cycle < 3; cycle++) {
      p.click('daily-exit'); p.hub(4); await flush(); p.hub(5);
      const requests = p.calls.requests;
      await p.clock.advance(5000);
      await until(() => p.calls.requests > requests && p.element('daily-status').textContent.startsWith('HTTP firmado OK'), 'Cancel must leave the existing page usable after the documented overlay closes');
    }
    assert.equal(p.storage.get(PAIR_STORAGE_KEY), code); assert.equal(p.calls.starts, 1);
  } finally { p.close(); }
});

test('a failed SDK draw still leaves the official exit available instead of trapping all controls', async () => {
  let allowed = true;
  const p = await connectedPage({ drawAllowed: () => allowed });
  try {
    allowed = false; p.click('daily-pause');
    await until(() => p.element('daily-status').textContent.includes('SDK sin dibujo confirmado'), 'Failure must be visible');
    assert.equal(p.element('daily-connect').disabled, true);
    assert.equal(p.element('daily-exit').disabled, false);
    assert.match(p.element('daily-next').textContent, /Reabre el plugin/);
    p.click('daily-exit'); await flush();
    assert.deepEqual(p.calls.exitModes, [1]);
    p.hub(7); assert.equal(p.listeners.hub.size, 0);
  } finally { p.close(); }
});

test('visible connection guide separates missing pairing, saved pairing, active HTTP and explicit pause', async () => {
  const first = await page();
  try { assert.match(first.element('daily-next').textContent, /Vincula este móvil/); }
  finally { first.close(); }
  const connected = await connectedPage();
  try {
    assert.match(connected.element('daily-next').textContent, /Sesión conectada/);
    connected.click('daily-pause');
    await until(() => !connected.element('daily-connect').disabled, 'Saved pause must finish');
    assert.match(connected.element('daily-next').textContent, /Sesión pausada/);
  } finally { connected.close(); }
});

test('repeated fresh reopen retains the saved pairing and starts a new signed connection without recopy', async () => {
  const storage = new Map([[PAIR_STORAGE_KEY, code], [PREFERENCES_STORAGE_KEY, '{"auto":true,"hidden":false}']]);
  for (let round = 0; round < 10; round++) {
    const p = await connectedPage({ storage });
    assert.equal(p.calls.starts, 1); assert.equal(p.calls.requests, 2);
    assert.equal(p.calls.writes, 0); assert.match(p.element('daily-next').textContent, /Sesión conectada/);
    p.hub(7); p.close();
  }
  assert.equal(storage.get(PAIR_STORAGE_KEY), code);
});

test('three fresh open/save/reopen cycles keep the code; folding never closes SDK or navigates when Android is off', async () => {
  for (let round = 0; round < 3; round++) {
    const first = await page();
    first.element('daily-code').value = code; first.submit();
    await until(() => !first.element('daily-forget').disabled, 'Saved pair must be available even with Android off');
    assert.equal(first.element('daily-code').value, ''); assert.equal(first.element('daily-pairing').open, false);
    assert.equal(first.calls.starts, 1); assert.equal(first.calls.exits, 0); assert.equal(first.calls.navigations, 0);
    await until(() => first.element('daily-status').textContent.includes('Sin respuesta'), 'Off channel must be a network retry, not page exit');
    assert.equal(first.element('daily-connect').disabled, true); assert.equal(first.element('daily-exit').disabled, false);
    assert.equal(first.storage.get(PAIR_STORAGE_KEY), code); assert.equal(first.storage.get(PREFERENCES_STORAGE_KEY), '{"auto":true,"hidden":false}');
    first.close();
    const reopened = await page({ storage: first.storage });
    assert.equal(reopened.element('daily-pairing').open, false); assert.equal(reopened.element('daily-forget').disabled, false);
    assert.ok(reopened.element('daily-status').messages.includes('Vínculo recuperado de Even App.'));
    assert.equal(reopened.calls.starts, 1); assert.equal(reopened.calls.exits, 0);
    assert.ok(![...reopened.element('daily-status').messages, ...reopened.calls.logs].some(line => line.includes(code)));
    reopened.close();
  }
});
test('real entry reaches signed HTTP 0 without replacing the SDK screen; pause/Connect retains pairing', async () => {
  const p = await page({ network: true }); p.element('daily-code').value = code; p.submit();
  await until(() => p.element('daily-status').textContent.startsWith('HTTP firmado OK'), 'Authenticated channel should connect');
  assert.equal(p.calls.starts, 1); assert.equal(p.calls.exits, 0); assert.equal(p.element('daily-pairing').open, false);
  p.click('daily-pause'); await until(() => !p.element('daily-connect').disabled, 'Pause write must release Connect');
  assert.equal(p.storage.get(PAIR_STORAGE_KEY), code); assert.equal(JSON.parse(p.storage.get(PREFERENCES_STORAGE_KEY)!).auto, false);
  p.click('daily-connect'); await until(() => p.element('daily-status').textContent.startsWith('HTTP firmado OK'), 'Manual resume should reconnect');
  assert.equal(p.calls.starts, 1); assert.equal(p.calls.exits, 0); assert.equal(p.calls.navigations, 0); p.close();
});
test('bad code and rejected native write keep the form open and never start HTTP or exit SDK', async () => {
  for (const options of [{}, { failedWrite: true }]) {
    const p = await page(options); p.element('daily-code').value = options.failedWrite ? code : 'invalid'; p.submit();
    await until(() => p.element('daily-status').textContent.startsWith('Código o almacenamiento no válidos'), 'Failure must be visible');
    assert.equal(p.element('daily-pairing').open, true); assert.equal(p.calls.requests, 0); assert.equal(p.calls.exits, 0);
    assert.equal(p.element('daily-forget').disabled, true); assert.equal(p.element('daily-code').value, ''); p.close();
  }
});
test('late native save after page exit never restores controls or starts an HTTP request', async () => {
  let release!: (ok: boolean) => void;
  const pendingWrite = new Promise<boolean>(resolve => { release = resolve; });
  const p = await page({ pendingWrite }); p.element('daily-code').value = code; p.submit();
  await until(() => p.calls.writes === 1, 'Write must be in flight'); p.close(); release(true); await flush(); await flush();
  assert.equal(p.calls.requests, 0); assert.equal(p.element('daily-connect').disabled, true); assert.equal(p.element('daily-save').disabled, true);
});
test('hung native storage times out without closing the SDK page or consulting Android', async () => {
  const p = await page({ pendingRead: new Promise<string>(() => {}) });
  await until(() => p.calls.storedReads.length === 1, 'Native read should begin');
  await p.clock.advance(6000);
  assert.ok(p.element('daily-status').textContent.startsWith('No se pudo leer el vínculo de Even App'));
  assert.equal(p.calls.requests, 0); assert.equal(p.calls.exits, 0); assert.equal(p.element('daily-connect').disabled, true);
  assert.equal(p.element('daily-exit').disabled, false); p.close();
});

test('Android off exhausts the recovery budget and releases Connect without forgetting the code', async () => {
  const p = await page(); p.element('daily-code').value = code; p.submit();
  await until(() => p.element('daily-status').textContent.includes('Reconexión automática en 1 s.'), 'First retry should be scheduled');
  const delays = [1000, 2000, 4000, 8000, 16000, ...Array<number>(19).fill(30000)];
  for (let i = 0; i < delays.length; i++) {
    const requests = p.calls.requests;
    await p.clock.advance(delays[i]);
    await until(() => p.calls.requests > requests && (i === delays.length - 1
      ? p.element('daily-status').textContent.startsWith('Reintentos automáticos agotados.')
      : p.element('daily-status').textContent.includes(`Reconexión automática en ${delays[i + 1] / 1000} s.`)), 'Retry should finish or schedule its finite successor');
  }
  assert.equal(p.calls.requests, 25); assert.equal(p.element('daily-connect').disabled, false);
  assert.equal(p.element('daily-forget').disabled, false); assert.equal(p.storage.get(PAIR_STORAGE_KEY), code);
  const requests = p.calls.requests; await p.clock.advance(3_600_000);
  assert.equal(p.calls.requests, requests); assert.equal(p.calls.exits, 0); p.close();
});

test('a channel returning after the original retry burst reconnects without a host event or new pairing', async () => {
  let online = true;
  const p = await connectedPage({ network: () => online });
  try {
    online = false;
    await p.clock.advance(5000);
    for (const delay of [1000, 2000, 4000, 8000, 16000, 30000]) {
      await until(() => p.element('daily-status').textContent.includes(`Reconexión automática en ${delay / 1000} s.`), 'Retry must be scheduled');
      await p.clock.advance(delay);
    }
    assert.match(p.element('daily-preview').textContent, /Recuperando conexion/);
    online = true;
    await p.clock.advance(30000);
    await until(() => p.element('daily-status').textContent.startsWith('HTTP firmado OK'), 'A slow check must reconnect automatically');
    assert.equal(p.storage.get(PAIR_STORAGE_KEY), code);
    assert.equal(p.calls.writes, 0); assert.equal(p.calls.starts, 1);
  } finally { p.close(); }
});

test('a temporary SDK draw failure retries the verified channel and explicit pause cancels recovery', async () => {
  const fixture = contentFixture();
  let allowed = true, sequence = 1;
  const p = await connectedPage({
    drawAllowed: () => allowed,
    content: () => ({ sequence, cards: [{ ...fixture.cards[0], version: sequence,
      fields: { ...fixture.cards[0].fields, TEXT: { access: 'ACCESSIBLE', values: [`Prueba ${sequence}`], truncated: false } } }] }),
  });
  const status = () => p.element('daily-status').textContent;
  try {
    allowed = false; sequence++;
    await p.clock.advance(1000);
    await until(() => status().includes('Pantalla de las G2 no disponible. Reconexión automática en 1 s.'), 'Draw failure must keep recovery enabled');
    assert.match(p.element('daily-preview').textContent, /Recuperando conexion/);
    allowed = true;
    await p.clock.advance(1000);
    await until(() => status().includes('versión 2'), 'The same mounted plugin must recover the signed snapshot');
    allowed = false; sequence++;
    await p.clock.advance(1000);
    await until(() => status().includes('Reconexión automática en 1 s.'), 'Second recovery must start');
    allowed = true; p.click('daily-pause');
    await until(() => !p.element('daily-connect').disabled, 'Explicit pause must persist');
    const requests = p.calls.requests;
    await p.clock.advance(60000);
    assert.equal(p.calls.requests, requests);
    assert.equal(JSON.parse(p.storage.get(PREFERENCES_STORAGE_KEY)!).auto, false);
  } finally { p.close(); }
});

test('a rejected pairing does not enter automatic retry', async () => {
  const p = await page({ network: true, challengeStatus: 403,
    storage: new Map([[PAIR_STORAGE_KEY, code], [PREFERENCES_STORAGE_KEY, '{"auto":true,"hidden":false}']]) });
  try {
    await until(() => p.element('daily-status').textContent.includes('Identidad o autorización no verificadas'), 'Auth rejection must stop the channel');
    await p.clock.advance(60000);
    assert.equal(p.calls.requests, 1);
    assert.equal(p.storage.get(PAIR_STORAGE_KEY), code);
  } finally { p.close(); }
});

test('a temporary startup draw rejection retains the loaded pairing and recovers automatically', async () => {
  let allowed = false;
  const p = await page({ network: true, drawAllowed: () => allowed,
    storage: new Map([[PAIR_STORAGE_KEY, code], [PREFERENCES_STORAGE_KEY, '{"auto":true,"hidden":false}']]) });
  try {
    await until(() => p.element('daily-status').textContent.includes('Reconexión automática en 1 s.'), 'The loaded pair must reach automatic recovery');
    assert.equal(p.element('daily-forget').disabled, false);
    allowed = true;
    await p.clock.advance(1000);
    await until(() => p.element('daily-status').textContent.startsWith('HTTP firmado OK'), 'The signed channel must resume after the SDK recovers');
    assert.equal(p.storage.get(PAIR_STORAGE_KEY), code);
    assert.equal(p.calls.writes, 0);
  } finally { p.close(); }
});

test('Forget clears only the pairing key and keeps the SDK page open without further HTTP', async () => {
  const storage = new Map([[PAIR_STORAGE_KEY, code], [PREFERENCES_STORAGE_KEY, '{"auto":false,"hidden":false}'], ['unrelated-synthetic-setting', 'preserved']]);
  const p = await page({ storage }); p.click('daily-forget');
  await until(() => p.element('daily-status').textContent.startsWith('Vínculo olvidado'), 'Native deletion should finish');
  assert.equal(storage.get(PAIR_STORAGE_KEY), ''); assert.equal(storage.get('unrelated-synthetic-setting'), 'preserved');
  assert.equal(p.element('daily-forget').disabled, true); assert.equal(p.element('daily-connect').disabled, true);
  assert.equal(p.calls.requests, 0); assert.equal(p.calls.starts, 1); assert.equal(p.calls.exits, 0); p.close();
});

test('saved explicit pause is shown as paused after a fresh open and only manual Connect resumes it', async () => {
  const storage = new Map([[PAIR_STORAGE_KEY, code], [PREFERENCES_STORAGE_KEY, '{"auto":false,"hidden":false}']]);
  const p = await page({ storage, network: true });
  try {
    assert.match(p.element('daily-preview').textContent, /Conexion pausada/);
    await p.clock.advance(60_000); assert.equal(p.calls.requests, 0);
    assert.equal(p.element('daily-connect').disabled, false);
    p.click('daily-connect');
    await until(() => p.element('daily-status').textContent.startsWith('HTTP firmado OK'), 'Manual resume must use the existing pairing');
    assert.equal(p.storage.get(PAIR_STORAGE_KEY), code);
  } finally { p.close(); }
});

test('SDK lifecycle: overlay open clears and suspends without hidden reception, then enter resumes prior intent', async () => {
  const p = await connectedPage();
  try {
    assert.match(p.element('daily-preview').textContent, /^\d{1,2}:\d{2}/);
    const draws = p.calls.draws.length;
    p.hub(4); await flush(); await flush();
    assert.match(p.element('daily-preview').textContent, /Sin conexion/, 'SDK overlay open must erase the available snapshot');
    assert.equal(p.calls.draws.length, draws, 'Overlay open must not overwrite a page currently owned by the host');
    assert.equal(p.element('daily-connect').disabled, true, 'Manual Connect is unavailable while the native overlay is open');
    const requests = p.calls.requests;
    await p.clock.advance(60_000);
    assert.equal(p.calls.requests, requests, 'A overlay-covered plugin must not keep polling');
    p.hub(5);
    await until(() => p.calls.requests > requests && p.element('daily-status').textContent.startsWith('HTTP firmado OK'), 'Overlay close must resume the existing authorized connection');
    assert.ok(p.calls.draws.length > draws, 'Overlay close must redraw after clearing the previous snapshot');
    assert.match(p.calls.draws.at(-1) ?? '', /\d{1,2}:\d{2}/);
    assert.equal(p.storage.get(PAIR_STORAGE_KEY), code);
    assert.equal(p.calls.writes, 0, 'Foreground transitions do not rewrite pairing or user preferences');
  } finally { p.close(); }
});

test('SDK lifecycle: hidden reception consent does not bypass the native overlay and resumes when it closes', async () => {
  const storage = new Map([[PAIR_STORAGE_KEY, code], [PREFERENCES_STORAGE_KEY, '{"auto":true,"hidden":true}']]);
  const p = await connectedPage({ storage });
  try {
    const requests = p.calls.requests;
    p.hub(4); await flush();
    assert.match(p.element('daily-preview').textContent, /Sin conexion/);
    await p.clock.advance(5000);
    assert.equal(p.calls.requests, requests, 'Hidden reception is not permission to draw underneath the native menu');
    await flush(); await flush();
    const draws = p.calls.draws.length;
    p.hub(5);
    await p.clock.advance(5000);
    await until(() => p.calls.draws.length > draws && /\d{1,2}:\d{2}/.test(p.calls.draws.at(-1) ?? ''), 'Overlay close must redraw the current snapshot even when its sequence is unchanged');
    assert.equal(p.storage.get(PAIR_STORAGE_KEY), code); assert.equal(p.calls.writes, 0);
  } finally { p.close(); }
});

test('SDK lifecycle: a matching Connected event before late device info wins over its stale Disconnected snapshot', async () => {
  let resolveInfo!: (info: DeviceInfo) => void;
  const sn = 'SYNTHETIC-G2-ONLY';
  const p = await connectedPage({ deviceInfo: new Promise<DeviceInfo>(resolve => { resolveInfo = resolve; }) });
  try {
    p.device({ sn, connectType: 'connected' });
    resolveInfo({ model: 'g2', sn, status: { sn, connectType: 'disconnected' } });
    await flush(); await flush();
    assert.equal(p.element('daily-device').textContent, 'G2 según Even App: conectadas', 'A newer event for the identified G2 must not be discarded before its serial is known');
    const requests = p.calls.requests;
    await p.clock.advance(5000);
    await until(() => p.calls.requests >= requests + 2, 'Stale initial device info must not strand the authorized connection');
  } finally { p.close(); }
});

test('SDK lifecycle: an early Connected event from another device does not override the identified G2 status', async () => {
  let resolveInfo!: (info: DeviceInfo) => void;
  const sn = 'SYNTHETIC-G2-ONLY';
  const p = await connectedPage({ deviceInfo: new Promise<DeviceInfo>(resolve => { resolveInfo = resolve; }) });
  try {
    p.device({ sn: 'SYNTHETIC-OTHER-DEVICE', connectType: 'connected' });
    resolveInfo({ model: 'g2', sn, status: { sn, connectType: 'disconnected' } });
    await flush(); await flush();
    assert.equal(p.element('daily-device').textContent, 'G2 según Even App: desconectadas');
    const requests = p.calls.requests;
    await p.clock.advance(60_000);
    assert.equal(p.calls.requests, requests, 'An uncorrelated device event cannot enable polling');
    assert.equal(p.element('daily-connect').disabled, true);
  } finally { p.close(); }
});

test('SDK lifecycle: a late preference write cannot resume hidden reception after overlay open revoked it', async () => {
  let finishWrite!: (ok: boolean) => void;
  const storage = new Map([[PAIR_STORAGE_KEY, code], [PREFERENCES_STORAGE_KEY, '{"auto":true,"hidden":true}']]);
  const p = await connectedPage({ storage, pendingPreferenceWrite: new Promise<boolean>(resolve => { finishWrite = resolve; }) });
  try {
    p.element('daily-hidden').checked = false;
    p.element('daily-hidden').dispatchEvent(new Event('change'));
    await until(() => p.calls.writes === 1, 'Updated hidden reception preference must be in flight');
    p.hub(4); await flush();
    finishWrite(true); await flush(); await flush();
    const requests = p.calls.requests;
    await p.clock.advance(60_000);
    assert.equal(p.calls.requests, requests, 'Preference completion cannot bypass an open overlay');
    assert.equal(p.element('daily-connect').disabled, true);
    assert.equal(JSON.parse(storage.get(PREFERENCES_STORAGE_KEY)!).hidden, false);
    p.hub(5);
    await until(() => p.calls.requests > requests && p.element('daily-status').textContent.startsWith('HTTP firmado OK'), 'Overlay close can resume after the saved preference completes');
  } finally { p.close(); }
});

const shutdownCases: { name: string; options: Options; timeout?: boolean }[] = [
  { name: 'cancelled', options: { shutdown: false } },
  { name: 'rejected', options: { rejectShutdown: true } },
  { name: 'accepted without SYSTEM_EXIT', options: { shutdown: true } },
  { name: 'timed out', options: { shutdown: new Promise<boolean>(() => {}) }, timeout: true },
];
for (const trigger of ['button', 'double click'] as const) for (const scenario of shutdownCases) {
  test(`SDK lifecycle: ${trigger} shutdown(1) ${scenario.name} retains a resumable page until confirmed exit`, async () => {
    const p = await connectedPage(scenario.options);
    try {
      if (trigger === 'button') p.click('daily-exit'); else p.hub(3);
      await flush(); await flush();
      if (scenario.timeout) await p.clock.advance(6000);
      assert.deepEqual(p.calls.exitModes, [1]);
      assert.equal(p.storage.get(PAIR_STORAGE_KEY), code, 'A shutdown request must preserve the saved pairing');
      assert.ok(p.listeners.hub.size > 0, 'Completion of the interactive shutdown request is not a confirmed SYSTEM_EXIT');
      p.hub(4); await flush(); await flush();
      const requests = p.calls.requests;
      await p.clock.advance(10_000);
      assert.equal(p.calls.requests, requests, 'Overlay open without hidden reception must pause polling until overlay closes');
      p.hub(5);
      await until(() => p.calls.requests > requests && p.element('daily-status').textContent.startsWith('HTTP firmado OK'), 'Cancelling or returning from the foreground layer must allow reconnection without recopying');
      assert.equal(p.element('daily-forget').disabled, false);
      assert.equal(p.calls.navigations, 0);
    } finally { p.close(); }
  });
}

test('SDK lifecycle: repeated exit gestures cannot duplicate an in-flight interactive shutdown request', async () => {
  let finishShutdown!: (result: boolean) => void;
  const p = await connectedPage({ shutdown: new Promise<boolean>(resolve => { finishShutdown = resolve; }) });
  try {
    p.click('daily-exit'); p.hub(3); p.hub(3);
    assert.equal(p.calls.exits, 1, 'One pending foreground-layer request is sufficient');
    assert.deepEqual(p.calls.exitModes, [1]);
    finishShutdown(false); await flush(); await flush();
    assert.ok(p.listeners.hub.size > 0, 'Cancellation of the single request must keep the page live');
  } finally { p.close(); }
});

test('SDK lifecycle: explicit pause stays paused across overlay close and still allows manual Connect', async () => {
  const p = await connectedPage();
  try {
    p.click('daily-pause');
    await until(() => !p.element('daily-connect').disabled, 'Explicit pause preference must finish');
    const requests = p.calls.requests;
    p.hub(4); await flush(); p.hub(5);
    await p.clock.advance(60_000);
    assert.equal(p.calls.requests, requests, 'Overlay close cannot override an explicit pause');
    assert.equal(JSON.parse(p.storage.get(PREFERENCES_STORAGE_KEY)!).auto, false);
    assert.equal(p.storage.get(PAIR_STORAGE_KEY), code);
    p.click('daily-connect');
    await until(() => p.calls.requests > requests && p.element('daily-status').textContent.startsWith('HTTP firmado OK'), 'Only manual Connect should rearm a paused plugin');
  } finally { p.close(); }
});

test('SDK lifecycle: confirmed SYSTEM_EXIT releases callbacks and cannot restart HTTP on later foreground events', async () => {
  let completeShutdown!: (result: boolean) => void;
  const p = await connectedPage({ shutdown: new Promise<boolean>(resolve => { completeShutdown = resolve; }) });
  try {
    p.click('daily-exit'); p.hub(7);
    const requests = p.calls.requests, writes = p.calls.writes;
    assert.equal(p.listeners.hub.size, 0); assert.equal(p.listeners.launch.size, 0); assert.equal(p.listeners.device.size, 0);
    assert.equal(p.element('daily-connect').disabled, true); assert.equal(p.element('daily-exit').disabled, true);
    completeShutdown(true); await flush();
    p.hub(5); p.launch('glassesMenu');
    const shown = new Event('pageshow'); Object.defineProperty(shown, 'persisted', { value: true }); p.window.dispatchEvent(shown);
    p.document.dispatchEvent(new Event('visibilitychange'));
    await p.clock.advance(60_000);
    assert.equal(p.calls.requests, requests, 'Confirmed exit and late native completion cannot resurrect HTTP');
    assert.equal(p.calls.writes, writes, 'Final cleanup does not rewrite preferences');
    assert.equal(p.storage.get(PAIR_STORAGE_KEY), code);
  } finally { p.close(); }
});

test('SDK drawing guard: overlay close while known disconnected preserves intent until a later Connected event', async () => {
  let resolveInfo!: (info: DeviceInfo) => void;
  let allowed = true;
  const sn = 'SYNTHETIC-G2-ONLY';
  const p = await connectedPage({ deviceInfo: new Promise<DeviceInfo>(resolve => { resolveInfo = resolve; }), drawAllowed: () => allowed });
  try {
    allowed = false;
    resolveInfo({ model: 'g2', sn, status: { sn, connectType: 'disconnected' } });
    await flush(); await flush();
    assert.equal(p.element('daily-device').textContent, 'G2 según Even App: desconectadas');
    const draws = p.calls.draws.length, requests = p.calls.requests;
    p.hub(5); await flush(); await flush();
    assert.equal(p.calls.draws.length, draws, 'A disconnected G2 cannot accept a foreground redraw');
    assert.equal(p.calls.requests, requests);
    assert.equal(p.storage.get(PAIR_STORAGE_KEY), code);
    allowed = true; p.device({ sn, connectType: 'connected' });
    await until(() => p.calls.requests > requests && p.element('daily-status').textContent.startsWith('HTTP firmado OK'), 'The later Connected event must resume prior intent without a terminal SDK failure');
  } finally { p.close(); }
});

test('SDK drawing guard: a stored pair finishing its initial read under an overlay waits without drawing or polling', async () => {
  let finishRead!: (value: string) => void;
  let allowed = true;
  const storage = new Map([[PAIR_STORAGE_KEY, code], [PREFERENCES_STORAGE_KEY, '{"auto":true,"hidden":false}']]);
  const p = await page({ storage, network: true, pendingRead: new Promise<string>(resolve => { finishRead = resolve; }), drawAllowed: () => allowed });
  try {
    await until(() => p.listeners.hub.size > 0 && p.calls.storedReads.includes(PAIR_STORAGE_KEY), 'SDK events must be registered while the pair read is pending');
    p.hub(4); allowed = false;
    const draws = p.calls.draws.length;
    finishRead(code);
    await until(() => !p.element('daily-save').disabled, 'The valid native pair and preferences must finish loading');
    assert.equal(p.calls.draws.length, draws, 'Completing storage under an overlay cannot overwrite the host page');
    assert.equal(p.calls.requests, 0, 'Stored automatic intent must wait for the foreground guard');
    assert.equal(p.element('daily-forget').disabled, false, 'A skipped startup draw must not discard a valid loaded pair');
    assert.equal(storage.get(PAIR_STORAGE_KEY), code);
    allowed = true; p.hub(5);
    await until(() => p.element('daily-status').textContent.startsWith('HTTP firmado OK'), 'Overlay close must connect using the pair already loaded');
  } finally { p.close(); }
});

test('SDK drawing guard: document visibility after overlay open never draws over the host page', async () => {
  let allowed = true;
  const p = await connectedPage({ drawAllowed: () => allowed });
  try {
    p.hub(4); allowed = false;
    const draws = p.calls.draws.length, requests = p.calls.requests;
    p.document.hidden = true; p.document.dispatchEvent(new Event('visibilitychange'));
    await flush(); await flush();
    assert.equal(p.calls.draws.length, draws, 'A later document hide must respect the prior SDK overlay open');
    assert.match(p.element('daily-preview').textContent, /Sin conexion/);
    await p.clock.advance(60_000); assert.equal(p.calls.requests, requests);
    p.document.hidden = false; p.document.dispatchEvent(new Event('visibilitychange'));
    await flush(); assert.equal(p.calls.requests, requests, 'Document visibility alone cannot override SDK an open overlay');
    allowed = true; p.hub(5);
    await until(() => p.calls.requests > requests && p.element('daily-status').textContent.startsWith('HTTP firmado OK'), 'A real overlay close must remain resumable');
  } finally { p.close(); }
});

for (const clearAccepted of [true, false]) {
  test(`hiding without background consent requests a native clear and resumes if the clear is ${clearAccepted ? 'accepted' : 'rejected'}`, async () => {
    const { cards: [sample] } = contentFixture();
    let sequence = 1, allowed = true;
    const p = await connectedPage({
      drawAllowed: () => allowed,
      content: () => ({ sequence, cards: [{ ...sample, version: sequence, fields: {
        ...sample.fields, TITLE: { access: 'ACCESSIBLE', values: [`AVISO SINTÉTICO ${sequence}`], truncated: false },
      } }] }),
      presentation: () => ({ pin: sample.id, bubble: null, queued: 0, arrival: 0 }),
    });
    try {
      const preview = () => p.element('daily-preview').textContent;
      const status = () => p.element('daily-status').textContent;
      assert.match(preview(), /AVISO SINTÉTICO 1/);
      assert.match(p.calls.draws.at(-1) ?? '', /AVISO SINTÉTICO 1/);
      const requests = p.calls.requests, draws = p.calls.draws.length;
      allowed = clearAccepted;
      p.document.hidden = true;
      p.document.dispatchEvent(new Event('visibilitychange'));
      await until(() => p.calls.draws.length > draws, 'The previous native card must be replaced by a content-free frame');
      assert.doesNotMatch(preview(), /AVISO SINTÉTICO/);
      assert.doesNotMatch(p.calls.draws.at(-1) ?? '', /AVISO SINTÉTICO/);
      if (!clearAccepted) await until(() => /no confirmó la limpieza/.test(status()), 'A rejection must be reported without losing the session');
      await p.clock.advance(30_000);
      assert.equal(p.calls.requests, requests);
      assert.equal(p.calls.draws.length, draws + 1);
      sequence = 2;
      allowed = true;
      p.document.hidden = false;
      p.document.dispatchEvent(new Event('visibilitychange'));
      await until(() => status().includes('versión 2') && /AVISO SINTÉTICO 2/.test(preview()), 'Foreground must fetch and draw the current revision');
      assert.equal(p.storage.get(PAIR_STORAGE_KEY), code);
      assert.equal(p.calls.writes, 0);
    } finally { p.close(); }
  });
}

// ---- Phase 18.7: recovery and reconnection (synthetic; the real phone, BLE and Even App are not involved) ----
// A single polling loop makes exactly two requests (challenge + snapshot) per idle cycle of five seconds; a duplicated
// loop after a recovery would double that count, so the idle cadence is the deterministic witness used below.
async function assertSingleIdleLoop(p: Awaited<ReturnType<typeof page>>, message: string) {
  await p.clock.advance(5000);
  const idle = p.calls.requests;
  await p.clock.advance(4999);
  assert.equal(p.calls.requests, idle, `${message}: no request before the five-second idle cadence`);
  await p.clock.advance(1);
  await until(() => p.calls.requests >= idle + 2, `${message}: the next idle poll must run`);
  await flush(); await flush();
  assert.equal(p.calls.requests, idle + 2, `${message}: exactly one polling loop`);
}

test('18.7: repeated outages and recoveries keep one polling loop, the pairing and the SDK page', async () => {
  let online = true;
  const p = await connectedPage({ network: () => online });
  const status = () => p.element('daily-status').textContent;
  try {
    for (let cycle = 1; cycle <= 3; cycle++) {
      online = false;
      await p.clock.advance(5000);
      await until(() => status().includes('Reconexión automática en 1 s.'), `Outage ${cycle} must schedule a bounded retry`);
      assert.match(p.element('daily-preview').textContent, /Recuperando conexion/);
      online = true;
      await p.clock.advance(1000);
      await until(() => status().startsWith('HTTP firmado OK'), `Recovery ${cycle} must reconnect without user action`);
    }
    await assertSingleIdleLoop(p, 'After three recoveries');
    assert.equal(p.storage.get(PAIR_STORAGE_KEY), code);
    assert.equal(p.calls.writes, 0); assert.equal(p.calls.starts, 1); assert.equal(p.calls.exits, 0);
  } finally { p.close(); }
});

test('18.7: a repeated Connect after a pause starts a single polling loop', async () => {
  const p = await connectedPage();
  try {
    p.click('daily-pause');
    await until(() => !p.element('daily-connect').disabled, 'Pause must persist and release Connect');
    const paused = p.calls.requests;
    await p.clock.advance(30_000);
    assert.equal(p.calls.requests, paused, 'A paused session never polls');
    // Two activations in the same turn (double tap, or a tap racing a host resume) must not fork the loop.
    p.element('daily-connect').dispatchEvent(new Event('click'));
    p.element('daily-connect').dispatchEvent(new Event('click'));
    await until(() => p.element('daily-status').textContent.startsWith('HTTP firmado OK'), 'Manual Connect resumes the session');
    await assertSingleIdleLoop(p, 'After a double Connect');
  } finally { p.close(); }
});

test('18.7: an outage during an active timer never leaves a stale countdown and recovery shows the fresh one', async () => {
  const { cards: [sample] } = contextFixture();
  let sequence = 1, remaining = 40, online = true;
  const p = await connectedPage({
    network: () => online,
    content: () => ({ sequence, cards: [{ ...sample, version: sequence }] }),
    presentation: () => ({ pin: sample.id, primary: sample.id, pages: [sample.id], mode: 'pinned',
      bubble: null, arrival: 0, queued: 0, phoneBattery: null, contexts: [{ id: sample.id, version: sequence,
        template: 'TIMER', state: 'TIMER_ACTIVE', clockTtlMs: 4000, fields: { REMAINING_SECONDS: String(remaining) } }] }),
  });
  try {
    assert.match(p.element('daily-preview').textContent, /Restan 0:40/);
    online = false;
    await p.clock.advance(1000);
    await until(() => p.element('daily-status').textContent.includes('Reconexión automática en 1 s.'), 'Outage must start recovery');
    assert.doesNotMatch(p.element('daily-preview').textContent, /Restan/, 'Content is cleared during the outage');
    const outageDraws = p.calls.draws.length;
    online = true; sequence = 2; remaining = 25;
    await p.clock.advance(1000);
    await until(() => p.element('daily-status').textContent.includes('versión 2 aceptada'), 'Recovered timer snapshot');
    assert.match(p.element('daily-preview').textContent, /Restan 0:25/);
    assert.ok(p.calls.draws.slice(outageDraws).every(draw => !draw.includes('0:40')), 'The old countdown is never redrawn after recovery');
  } finally { p.close(); }
});

// ---- Phase 18.8: brightness entrance, the only microanimation the SDK can draw cheaply ----
type Body = Region & { textColor?: number };
const body = (layout: Region[]) => layout.find(region => region.containerID === 2) as Body;
const raises = (p: Awaited<ReturnType<typeof page>>, from = 0) =>
  p.calls.upgrades.slice(from).filter(item => item.containerID === 2 && item.textColor !== undefined);

test('18.8: Other: a new card fades in over four brightness steps and ends on exactly the same authorised content', async () => {
  const fixture = contentFixture();
  let cards: unknown[] = [];
  const p = await connectedPage({ content: () => ({ sequence: cards.length ? 2 : 1, cards }) });
  try {
    const layouts = p.calls.layouts.length, upgrades = p.calls.upgrades.length;
    cards = [{ ...fixture.cards[0], version: 2 }];
    await p.clock.advance(5000);
    await until(() => raises(p, upgrades).length === 3, 'The fade must finish with three brightness writes');
    const rebuilt = p.calls.layouts.slice(layouts).at(-1)!;
    assert.equal(body(rebuilt).textColor, 1, 'The new card is rebuilt at the lowest brightness');
    assert.deepEqual(raises(p, upgrades).map(item => item.textColor), [2, 3, 4]);
    for (const raise of raises(p, upgrades)) assert.equal(raise.content, body(rebuilt).content, 'Every step repeats exactly the current content');
  } finally { p.close(); }
});

test('18.8: countdown ticks never animate; only the state change does', async () => {
  const { cards: [sample] } = contextFixture();
  let sequence = 1, state = 'REST_ACTIVE';
  const p = await connectedPage({
    content: () => ({ sequence, cards: [{ ...sample, version: sequence }] }),
    presentation: () => ({ pin: sample.id, primary: sample.id, pages: [sample.id], mode: 'pinned', bubble: null, arrival: 0, queued: 0,
      phoneBattery: null, contexts: [{ id: sample.id, version: sequence, template: 'REST', state, clockTtlMs: 6000,
        fields: state === 'REST_ACTIVE' ? { REMAINING_SECONDS: String(40 - sequence) } : {} }] }),
  });
  try {
    const upgrades = p.calls.upgrades.length;
    for (sequence = 2; sequence <= 4; sequence++) {
      await p.clock.advance(1000);
      await until(() => p.element('daily-status').textContent.includes(`versión ${sequence} aceptada`), 'Accepted tick');
    }
    assert.equal(raises(p, upgrades).length, 0, 'Three countdown ticks: no entrance');
    state = 'REST_ENDED'; sequence = 5;
    await p.clock.advance(1000);
    await until(() => raises(p, upgrades).length === 3, 'The end of the rest is a state change and fades in once');
    await p.clock.advance(1000); await flush();
    assert.equal(raises(p, upgrades).length, 3, 'and does not repeat');
  } finally { p.close(); }
});

test('18.8: reduced motion and the first paint after (re)connection draw the final state at once', async () => {
  const fixture = contentFixture();
  let cards: unknown[] = [];
  const p = await connectedPage({ content: () => ({ sequence: cards.length ? 2 : 1, cards }) });
  try {
    p.element('daily-motion').checked = true;
    p.element('daily-motion').dispatchEvent(new Event('change'));
    const layouts = p.calls.layouts.length, upgrades = p.calls.upgrades.length;
    cards = [{ ...fixture.cards[0], version: 2 }];
    await p.clock.advance(5000);
    await until(() => p.element('daily-status').textContent.includes('versión 2'), 'Card accepted');
    await flush();
    assert.equal(body(p.calls.layouts.slice(layouts).at(-1)!).textColor, 4);
    assert.equal(raises(p, upgrades).length, 0);
    assert.equal(p.storage.get(PREFERENCES_STORAGE_KEY), '{"auto":true,"hidden":false}', 'reception preferences untouched');
  } finally { p.close(); }
  const fresh = await connectedPage({ content: () => ({ sequence: 1, cards: [{ ...fixture.cards[0], version: 1 }] }) });
  try {
    assert.equal(body(fresh.calls.layouts.at(-1)!).textColor, 4, 'first paint has no entrance');
    assert.equal(raises(fresh).length, 0);
  } finally { fresh.close(); }
});

test('18.8: a failed or interrupted entrance never leaves a dim or stale HUD', async () => {
  const fixture = contentFixture();
  let cards: unknown[] = [], online = true, failRaise = false;
  const p = await connectedPage({ network: () => online, content: () => ({ sequence: cards.length, cards }),
    drawAllowed: () => !failRaise });
  try {
    cards = [{ ...fixture.cards[0], version: 1 }];
    failRaise = true;
    await p.clock.advance(5000);
    await until(() => p.element('daily-status').textContent.includes('Reconexión automática'), 'A failed brightness write is a draw failure');
    failRaise = false;
    online = false;
    await p.clock.advance(1000);
    await until(() => p.element('daily-preview').textContent.includes('Recuperando conexion'), 'Outage during recovery');
    online = true;
    const layouts = p.calls.layouts.length;
    cards = [{ ...fixture.cards[0], version: 2,
      fields: { ...fixture.cards[0].fields, TEXT: { access: 'ACCESSIBLE', values: ['Texto vigente'], truncated: false } } }];
    await p.clock.advance(2000);
    await until(() => p.element('daily-status').textContent.startsWith('HTTP firmado OK') &&
      p.calls.layouts.length > layouts, 'Recovery repaints');
    await flush();
    const last = body(p.calls.layouts.at(-1)!);
    const finalBrightness = p.calls.upgrades.filter(item => item.containerID === 2 && item.textColor !== undefined).at(-1)?.textColor;
    assert.ok(last.textColor === 4 || finalBrightness === 4, 'the HUD ends at full brightness');
    assert.match(last.content, /Texto vigente/u, 'the recovered HUD shows the current version, not the interrupted one');
  } finally { p.close(); }
});

test('18.8: pausing while the entrance step is pending cancels it; nothing is painted after the pause', async () => {
  const fixture = contentFixture();
  let cards: unknown[] = [], hold = false, release!: (ok: boolean) => void;
  const pending = new Promise<boolean>(resolve => { release = resolve; });
  let seen = 0, ref: Awaited<ReturnType<typeof page>> | undefined;
  // Hold only the brightness write: the rebuild and plain text writes go through.
  const p = ref = await connectedPage({ content: () => ({ sequence: cards.length ? 2 : 1, cards }),
    drawAllowed: () => {
      const list = ref?.calls.upgrades ?? [], fresh = list.length > seen && list.at(-1)!.textColor !== undefined;
      seen = list.length;
      return hold && fresh ? pending : true;
    } });
  try {
    const upgrades = p.calls.upgrades.length;
    cards = [{ ...fixture.cards[0], version: 2 }];
    hold = true;
    await p.clock.advance(5000);
    await until(() => raises(p, upgrades).length === 1, 'The brightness step is in flight');
    p.click('daily-pause');
    release(true); hold = false;
    await flush(); await flush();
    await until(() => !p.element('daily-connect').disabled, 'Pause persisted');
    const after = { upgrades: p.calls.upgrades.length, layouts: p.calls.layouts.length, requests: p.calls.requests };
    await p.clock.advance(30_000);
    assert.equal(raises(p, after.upgrades).length, 0, 'no late entrance step after the pause');
    assert.equal(p.calls.requests, after.requests, 'a paused session never polls');
  } finally { p.close(); }
});

test('18.8: Other: a tap to the next pinned app slides the card in from the right and ends on the final text', async () => {
  const { cards: [sample] } = contentFixture();
  const one = { ...sample, id: 'n-001', source: 'org.example.maps' };
  const two = { ...sample, id: 'n-002', source: 'org.example.hevy' };
  const p = await connectedPage({ content: () => ({ sequence: 1, cards: [one, two] }),
    presentation: () => ({ mode: 'pinned', pages: [one.id, two.id], pin: one.id, primary: one.id, phoneBattery: null, bubble: null, arrival: 0, queued: 0 }) });
  try {
    const layouts = p.calls.layouts.length, upgrades = p.calls.upgrades.length;
    p.hub(0);
    await until(() => raises(p, upgrades).length === 3, 'The slide must finish');
    const rebuilt = body(p.calls.layouts.slice(layouts).at(-1)!);
    const steps = [rebuilt, ...raises(p, upgrades)];
    const indent = (text: string) => text.split(String.fromCharCode(10)).filter(Boolean).map(line => line.length - line.trimStart().length);
    assert.deepEqual(steps.map(step => Math.min(...indent(step.content))), [6, 3, 1, 0], 'the text moves from the right to its place');
    assert.deepEqual(steps.map(step => step.textColor), [1, 2, 3, 4], 'and brightens at the same time');
    assert.match(p.element('daily-preview').textContent, /hevy/);
    assert.equal(steps.at(-1)!.content.trimStart(), steps.at(-1)!.content, 'the last step is the final frame');
  } finally { p.close(); }
});

// ---- 19E.4 (D18 Q1): demo mode ----
const unpairedPage = (options: Options = {}) => page({ network: true, ...options });
// The phone preview shows the whole current frame (header included), while the G2 may receive only the changed region.
const previewOf = (p: Awaited<ReturnType<typeof page>>) => p.element('daily-preview').textContent;
const tap = 0, doubleTap = 3, swipeDown = 2;

test('19E.4 demo: offered only without a link, marked DEMO on the G2 and the phone, no network and no storage', async () => {
  const p = await unpairedPage();
  const demo = p.element('daily-demo');
  assert.equal(demo.hidden, false); assert.equal(demo.disabled, false);
  assert.equal(p.element('daily-demo-badge').hidden, true);
  const writes = p.calls.writes, reads = p.calls.storedReads.length, before = p.calls.draws.length;
  p.click('daily-demo'); await flush();
  assert.equal(demo.hidden, true);
  for (const id of ['daily-demo-next', 'daily-demo-exit', 'daily-demo-badge', 'daily-demo-note']) assert.equal(p.element(id).hidden, false, id);
  assert.match(p.element('daily-demo-badge').textContent, /^DEMO 1\/8: /);
  assert.match(p.element('daily-demo-note').textContent || 'github.com/JuegaconCoda/GlanceNative', /github\.com\/JuegaconCoda\/GlanceNative/);
  assert.match(p.element('daily-next').textContent, /Demostración en curso/);
  const seen = new Set<string>();
  for (let step = 0; step < 9; step++) {
    await until(() => p.calls.draws.length > before, 'demo drawn');
    // A change may upgrade only the body region; the last full rebuild carries the header with DEMO.
    assert.match(p.calls.layouts.at(-1)!.map(region => region.content).join('\n'), /DEMO/, 'every demo screen says DEMO');
    assert.match(p.element('daily-preview').textContent, /DEMO/, 'and so does the phone preview');
    seen.add(p.element('daily-demo-badge').textContent.split(':')[0]);
    p.hub(tap); await flush(); await flush();
  }
  assert.deepEqual([...seen].sort(), ['DEMO 1/8', 'DEMO 2/8', 'DEMO 3/8', 'DEMO 4/8', 'DEMO 5/8', 'DEMO 6/8', 'DEMO 7/8', 'DEMO 8/8']);
  const all = p.calls.draws.slice(before).join('\n');
  for (const text of ['DEMO · Mensajes', 'Nuevo aviso autorizado', 'Laura', 'Rotonda', 'Toma la salida', 'Restan 0:', 'Autobús', 'DEMO · Notas',
    'DEMO · Agenda', 'GLANCENATIVE · DEMO', 'github.com/JuegaconCoda/GlanceNative']) assert.ok(all.includes(text), text);
  assert.equal(p.calls.requests, 0, 'the demo never opens a connection');
  assert.equal(p.calls.writes, writes, 'the demo never writes storage');
  assert.equal(p.calls.storedReads.length, reads, 'nor reads it');
  p.click('daily-demo-exit'); await flush(); await flush();
  assert.equal(p.element('daily-demo-badge').hidden, true); assert.equal(demo.hidden, false);
  assert.match(p.calls.draws.at(-1)!, /Vincula este movil/);
  assert.doesNotMatch(p.calls.draws.at(-1)!, /DEMO/);
  assert.equal(p.calls.requests, 0); assert.equal(p.calls.writes, writes);
});

test('19E.4 demo: never offered with a saved link', async () => {
  const p = await connectedPage();
  assert.equal(p.element('daily-demo').hidden, true);
  assert.equal(p.element('daily-demo').disabled, true);
  assert.equal(p.element('daily-demo-badge').hidden, true);
});

test('19E.4 demo: pairing closes it and the real link starts with nothing of the demo', async () => {
  const p = await unpairedPage();
  p.click('daily-demo'); await flush();
  p.hub(tap); await flush(); p.hub(tap); await flush();
  assert.equal(p.element('daily-demo-badge').hidden, false);
  p.element('daily-code').value = code; p.submit();
  assert.equal(p.element('daily-demo-badge').hidden, true, 'pairing ends the demo at once');
  await until(() => p.element('daily-status').textContent.startsWith('HTTP firmado OK'), 'the real link connects');
  const after = p.calls.draws.at(-1)!;
  assert.doesNotMatch(after, /DEMO|Laura|Rotonda/);
  assert.equal(p.element('daily-demo').hidden, true);
  // A tap now belongs to the real link only.
  p.hub(tap); await flush();
  assert.doesNotMatch(p.calls.draws.at(-1)!, /DEMO/);
});

test('19E.4 demo: double tap still opens the system exit dialog; the menu and a hidden page close the demo', async () => {
  const p = await unpairedPage();
  p.click('daily-demo'); await flush();
  p.hub(doubleTap); await flush();
  assert.deepEqual(p.calls.exitModes, [1]);
  p.hub(4); await flush();
  assert.equal(p.element('daily-demo-badge').hidden, true, 'the native menu closes the demo');
  p.hub(5); await flush(); await flush();
  assert.doesNotMatch(p.calls.draws.at(-1)!, /DEMO/);
  p.click('daily-demo'); await flush();
  p.document.hidden = true; p.document.dispatchEvent(new Event('visibilitychange')); await flush();
  assert.equal(p.element('daily-demo-badge').hidden, true, 'a hidden page closes the demo');
});

test('19E.4 demo: English, a live rest countdown, and swipes page the pinned card', async () => {
  const p = await unpairedPage({ navigatorLanguage: 'en-US' });
  p.click('daily-demo'); await flush();
  await until(() => /DEMO · Messages/.test(previewOf(p)), 'English demo');
  for (let step = 0; step < 4; step++) { p.hub(tap); await flush(); await flush(); }
  await until(() => /0:45 left/.test(previewOf(p)), 'rest scene');
  await p.clock.advance(1000);
  await until(() => p.calls.draws.some(text => text.includes('0:44 left')), 'the countdown moves every second');
  p.hub(tap); await flush(); await flush(); p.hub(tap); await flush(); await flush();
  await until(() => /DEMO · Notes/.test(previewOf(p)), 'pinned scene');
  const before = p.calls.draws.length;
  p.hub(swipeDown); await flush(); await flush();
  await until(() => p.calls.draws.length > before, 'swipe pages');
  assert.match(previewOf(p), /2\/2  Swipe/);
  p.hub(tap); await flush(); await flush();
  await until(() => /DEMO · Calendar/.test(previewOf(p)), 'tap turns to the second pinned card');
  assert.equal(p.calls.requests, 0);
});

test('19E.4 demo: once closed mid-countdown (menu, hidden page, G2 off or pairing) nothing of it is drawn again', async () => {
  const sn = 'synthetic-g2';
  const closers: [string, (p: Awaited<ReturnType<typeof unpairedPage>>) => void][] = [
    ['menu', p => p.hub(4)],
    ['hidden page', p => { p.document.hidden = true; p.document.dispatchEvent(new Event('visibilitychange')); }],
    ['G2 off', p => p.device({ sn, connectType: 'disconnected' })],
    ['pairing', p => { p.element('daily-code').value = code; p.submit(); }],
  ];
  for (const [name, close] of closers) {
    const p = await unpairedPage({ deviceInfo: { model: 'g2', sn, status: { sn, connectType: 'connected' } } });
    p.click('daily-demo'); await flush();
    for (let step = 0; step < 4; step++) { p.hub(tap); await flush(); await flush(); }
    await until(() => /Restan 0:45/.test(previewOf(p)), `${name}: rest scene`);
    close(p); await flush(); await flush();
    assert.equal(p.element('daily-demo-badge').hidden, true, `${name} closes the demo`);
    const drawn = p.calls.draws.length;
    await p.clock.advance(5000); await flush();
    assert.ok(!p.calls.draws.slice(drawn).some(text => /DEMO|Restan/.test(text)), `${name}: the countdown never paints again`);
  }
});

test('19E.4 demo: the header clock follows the minute on a scene without a countdown', async () => {
  const p = await unpairedPage();
  p.click('daily-demo'); await flush();
  await until(() => p.calls.draws.length > 0 && /DEMO/.test(previewOf(p)), 'first scene');
  const drawn = p.calls.draws.length, before = previewOf(p).match(/\d{1,2}:\d{2}/)?.[0];
  await p.clock.advance(61_000); await flush(); await flush();
  assert.ok(p.calls.draws.length > drawn, 'the clock is redrawn within a minute');
  assert.match(previewOf(p), /DEMO/);
  const after = previewOf(p).match(/\d{1,2}:\d{2}/)?.[0];
  assert.ok(before && after && before !== after, `the header shows the new minute (${before} → ${after})`);
});
