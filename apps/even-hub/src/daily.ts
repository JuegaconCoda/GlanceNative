// SPDX-License-Identifier: GPL-3.0-only
import { waitForEvenAppBridge, CreateStartUpPageContainer, RebuildPageContainer, TextContainerProperty, TextContainerUpgrade, ImageContainerProperty, ImageRawDataUpdate, ImageRawDataUpdateResult, OsEventTypeList, DeviceModel, DeviceConnectType, type DeviceStatus } from '@evenrealities/even_hub_sdk';
import { initializePage, startupFailureMessage } from './page-startup';
import { inputType } from './gestures';
import { DurablePair, loadPair, savePair, forgetPair, PREFERENCES_STORAGE_KEY } from './durable-pair';
import { DurableClient, DurableFailure, DurableRetryBudget, DurableAnchor, type DailyEnvelope } from './durable-client';
import { DailyHudReceiver, OFFICIAL_GLASSES_ADDRESS, hasHudPin, hudContainers, hudMotion, hudMotionSteps, statusFrame, untilNextMinute,
  type HudDetail, type HudFrame, type HudMotionIntent, type HudStep } from './daily-hud';
import { HudBatteries, batteryPixels, batterySignature, hudBattery } from './hud-battery';
import { contextIconPixels, hudContextIcon, hudPin, pinPixels } from './hud-icons';
import { hasPlacement, placeHud } from './hud-placement';
import { contextualView } from './context-hud';
import { parseContentSnapshot } from './content-sync-model';
import { HudCadence, timeSensitiveHud } from './hud-cadence';
import { parseDailyPreferences, serializeDailyPreferences } from './daily-preferences';
import { drawingTraceText, snapshotTraceText } from './daily-trace';
import { currentEnvironment, detectLocale, parseStoredEnvironment, serializeEnvironment, setEnvironment, t, type PresentationEnvironment } from './i18n';
import { localizePage } from './page-text';
import { DemoPlayer } from './demo';
import type { StringKey } from './strings';
import './daily.css';

const densityKey = 'com.glancenative.hub.durable-density.v1';
// 18.8: own key, like the density, so the strict reception preferences format is untouched and older plugins ignore it.
// Derived from the preferences key.
const motionKey = PREFERENCES_STORAGE_KEY.replace(/\.durable-preferences\.v1$/u, '.durable-motion.v1');
// 19E.1: last language and 12/24 h setting received from Android (protocol 13), own key like the motion.
const environmentKey = PREFERENCES_STORAGE_KEY.replace(/\.durable-preferences\.v1$/u, '.durable-locale.v1');
const webViewLanguage = () => typeof navigator === 'undefined' ? undefined : navigator.language;
// Until Android says otherwise: the detection order of i18n.ts (no stored value yet at this point) and the 0.9.x clock.
setEnvironment({ locale: detectLocale(undefined, undefined, webViewLanguage()) });
let environmentSource: 'detected' | 'stored' | 'android' = 'detected';
// 19E.3: every language change after start-up (stored value, device locale, Android) re-renders the page texts. The
// glasses follow on their next drawing (refreshHud or the poll).
function relocalize(): void {
  const { locale } = currentEnvironment();
  document.documentElement.lang = locale;
  document.title = t('page.title');
  localizePage(document, t);
  for (const [target, message] of spoken) setText(target, message());
  status.title = launchSource === 'glassesMenu' ? t('launch.glasses') : launchSource === 'appMenu' ? t('launch.app') : '';
  controls();
}
function environment(next: Parameters<typeof setEnvironment>[0]): boolean {
  const before = currentEnvironment().locale, changed = setEnvironment(next);
  if (currentEnvironment().locale !== before) relocalize();
  return changed;
}
let environmentWritten = '';
let environmentWrites = Promise.resolve();
/** Applies the environment of a verified response; returns true when the HUD must be redrawn. */
function adoptEnvironment(presentation?: { locale?: PresentationEnvironment['locale']; clock?: PresentationEnvironment['clock'] }): boolean {
  if (!presentation?.locale || !presentation.clock) {
    // Android 0.9.x (protocol 12 or older, including the protocol 1 answer while stepping down): keep the language,
    // the clock goes back to the WebView format at once, even if a stored 0.9.3 clock was restored at start.
    return environment({ locale: currentEnvironment().locale });
  }
  const next = { locale: presentation.locale, clock: presentation.clock };
  environmentSource = 'android';
  const changed = environment(next), raw = serializeEnvironment(next);
  if (raw !== environmentWritten && bridge && !simulator && !disposed) {
    environmentWritten = raw;
    environmentWrites = environmentWrites.then(async () => { if (environmentWritten === raw) await bounded(bridge.setLocalStorage(environmentKey, raw)); }).catch(() => {});
  }
  return changed;
}
function restoreEnvironment(): void {
  void bounded(bridge.getLocalStorage(environmentKey)).then(value => {
    const stored = parseStoredEnvironment(value);
    if (disposed || !stored || environmentSource === 'android') return;
    environmentSource = 'stored'; environmentWritten = value;
    if (environment(stored)) refreshHud();
  }).catch(() => {});
}

const element = <T extends HTMLElement>(id: string) => document.getElementById(id) as T;
const status = element('daily-status'), preview = element('daily-preview'), device = element('daily-device');
const nextStep = element('daily-next');
const connect = element<HTMLButtonElement>('daily-connect'), pause = element<HTMLButtonElement>('daily-pause'), exit = element<HTMLButtonElement>('daily-exit');
const save = element<HTMLButtonElement>('daily-save'), forget = element<HTMLButtonElement>('daily-forget');
const code = element<HTMLInputElement>('daily-code'), hidden = element<HTMLInputElement>('daily-hidden'), form = element<HTMLFormElement>('daily-form');
// 19E.3 (P2): three in-page radio buttons instead of a <select>. In Even App the <select> list is a native popup drawn by
// the host WebView, the only control of this page that depends on one; after opening and closing sections it stopped
// opening on the Pixel 9 and the Nothing while every other control kept working. Radio buttons are plain page elements,
// like the checkboxes below. The group bubbles each input's change event, so one listener serves all the choices.
const density = element<HTMLFieldSetElement>('daily-density');
const densityChoices = () => Array.from(density.querySelectorAll<HTMLInputElement>('input[name="daily-density"]'));
const densityValue = () => densityChoices().find(choice => choice.checked)?.value ?? '';
function showDensity(value: HudDetail): void { for (const choice of densityChoices()) choice.checked = choice.value === value; }
const reducedMotion = element<HTMLInputElement>('daily-motion');
const generic = element<HTMLInputElement>('daily-generic');
// 19E.4 (D18 Q1): demo mode, offered only without a link (demo.ts).
const demoStart = element<HTMLButtonElement>('daily-demo'), demoNext = element<HTMLButtonElement>('daily-demo-next');
const demoExit = element<HTMLButtonElement>('daily-demo-exit'), demoBadge = element('daily-demo-badge'), demoNote = element('daily-demo-note');
const renderStatus = element('daily-render-status');
const performanceReport = element('daily-performance');
const diagnostics = element<HTMLDetailsElement>('daily-diagnostics');
const settings = element<HTMLDetailsElement>('daily-settings');
const pairing = element<HTMLDetailsElement>('daily-pairing');
const navTrace = element<HTMLInputElement>('daily-nav-trace');
const navReport = element('daily-nav-trace-result');
// 19D.2.1: plain-text address of the Android app, added to the page by html-transforms.ts.
const downloadHint = element('daily-download');
const params = new URLSearchParams(location.search);
const simulator = location.hostname === '127.0.0.1' && params.get('target') === 'simulator';
const receiver = new DailyHudReceiver(undefined, true);
// 19E.3 (P1): with no stored choice the detail starts in Automática. A stored Compacta or Ampliada is restored by
// restoreDetail() and never migrated.
const defaultDetail: HudDetail = 'auto';
receiver.setMode(defaultDetail);
showDensity(defaultDetail);
const cadence = new HudCadence();
const metrics = { polls: 0, snapshots: 0, unchanged: 0, rebuilds: 0, text: 0, images: 0, entrances: 0 };
// Set by the G2 gesture that caused the next picture; consumed by the next draw only.
let motionIntent: HudMotionIntent | undefined;
function reportPerformance(): void {
  if (diagnostics.open)
    setText(performanceReport, t('render.performance', metrics));
}
diagnostics.addEventListener('toggle', reportPerformance);
const batteries = new HudBatteries();
let refreshBattery = () => {};
const anchor = new DurableAnchor(), budget = new DurableRetryBudget(() => performance.now());
let bridge: Awaited<ReturnType<typeof waitForEvenAppBridge>>;
let pair: DurablePair | undefined, client: DurableClient | undefined;
let active = false, disposed = false, busy = false, polling = false, intent = true, background = false, stopped = false;
let savingPreference = false, exitRequested = false, overlayOpen = false;
let startupReady = false, hasVerifiedResponse = false, retrying = false;
let launchSource: string | undefined;
let retryClearedDisplay = false, redrawPending = false;
let deviceConnected: boolean | undefined, generation = 0, step = 0;
let deviceConnecting = false;
let request: AbortController | undefined, timer: ReturnType<typeof setTimeout> | undefined, notice: ReturnType<typeof setTimeout> | undefined;
let clockTimer: ReturnType<typeof setTimeout> | undefined;
let demo: DemoPlayer | undefined, demoTimer: ReturnType<typeof setTimeout> | undefined;
let draws = Promise.resolve();
let painted: HudFrame | undefined;
type HudImages = { pin: boolean; battery: boolean; context: boolean };
let paintedImages: HudImages = { pin: false, battery: false, context: false };
const unavailableImages = new Set<keyof HudImages>();
const retryableImages = new Set<keyof HudImages>();
const recoveredImages = new Set<keyof HudImages>();
let rejectedLayout: string | undefined;
let imageInFlight: Promise<ImageRawDataUpdateResult> | undefined;
let pageInFlight: Promise<boolean> | undefined;
let pendingRepaint: { frame: HudFrame; owner: number } | undefined;
let repaintScheduled = false;
let advanceContext: (() => Promise<void>) | undefined;
let pinBytes: Uint8Array | undefined;
let batteryImage: { signature: string; bytes: Uint8Array } | undefined;
let navTraceTimer: ReturnType<typeof setTimeout> | undefined;
let navSnapshot = '', navDrawing = '';
let contextImageResult = '';
const subscriptions: (() => void)[] = [];
class DisplayUnavailable extends Error {}
function setText(element: HTMLElement, text: string): void {
  if (element.textContent !== text) element.textContent = text;
}
// 19E.3: a message is kept as the function that builds it, so a language change can rebuild what is on screen.
type Message = () => string;
const say = (key: StringKey, params?: Parameters<typeof t>[1]): Message => () => t(key, params);
const spoken = new Map<HTMLElement, Message>();
function tell(element: HTMLElement, message: Message): void { spoken.set(element, message); setText(element, message()); }
const idle = () => statusFrame(receiver.mode, !pair ? 'unpaired' : stopped ? 'paused' : 'waiting', undefined, OFFICIAL_GLASSES_ADDRESS);
const contextRegion = (frame: HudFrame) => ({ ...hudContextIcon,
  xPosition: frame.layout?.[4] ?? hudContextIcon.xPosition,
  yPosition: frame.layout?.[5] ?? (frame.mode === 'expanded' ? 56 : 68),
  width: frame.layout?.[6] ?? 48, height: frame.layout?.[6] ?? 48 });
const page = (frame: HudFrame, images: HudImages = { pin: false, battery: false, context: false }, overrides: HudStep[] = []) => {
  const textObject = hudContainers(frame, images.pin, images.battery, images.context, overrides).map(region => new TextContainerProperty(region));
  // 19B.1A: a v2 layout also places the pin (with the title) and the battery group as one unit.
  const placed = hasPlacement(frame.layout) ? placeHud(frame.layout, images.pin) : undefined;
  const imageObject = images.pin ? [new ImageContainerProperty(placed ? { ...hudPin, xPosition: placed.pin.x, yPosition: placed.pin.y } : hudPin)] : [];
  if (images.battery) imageObject.push(new ImageContainerProperty({
    ...hudBattery, xPosition: placed?.power.x ?? hudBattery.xPosition, yPosition: placed?.power.y ?? (frame.mode === 'expanded' ? 254 : 237),
  }));
  if (images.context) imageObject.push(new ImageContainerProperty(contextRegion(frame)));
  return { containerTotalNum: textObject.length + imageObject.length, textObject, imageObject };
};
function show(frame: HudFrame): void {
  const pinned = hasHudPin(frame);
  const heading = pinned ? [frame.header, frame.clock] : [frame.clock, frame.bubble ?? frame.header];
  const power = frame.battery?.map(({ label, filled }) => label + ' ' + '|'.repeat(filled) + '.'.repeat(4 - filled)).join('   ');
  const content = [...heading, frame.contextLabel, frame.body, frame.footer, power].filter(Boolean).join('\n\n');
  const pinState = String(pinned);
  if (preview.dataset.pin !== pinState) preview.dataset.pin = pinState;
  setText(preview, content);
}
function controls(): void {
  connect.disabled = !active || busy || savingPreference || !pair || polling || document.hidden && !background || overlayOpen || deviceConnected === false;
  pause.disabled = !active || !pair || busy || savingPreference; exit.disabled = !startupReady || disposed || exitRequested;
  save.disabled = !active || busy || savingPreference || simulator || !globalThis.crypto?.subtle;
  forget.disabled = !active || busy || savingPreference || !pair;
  hidden.disabled = !active || busy || savingPreference || simulator;
  code.disabled = save.disabled;
  connect.hidden = !pair || polling && hasVerifiedResponse;
  downloadHint.hidden = !!pair && polling && hasVerifiedResponse;
  pause.hidden = !pair || !polling;
  demoStart.hidden = !!pair || !!demo;
  demoStart.disabled = !demoAllowed();
  demoNext.hidden = demoExit.hidden = demoBadge.hidden = demoNote.hidden = !demo;
  demoNext.disabled = demoExit.disabled = !demo;
  const deviceClass = retrying || deviceConnecting ? 'device-reconnecting'
    : hasVerifiedResponse && deviceConnected === true ? 'device-connected' : '';
  if (device.className !== deviceClass) device.className = deviceClass;
  setText(nextStep, t(disposed ? 'next.closed'
    : !active ? startupReady ? 'next.reopen' : 'next.preparing'
    : busy || savingPreference ? 'next.checking'
    : !globalThis.crypto?.subtle ? 'next.secure'
    : demo ? 'next.demo'
    : !pair ? 'next.pair'
    : deviceConnecting ? 'next.connectingGlasses'
    : deviceConnected === false ? 'next.connectGlasses'
    : overlayOpen ? 'next.closeMenu'
    : document.hidden && !background ? 'next.returnPage'
    : polling && hasVerifiedResponse ? 'next.connected'
    : polling && retrying ? 'next.reconnecting'
    : polling ? 'next.connectingAndroid'
    : stopped ? 'next.stopped'
    : 'next.activate'));
}
function bounded<T>(operation: Promise<T>, ms = 6000): Promise<T> {
  let timeout: ReturnType<typeof setTimeout>;
  return Promise.race([operation, new Promise<never>((_, reject) => { timeout = setTimeout(() => reject(new Error('host-timeout')), ms); })]).finally(() => clearTimeout(timeout));
}
function writePage(send: () => Promise<boolean>): Promise<boolean> {
  // Timing out a JS wait does not cancel the native command. Wait for that command to
  // settle before sending another write that it could later overwrite.
  if (pageInFlight) throw new Error('page-write-pending');
  const operation = send();
  pageInFlight = operation;
  const release = () => { if (pageInFlight === operation) pageInFlight = undefined; };
  void operation.then(release, release);
  return bounded(operation);
}
async function transferImage(target: { containerID: number; containerName: string }, imageData: Uint8Array) {
  if (imageInFlight) return 'occupied';
  const operation = bridge.updateImageRawData(new ImageRawDataUpdate({
    containerID: target.containerID, containerName: target.containerName, imageData,
  }));
  imageInFlight = operation;
  // A JS timeout doesn't cancel the native transfer. Keep the slot until the SDK settles.
  const release = () => { if (imageInFlight === operation) imageInFlight = undefined; };
  void operation.then(release, release);
  try {
    const result = await bounded(operation, 1500);
    return ['success', 'imageException', 'imageSizeInvalid', 'imageToGray4Failed', 'sendFailed'].includes(result) ? result : 'unknown';
  } catch (error) { return error instanceof Error && error.message === 'host-timeout' ? 'timeout' : 'error'; }
}

function showNavTrace(): void {
  if (navTrace.checked) setText(navReport, [navSnapshot, navDrawing].filter(Boolean).join('\n') || t('trace.waiting'));
}

function traceDrawing(frame: HudFrame, operation: string): void {
  if (!navTrace.checked) return;
  navDrawing = drawingTraceText(frame, operation, paintedImages.context, contextImageResult);
  showNavTrace();
}

function traceSnapshot(envelope: DailyEnvelope, changedInstance: boolean): void {
  if (!navTrace.checked) return;
  navSnapshot = snapshotTraceText(envelope, changedInstance);
  showNavTrace();
}

function endTrace(): void {
  clearTimeout(navTraceTimer);
  navTrace.checked = false; navReport.hidden = true;
  navSnapshot = ''; navDrawing = ''; setText(navReport, '');
}
function draw(frame: HudFrame): Promise<void> {
  const owned = generation;
  const intent = motionIntent;
  motionIntent = undefined;
  pendingRepaint = undefined;
  show(frame);
  const current = () => active && !disposed && owned === generation;
  const next = draws.then(async () => {
    if (!current()) throw new Error('cancelled');
    const requestedLayout = frame.layout?.join(',');
    if (requestedLayout && requestedLayout === rejectedLayout) frame = { ...frame, layout: undefined };
    const previous = painted;
    const battery = batterySignature(frame.battery);
    if (!battery) batteryImage = undefined;
    // After a transient failure allow one attempt when there is a new icon or the page is rebuilt on reconnect.
    if (!imageInFlight) {
      const changes = { context: !!frame.contextIcon && (frame.contextIcon !== previous?.contextIcon || frame.iconPixels !== previous?.iconPixels ||
          !frame.iconMirrored !== !previous?.iconMirrored),
        pin: hasHudPin(frame) && (!previous || !hasHudPin(previous)),
        battery: !!battery && battery !== batterySignature(previous?.battery) };
      for (const key of retryableImages) {
        if (!changes[key] || recoveredImages.has(key)) continue;
        unavailableImages.delete(key);
        retryableImages.delete(key);
        recoveredImages.add(key);
      }
    }
    // A different page count changes only footer text. Keep the rebuild when that text must be erased.
    const shapeChanged = !previous || previous.layout?.join(',') !== frame.layout?.join(',') ||
      previous.mode !== frame.mode || previous.hasContent !== frame.hasContent ||
      Boolean(previous.bubble) !== Boolean(frame.bubble) || hasHudPin(previous) !== hasHudPin(frame) ||
      Boolean(previous.footer && !frame.footer) ||
      Boolean(previous.clock && !previous.hasContent) !== Boolean(frame.clock && !frame.hasContent) ||
      previous.template !== frame.template || previous.contextState !== frame.contextState ||
      previous.notice?.id !== frame.notice?.id ||
      Boolean(previous.battery?.length) !== Boolean(battery);
    let rebuild = shapeChanged;
    let steps: HudStep[][] = [];
    let changed = false;
    let rebuilt = false;
    try {
      while (true) {
        if (!current()) throw new Error('cancelled');
        const allowed = (key: keyof HudImages) => !imageInFlight && !unavailableImages.has(key);
        const images: HudImages = { pin: hasHudPin(frame) && allowed('pin'), battery: !!battery && allowed('battery'),
          context: !!frame.contextIcon && allowed('context') };
        rebuild ||= (Object.keys(images) as (keyof HudImages)[]).some(key => images[key] !== paintedImages[key]);
        // Recomputed on every pass: a rejected custom layout changes the frame (and its brightness).
        const kind = reducedMotion.checked ? undefined : hudMotion(previous, frame, intent);
        steps = kind ? hudMotionSteps(previous, frame, kind) : [];
        if (rebuild) {
          const payload = new RebuildPageContainer(page(frame, images, steps[0]));
          if (!await writePage(() => bridge.rebuildPageContainer(payload))) {
            if (!frame.layout) throw new Error('sdk');
            rejectedLayout = requestedLayout;
            frame = { ...frame, layout: undefined };
            tell(renderStatus, say('render.layoutRejected'));
            continue;
          }
          metrics.rebuilds++;
          changed = rebuilt = true;
        } else {
          const regions = (item: HudFrame, overrides?: HudStep[]) => hudContainers(item, images.pin, images.battery, images.context, overrides);
          const oldRegions = regions(previous!);
          for (const [index, { containerID, containerName, content }] of regions(frame, steps[0]).entries()) {
            if (!current()) throw new Error('cancelled');
            const textColor = steps[0]?.find(step => step.containerID === containerID)?.textColor;
            if (content === oldRegions[index].content && textColor === undefined) continue;
            if (!await writePage(() => bridge.textContainerUpgrade(new TextContainerUpgrade({ containerID, containerName, content,
              ...textColor === undefined ? {} : { textColor } })))) throw new Error('sdk');
            metrics.text++;
            changed = true;
          }
        }
        const transfers = [
          { kind: 'pin', target: hudPin, update: rebuild,
            data: () => pinBytes ??= pinPixels() },
          { kind: 'context', target: hudContextIcon, update: rebuild || previous?.contextIcon !== frame.contextIcon || previous?.iconPixels !== frame.iconPixels ||
              !frame.iconMirrored !== !previous?.iconMirrored,
            data: () => contextIconPixels(frame.contextIcon!, frame.layout?.[6], frame.iconPixels, frame.iconMirrored) },
          { kind: 'battery', target: hudBattery, update: rebuild || battery !== batterySignature(previous?.battery),
            data: () => {
              if (batteryImage?.signature !== battery) batteryImage = { signature: battery, bytes: batteryPixels(frame.battery!) };
              return batteryImage.bytes;
            } },
        ] as const;
        let rejected = false;
        for (const item of transfers) {
          if (!images[item.kind] || !item.update) continue;
          if (!current()) throw new Error('cancelled');
          try {
            const result = await transferImage(item.target, item.data());
            if (!current()) throw new Error('cancelled');
            if (item.kind === 'context') contextImageResult = result;
            if (result !== ImageRawDataUpdateResult.success) {
              if (result === 'sendFailed' || result === 'timeout' || result === 'error') retryableImages.add(item.kind);
              throw new Error('image-rejected');
            }
            retryableImages.delete(item.kind);
            recoveredImages.delete(item.kind);
            metrics.images++;
            changed = true;
          } catch (error) {
            if (!current()) throw error;
            unavailableImages.add(item.kind);
            tell(renderStatus, say('render.imageRejected'));
            rebuild = rejected = true;
            break;
          }
        }
        if (!rejected) {
          paintedImages = images;
          break;
        }
      }
      if (!current()) throw new Error('cancelled');
      // Remaining motion steps, the last one being exactly the final frame. Each write is checked against the
      // generation, so a newer draw, a stop or a disconnection ends the motion at once; a failure leaves painted
      // undefined and the next frame is rebuilt in its final state.
      if (changed && steps.length > 1) {
        for (const step of steps.slice(1)) for (const write of step) {
          if (!current()) throw new Error('cancelled');
          if (!await writePage(() => bridge.textContainerUpgrade(new TextContainerUpgrade(write)))) throw new Error('sdk');
          metrics.text++;
        }
        if (!current()) throw new Error('cancelled');
        metrics.entrances++;
      }
      painted = frame;
      traceDrawing(frame, t(rebuilt ? 'trace.rebuild' : changed ? 'trace.update' : 'trace.unchanged'));
      if (changed && (!requestedLayout || requestedLayout !== rejectedLayout)) {
        const label = frame.contextLabel, content = frame.hasContent, at = new Date().toLocaleTimeString(), missing = unavailableImages.size > 0;
        tell(renderStatus, () => [label || t(content ? 'render.generic' : 'render.empty'), 'SDK ' + at, missing && t('render.someImage')].filter(Boolean).join(' · '));
      }
    } catch (error) {
      painted = undefined;
      if (current()) {
        tell(renderStatus, say('render.unconfirmed'));
        if (navTrace.checked) { navDrawing = t('trace.unconfirmed'); showNavTrace(); }
      }
      throw error;
    }
  });
  draws = next.catch(() => {});
  return next;
}
function stop(message: Message, preserve = false, paint = true, frame = idle()): void {
  // Any stop (pairing, page hidden, menu, glasses off, exit) also closes the demo; its receiver is simply dropped.
  dropDemo();
  polling = false; generation++; clearTimeout(timer); clearTimeout(notice); request?.abort(); request = undefined;
  endTrace();
  clearClock();
  pendingRepaint = undefined;
  batteryImage = undefined;
  tell(renderStatus, () => '');
  hasVerifiedResponse = false; retrying = false; retryClearedDisplay = false; redrawPending = false;
  receiver.clear(preserve); painted = undefined; if (!preserve) intent = false;
  tell(status, message); show(frame); controls();
  const owned = generation;
  // A stop frame contains no notice. Ask the SDK to clear it even after document visibility changes.
  if (paint && active && deviceConnected !== false && !overlayOpen) void draw(frame).catch(() => {
    if (owned !== generation || disposed) return;
    if (document.hidden && !background) {
      tell(status, say('status.cleanupUnconfirmed'));
      return;
    }
    active = false; tell(status, say('status.noDraw')); controls();
  });
}
function failClosed(message: Message): void { stopped = true; stop(message, false, true, statusFrame(receiver.mode, 'error')); }
function picture(): HudFrame {
  return { ...receiver.frame(), battery: batteries.bars(performance.now(), receiver.phoneBattery) };
}
function clearClock(): void { clearTimeout(clockTimer); clockTimer = undefined; }
function armExpiry(owned: number): void {
  clearTimeout(notice);
  const after = receiver.redrawAfter;
  if (after <= 0) return;
  notice = setTimeout(() => {
    if (owned !== generation || !polling) return;
    repaint(picture());
    armExpiry(owned);
  }, after);
}
function armClock(owned: number): void {
  if (clockTimer !== undefined) return;
  clockTimer = setTimeout(() => {
    clockTimer = undefined;
    if (owned !== generation || !polling || !hasVerifiedResponse) return;
    refreshBattery();
    if (!document.hidden && !overlayOpen) repaint(picture());
    armClock(owned);
  }, untilNextMinute(Date.now()));
}
function begin(manual: boolean): void {
  if (!active || busy || savingPreference || !pair || !client || polling || document.hidden && !background ||
      overlayOpen || deviceConnected === false || !manual && (!intent || stopped)) return;
  if (!budget.rearm(manual)) { stop(say('status.retriesExhausted'), true, false); return; }
  cadence.reset();
  stopped = false; intent = true; polling = true; hasVerifiedResponse = false; retrying = false; controls(); void poll(++generation);
}
function refreshOnResume(): void {
  if (document.hidden || !intent || stopped || overlayOpen) return;
  if (!polling) { begin(false); return; }
  clearTimeout(timer); clearTimeout(notice); clearClock();
  request?.abort();
  pendingRepaint = undefined;
  receiver.refresh();
  hasVerifiedResponse = false;
  const frame = statusFrame(receiver.mode, 'reconnecting');
  show(frame); tell(status, say('status.querying')); controls();
  void poll(++generation);
}
async function poll(owned: number): Promise<void> {
  if (!polling || !client || !active || owned !== generation) return;
  const deadline = 6000;
  const abort = new AbortController(); request = abort; const timeout = setTimeout(() => abort.abort(), deadline);
  const started = performance.now();
  const startedWall = Date.now();
  const responseAge = () => Math.max(performance.now() - started, Date.now() - startedWall);
  let wait: number;
  try {
    metrics.polls++;
    const response = await client.poll(anchor.ack, abort.signal);
    if (owned !== generation) return;
    if (abort.signal.aborted || responseAge() >= deadline) throw new DurableFailure('network');
    const candidate = await anchor.check(response.epoch, response.envelope.content, response.envelope.protocol);
    if (owned !== generation) return;
    const transitMs = responseAge();
    if (abort.signal.aborted || transitMs >= deadline) throw new DurableFailure('network');
    if (candidate.changedInstance || candidate.changedProjection) receiver.clear();
    traceSnapshot(response.envelope, candidate.changedInstance);
    const presentation = response.envelope.protocol === 1 ? undefined : response.envelope.presentation;
    const environmentChanged = adoptEnvironment(presentation);
    const presentationChanged = receiver.syncPresentation(presentation, transitMs) || environmentChanged;
    const batteryChanged = batterySignature(painted?.battery) !==
      batterySignature(batteries.bars(performance.now(), presentation?.phoneBattery));
    if (redrawPending || presentationChanged || batteryChanged) receiver.redrawNext();
    redrawPending = false;
    retryClearedDisplay = false;
    const applied = await receiver.receive(JSON.stringify(response.envelope.content), () =>
      draw(picture()).catch(() => { throw new DisplayUnavailable(); }));
    if (owned !== generation || !polling) return;
    if (applied === 'stale') throw new DurableFailure('protocol');
    metrics.snapshots++;
    if (applied === 'duplicate') metrics.unchanged++;
    if (applied === 'duplicate' && (painted?.bubble || painted?.temporary)) {
      const frame = picture();
      if (!frame.bubble && !frame.temporary) await draw(frame).catch(() => { throw new DisplayUnavailable(); });
      if (owned !== generation || !polling) return;
    }
    anchor.accepted(candidate); budget.success();
    hasVerifiedResponse = true; retrying = false; controls();
    armClock(owned);
    const sequence = receiver.sequence, restarted = candidate.changedInstance, { omitted, gap } = response.envelope;
    const designInvalid = presentation?.designInvalid;
    tell(status, () => t('status.ok', { sequence }) + (restarted ? t('status.okRestarted') : '') +
      (omitted ? t('status.okOmitted', { count: omitted }) : '') + (gap ? t('status.okGap') : '') +
      (designInvalid ? t('status.okDesign') : ''));
    armExpiry(owned);
    const interval = cadence.interval(receiver.cardCount > 0, timeSensitiveHud(painted), applied !== 'duplicate' || presentationChanged);
    wait = Math.max(100, interval - (performance.now() - started));
    reportPerformance();
  } catch (failure) {
    if (owned !== generation || !polling) return;
    receiver.clear(true); clearTimeout(notice); clearClock();
    hasVerifiedResponse = false; retrying = true; controls();
    cadence.reset();
    const displayFailure = failure instanceof DisplayUnavailable;
    if (navTrace.checked) {
      navSnapshot = displayFailure ? navSnapshot : t('trace.unverified', { kind: failure instanceof DurableFailure ? failure.kind : 'error' });
      showNavTrace();
    }
    if (!displayFailure && (!(failure instanceof DurableFailure) || failure.kind !== 'network')) { failClosed(failure instanceof DurableFailure && failure.kind === 'auth'
      ? say('status.authFailed') : say('status.invalid')); return; }
    if (!retryClearedDisplay) {
      // Drop the old preview immediately. A temporarily unavailable screen can recover on the next attempt.
      const cleared = await draw(statusFrame(receiver.mode, 'reconnecting')).then(() => true, () => false);
      if (owned !== generation || !polling) return;
      retryClearedDisplay = cleared;
    }
    if (owned !== generation || !polling) return;
    const retry = budget.failure();
    if (retry === undefined) { stop(say('status.autoExhausted'), true, true, statusFrame(receiver.mode, 'error')); return; }
    wait = retry;
    const reason: StringKey = displayFailure ? 'status.glassesUnavailable' : 'status.noAnswer', seconds = wait / 1000;
    tell(status, () => t('status.retryIn', { reason: t(reason), seconds }));
  } finally { clearTimeout(timeout); if (request === abort) request = undefined; }
  if (owned === generation && polling) timer = setTimeout(() => { void poll(owned); }, wait);
}
async function preferences(): Promise<void> {
  if (simulator) return;
  savingPreference = true; controls();
  try { if (!await bounded(bridge.setLocalStorage(PREFERENCES_STORAGE_KEY, serializeDailyPreferences(intent, background)))) throw new Error('storage'); }
  catch { failClosed(say('status.prefsUnconfirmed')); }
  finally { savingPreference = false; controls(); if (pair && intent && !stopped && !disposed) begin(false); }
}
connect.addEventListener('click', () => { begin(true); void preferences(); });
pause.addEventListener('click', () => { stopped = true; stop(say('status.paused')); void preferences(); });
navTrace.addEventListener('change', () => {
  if (!navTrace.checked) { endTrace(); return; }
  navReport.hidden = false;
  navTraceTimer = setTimeout(endTrace, 5 * 60_000);
  if (painted) traceDrawing(painted, t('trace.previous'));
  showNavTrace();
});
function repaint(frame: HudFrame): void {
  pendingRepaint = { frame, owner: generation };
  if (repaintScheduled) return;
  repaintScheduled = true;
  void draws.then(() => {
    repaintScheduled = false;
    const pending = pendingRepaint;
    pendingRepaint = undefined;
    if (pending && pending.owner === generation) void draw(pending.frame).catch(() => {
      if (pending.owner === generation && polling) redrawPending = true;
    });
  });
}
let densityEdits = 0;
let densityWrites = Promise.resolve();
function updateDetail(detail: HudDetail): void {
  receiver.setMode(detail);
  demo?.setMode(detail);
  refreshHud();
}
/** Draws the current screen again (new detail or new language); nothing when the glasses cannot show it now. */
function refreshHud(): void {
  if (!active || deviceConnected === false || overlayOpen || document.hidden && !background) return;
  if (demo) { const shown = demo; void shown.apply().then(() => { if (shown === demo) paintDemo(); }, () => endDemo()); return; }
  repaint(hasVerifiedResponse && polling ? picture() : retrying ? statusFrame(receiver.mode, 'reconnecting') : idle());
}
let motionEdits = 0;
let motionWrites = Promise.resolve();
function restoreMotion(): void {
  if (motionEdits) return;
  void bounded(bridge.getLocalStorage(motionKey)).then(value => {
    if (!disposed && !motionEdits && (value === 'reduced' || value === 'normal')) reducedMotion.checked = value === 'reduced';
  }).catch(() => {});
}
// Only the next page change uses the new setting; nothing is redrawn and no other preference is touched.
reducedMotion.addEventListener('change', () => {
  if (!bridge || simulator || disposed) return;
  const edit = ++motionEdits, value = reducedMotion.checked ? 'reduced' : 'normal';
  motionWrites = motionWrites.then(async () => {
    if (edit === motionEdits) await bounded(bridge.setLocalStorage(motionKey, value));
  }).catch(() => {});
});
function restoreDetail(): void {
  if (densityEdits) return;
  void bounded(bridge.getLocalStorage(densityKey)).then(value => {
    if (!disposed && !densityEdits && (value === 'auto' || value === 'expanded' || value === 'compact')) {
      showDensity(value);
      updateDetail(value);
    }
  }).catch(() => {});
}
density.addEventListener('change', () => {
  const value = densityValue();
  const detail = value === 'auto' ? 'auto' : value === 'expanded' ? 'expanded' : 'compact';
  updateDetail(detail);
  if (bridge && !simulator && !disposed) {
    const edit = ++densityEdits;
    densityWrites = densityWrites.then(async () => {
      if (edit === densityEdits) await bounded(bridge.setLocalStorage(densityKey, detail));
    }).catch(() => {});
  }
});
generic.addEventListener('change', () => {
  receiver.contextual = !generic.checked;
  if (demo) { demo.contextual = !generic.checked; refreshHud(); }
  if (active && deviceConnected !== false && !overlayOpen &&
      hasVerifiedResponse && polling && (!document.hidden || background)) repaint(picture());
});
hidden.addEventListener('change', () => {
  background = hidden.checked;
  if (!background && document.hidden) stop(say('status.hiddenOff'), true, !overlayOpen);
  void preferences();
});
form.addEventListener('submit', event => {
  event.preventDefault(); if (save.disabled) return;
  let raw = code.value.trim(); code.value = '';
  if (raw.startsWith('EI1.')) {
    tell(status, say('status.otherEnvironment'));
    return;
  }
  stop(say('status.saving')); anchor.clear(); pair = undefined; client = undefined;
  busy = true; controls();
  void (async () => {
    try {
      const saved = await bounded(savePair(bridge, raw)); raw = '';
      if (disposed) return;
      pair = saved; client = makeClient(saved); intent = true; stopped = false;
      pairing.open = false;
      settings.open = false;
      tell(status, say('status.saved'));
      await preferences();
    } catch (error) {
      raw = '';
      tell(status, error instanceof Error && error.message === 'pairing-environment'
        ? say('status.otherEnvironment')
        : say('status.badCode'));
    }
    finally { busy = false; controls(); if (pair && intent) begin(false); }
  })();
});
forget.addEventListener('click', () => {
  if (busy || savingPreference || !active) return;
  stop(say('status.forgetting')); pair = undefined; client = undefined; anchor.clear(); busy = true; controls();
  settings.open = true; pairing.open = true;
  void bounded(forgetPair(bridge)).then(() => { tell(status, say('status.forgotten')); }, () => { tell(status, say('status.forgetUnconfirmed')); })
    .finally(() => { busy = false; show(idle()); const owned = generation; if (active) void draw(idle()).catch(() => { if (owned === generation && !disposed) { active = false; controls(); } }); controls(); });
});
function finish(): void {
  if (disposed) return;
  stop(say('status.closed'), true, false); disposed = true; active = false; pair = undefined; client = undefined; anchor.clear();
  subscriptions.splice(0).forEach(unsubscribe => unsubscribe()); code.value = ''; controls();
  batteries.clear(); pinBytes = undefined;
}
async function requestExit(): Promise<void> {
  if (!startupReady || disposed || exitRequested) return;
  exitRequested = true; controls();
  try {
    // Mode 1 opens a cancellable host dialog; only an exit event confirms teardown.
    if (!await bounded(bridge.shutDownPageContainer(1)) && !disposed) tell(status, say('status.exitUnconfirmed'));
  } catch { if (!disposed) tell(status, say('status.exitFailed')); }
  finally { exitRequested = false; controls(); }
}
function makeClient(saved: DurablePair): DurableClient {
  return new DurableClient(saved, location.origin, undefined, phase => {
    if (!active || disposed || !polling || hasVerifiedResponse || retrying) return;
    tell(status, say(phase === 'challenge' ? 'status.challenge' : phase === 'snapshot' ? 'status.snapshot' : 'status.verified'));
  });
}
async function overlayClosed(): Promise<void> {
  overlayOpen = false; controls();
  if (!active || disposed || busy || deviceConnected === false || document.hidden && !background) return;
  const owned = generation;
  try { await draw(polling ? picture() : idle()); }
  catch {
    if (owned !== generation || disposed) return;
    if (!intent || stopped) { failClosed(say('status.noDrawShort')); return; }
    if (polling) redrawPending = true;
  }
  if (owned === generation && intent && !stopped && !disposed) begin(false);
}
/** The demo may start only on an unpaired plugin whose glasses can show it now. */
function demoAllowed(): boolean {
  return active && startupReady && !disposed && !pair && !busy && !savingPreference && !overlayOpen && !demo &&
    deviceConnected !== false && !(document.hidden && !background);
}
function dropDemo(): void { clearTimeout(demoTimer); demoTimer = undefined; demo = undefined; }
function paintDemo(): void {
  const shown = demo;
  if (!shown) return;
  const message: Message = () => t('status.demo', { step: shown.step, count: shown.count, scene: t(`demo.scene.${shown.scene}`) });
  tell(demoBadge, message); tell(status, message);
  repaint(shown.frame()); controls();
  clearTimeout(demoTimer);
  // The countdown ticks when its scene has one; otherwise only the clock in the header moves, once a minute.
  const tick = shown.tickMs, minute = untilNextMinute(Date.now());
  const counting = tick !== undefined && tick <= minute;
  demoTimer = setTimeout(() => {
    if (shown !== demo) return;
    if (!counting) { paintDemo(); return; }
    void shown.apply().then(() => { if (shown === demo) paintDemo(); }, () => endDemo());
  }, counting ? tick : minute);
}
function startDemo(): void {
  if (!demoAllowed()) return;
  const shown = new DemoPlayer(densityValue() === 'expanded' ? 'expanded' : densityValue() === 'compact' ? 'compact' : 'auto', !generic.checked);
  demo = shown; generation++; painted = undefined; controls();
  void shown.go(0).then(() => { if (shown === demo) paintDemo(); }, () => endDemo());
}
function nextDemo(): void {
  const shown = demo;
  if (!shown || !active || overlayOpen || deviceConnected === false) return;
  void shown.next().then(() => { if (shown === demo) { motionIntent = 'next'; paintDemo(); } }, () => endDemo());
}
/** Leaves the demo for the unpaired screen. Nothing of it is kept. */
function endDemo(): void {
  if (!demo) return;
  dropDemo(); generation++;
  tell(demoBadge, () => ''); tell(status, say('status.demoEnded'));
  const frame = idle(); show(frame); controls();
  const owned = generation;
  if (active && deviceConnected !== false && !overlayOpen) void draw(frame).catch(() => { if (owned === generation && !disposed) { active = false; controls(); } });
}
demoStart.addEventListener('click', startDemo);
demoNext.addEventListener('click', nextDemo);
demoExit.addEventListener('click', endDemo);
exit.addEventListener('click', () => { void requestExit(); });
document.addEventListener('visibilitychange', () => {
  if (document.hidden && !background) stop(say('status.pageHidden'), true);
  else refreshOnResume();
});
window.addEventListener('pagehide', event => { if (event.persisted) stop(say('status.pageSuspended'), true, false); else finish(); });
window.addEventListener('pageshow', event => { if (event.persisted && intent && !stopped) begin(false); });
async function start(): Promise<void> {
  // The language detected at load time (WebView) never "changes", so the static Spanish page is put in it here once.
  if (currentEnvironment().locale !== 'es') relocalize();
  const result = await initializePage({ waitForBridge: async () => {
    bridge = await waitForEvenAppBridge();
    subscriptions.push(bridge.onLaunchSource(source => {
      launchSource = source;
      status.title = source === 'glassesMenu' ? t('launch.glasses') : source === 'appMenu' ? t('launch.app') : '';
    }));
    return bridge;
  }, createPage: host => host.createStartUpPageContainer(new CreateStartUpPageContainer(page(statusFrame(receiver.mode, 'startup')))),
  progress: stage => { tell(status, say(stage === 'bridge' ? 'status.bridgeWait' : 'status.bridgeReady')); }, cancelled: () => disposed });
  if (!result.ok) { finish(); const failure = result.failure; tell(status, () => startupFailureMessage(failure)); return; }
  bridge = result.bridge; active = true; startupReady = true; controls(); tell(status, say('status.created'));
  subscriptions.push(bridge.onEvenHubEvent(event => {
    const type = inputType(event);
    if (type === OsEventTypeList.DOUBLE_CLICK_EVENT) void requestExit();
    if (demo && (!document.hidden || background)) {
      if (type === OsEventTypeList.CLICK_EVENT) nextDemo();
      if ((type === OsEventTypeList.SCROLL_BOTTOM_EVENT || type === OsEventTypeList.SCROLL_TOP_EVENT) && active && !overlayOpen &&
          demo.move(type === OsEventTypeList.SCROLL_BOTTOM_EVENT ? 1 : -1)) {
        motionIntent = type === OsEventTypeList.SCROLL_BOTTOM_EVENT ? 'down' : 'up';
        paintDemo();
      }
    }
    if (type === OsEventTypeList.CLICK_EVENT && active && !overlayOpen &&
        deviceConnected !== false && hasVerifiedResponse && polling && (!document.hidden || background) &&
        (receiver.dismissBubble() || receiver.nextApp() && (motionIntent = 'next', true))) repaint(picture());
    if (active && !overlayOpen && deviceConnected !== false && hasVerifiedResponse && polling && (!document.hidden || background) &&
      (type === OsEventTypeList.SCROLL_BOTTOM_EVENT || type === OsEventTypeList.SCROLL_TOP_EVENT) &&
      receiver.move(type === OsEventTypeList.SCROLL_BOTTOM_EVENT ? 1 : -1)) {
      motionIntent = type === OsEventTypeList.SCROLL_BOTTOM_EVENT ? 'down' : 'up';
      repaint(picture());
    }
    if (type === OsEventTypeList.FOREGROUND_ENTER_EVENT) {
      // These events refer to the native foreground overlay, not document visibility.
      // Official contextual-menu contract: 4 opens it; 5 closes it, leaving our page mounted.
      overlayOpen = true;
      stop(say('status.menuOpen'), true, false);
    }
    if (type === OsEventTypeList.FOREGROUND_EXIT_EVENT) void overlayClosed();
    if (type === OsEventTypeList.SYSTEM_EXIT_EVENT || type === OsEventTypeList.ABNORMAL_EXIT_EVENT) finish();
  }));
  if (simulator) { await draw(idle()); console.log('[EI] ' + JSON.stringify({ kind: 'daily-unpaired', scope: 'SIMULATOR ONLY / NO STORAGE OR HTTP' })); return; }
  if (!globalThis.crypto?.subtle) {
    tell(status, say('status.noCrypto'));
    return;
  }
  let glasses: string | undefined, identifyingDevice = false, lastBatteryRead = -Infinity;
  const earlyDeviceStatus = new Map<string, DeviceStatus>();
  const deviceStates = new Set([DeviceConnectType.Connected, DeviceConnectType.Connecting,
    DeviceConnectType.Disconnected, DeviceConnectType.ConnectionFailed].filter(type => type !== undefined));
  const connection = (type: DeviceConnectType) => {
    if (disposed || !active) return;
    if (!deviceStates.has(type)) return;
    deviceConnecting = type === DeviceConnectType.Connecting;
    const before = deviceConnected; deviceConnected = type === DeviceConnectType.Connected;
    const shown: StringKey = deviceConnected ? 'device.connected' : deviceConnecting ? 'device.connecting' : 'device.disconnected';
    tell(device, () => t('device.state', { state: t(shown) }));
    if (!deviceConnected) stop(say('status.glassesOff'), true, false);
    else if (before === false && intent && !stopped) begin(false);
    controls();
  };
  subscriptions.push(bridge.onDeviceStatusChanged(value => {
    if (disposed || !deviceStates.has(value.connectType)) return;
    const before = batterySignature(batteries.bars(performance.now(), receiver.phoneBattery));
    batteries.update(value.sn, value.connectType === DeviceConnectType.Connected, value.batteryLevel, performance.now());
    if (glasses && value.sn === glasses) connection(value.connectType);
    if (identifyingDevice && typeof value.sn === 'string' && value.sn.length <= 128) {
      earlyDeviceStatus.delete(value.sn); earlyDeviceStatus.set(value.sn, value);
      if (earlyDeviceStatus.size > 4) earlyDeviceStatus.delete(earlyDeviceStatus.keys().next().value!);
    }
    if (before !== batterySignature(batteries.bars(performance.now(), receiver.phoneBattery)) &&
        polling && hasVerifiedResponse && !overlayOpen && (!document.hidden || background)) repaint(picture());
  }));
  refreshBattery = () => {
    if (disposed || identifyingDevice || performance.now() - lastBatteryRead < 4 * 60_000) return;
    identifyingDevice = true; lastBatteryRead = performance.now();
    void bounded(bridge.getDeviceInfo()).then(info => {
      if (disposed || !info) return;
      // Detection order, step 2: the FAQ promises getDeviceInfo().locale; SDK 0.0.16 does not declare it, so it is read as optional data.
      if (environmentSource === 'detected')
        if (environment({ locale: detectLocale(undefined, (info as { locale?: unknown }).locale, webViewLanguage()), clock: currentEnvironment().clock })) refreshHud();
      if (typeof info.sn !== 'string' || !info.sn || info.sn.length > 128) return;
      const label = info.model === DeviceModel.G2 ? 'G' : info.model === DeviceModel.Ring1 ? 'R' : undefined;
      if (!label) return;
      // A status event delivered during the read is newer than its snapshot.
      const reading = earlyDeviceStatus.get(info.sn) ?? info.status;
      if (reading.sn !== info.sn || !deviceStates.has(reading.connectType)) return;
      const before = batterySignature(batteries.bars(performance.now(), receiver.phoneBattery));
      const connected = reading.connectType === DeviceConnectType.Connected;
      const level = reading.batteryLevel ?? (connected && info.status?.sn === info.sn &&
        info.status.connectType === DeviceConnectType.Connected ? info.status.batteryLevel : undefined);
      batteries.identify(label, info.sn, connected, level, performance.now());
      if (label === 'G') {
        glasses = info.sn;
        if (deviceConnected !== (reading.connectType === DeviceConnectType.Connected)) connection(reading.connectType);
      }
      if (before !== batterySignature(batteries.bars(performance.now(), receiver.phoneBattery)) &&
          polling && hasVerifiedResponse && !overlayOpen && (!document.hidden || background)) repaint(picture());
    }).catch(() => {}).finally(() => { identifyingDevice = false; earlyDeviceStatus.clear(); });
  };
  refreshBattery();
  busy = true; controls();
  try {
    const saved = await bounded(loadPair(bridge));
    let preferencesAvailable = true;
    try {
      const stored = parseDailyPreferences(await bounded(bridge.getLocalStorage(PREFERENCES_STORAGE_KEY)));
      if (stored) {
        intent = stored.auto; stopped = !intent;
        background = stored.hidden; hidden.checked = background;
      } else if (saved) {
        // A verified link is independent of the preference that allows automatic reception.
        intent = false; stopped = true; preferencesAvailable = false;
      }
    } catch {
      intent = false; stopped = true; preferencesAvailable = false;
    }
    if (disposed) return;
    pair = saved;
    restoreDetail();
    restoreMotion();
    restoreEnvironment();
    if (pair) {
      client = makeClient(pair); pairing.open = false; settings.open = false;
      tell(status, say(preferencesAvailable ? 'status.recovered' : 'status.recoveredNoPrefs'));
    }
    if (deviceConnected !== false && !overlayOpen && (!document.hidden || background)) {
      await draw(idle()).catch(() => { if (!disposed) tell(status, say('status.glassesUnavailableNow')); });
    }
  } catch { pair = undefined; client = undefined; tell(status, say('status.pairUnreadable')); }
  finally { busy = false; controls(); if (pair && intent && !disposed) begin(false); }
}
void start().catch(() => { finish(); tell(status, say('status.sdkUnavailable')); });
