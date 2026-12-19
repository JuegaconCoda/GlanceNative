// SPDX-License-Identifier: GPL-3.0-only
import { t } from './i18n';

/** Startup diagnostics contain only fixed phases/codes, never host errors or payloads. */
export type StartupPhase = 'bridge' | 'page';
export type StartupFailure =
  | { kind: 'bridge-error' | 'bridge-timeout' | 'page-error' | 'page-timeout' | 'cancelled' }
  | { kind: 'page-rejected'; code: 1 | 2 | 3 | 'unknown' };
export type StartupOutcome<B> = { ok: true; bridge: B } | { ok: false; failure: StartupFailure };
type After = (callback: () => void, milliseconds: number) => () => void;
type Step<T> = { kind: 'value'; value: T } | { kind: 'error' | 'timeout' };
const after: After = (callback, milliseconds) => {
  const timer = setTimeout(callback, milliseconds);
  return () => clearTimeout(timer);
};

async function bounded<T>(work: () => Promise<T>, deadline: After): Promise<Step<T>> {
  let cancel = () => {};
  const timeout = new Promise<Step<T>>(resolve => {
    cancel = deadline(() => resolve({ kind: 'timeout' }), 8000);
  });
  try {
    return await Promise.race([
      Promise.resolve().then(work).then<Step<T>, Step<T>>(
        value => ({ kind: 'value', value }), () => ({ kind: 'error' }),
      ),
      timeout,
    ]);
  } finally { cancel(); }
}

export interface StartupOptions<B> {
  waitForBridge: () => Promise<B>;
  createPage: (bridge: B) => Promise<number>;
  progress: (phase: StartupPhase) => void;
  cancelled: () => boolean;
  deadline?: After;
}

export async function initializePage<B>(options: StartupOptions<B>): Promise<StartupOutcome<B>> {
  const failed = (failure: StartupFailure): StartupOutcome<B> => ({ ok: false, failure });
  if (options.cancelled()) return failed({ kind: 'cancelled' });
  options.progress('bridge');
  const bridge = await bounded(options.waitForBridge, options.deadline ?? after);
  if (options.cancelled()) return failed({ kind: 'cancelled' });
  if (bridge.kind !== 'value') return failed({ kind: bridge.kind === 'timeout' ? 'bridge-timeout' : 'bridge-error' });
  options.progress('page');
  const page = await bounded(() => options.createPage(bridge.value), options.deadline ?? after);
  if (options.cancelled()) return failed({ kind: 'cancelled' });
  if (page.kind !== 'value') return failed({ kind: page.kind === 'timeout' ? 'page-timeout' : 'page-error' });
  if (page.value !== 0) return failed({ kind: 'page-rejected', code: page.value === 1 || page.value === 2 || page.value === 3 ? page.value : 'unknown' });
  return { ok: true, bridge: bridge.value };
}

export function startupFailureMessage(failure: StartupFailure): string {
  switch (failure.kind) {
    case 'bridge-error': return t('startup.bridgeError');
    case 'bridge-timeout': return t('startup.bridgeTimeout');
    case 'page-error': return t('startup.pageError');
    case 'page-timeout': return t('startup.pageTimeout');
    case 'cancelled': return t('startup.cancelled');
    case 'page-rejected': {
      const label = failure.code === 1 ? 'invalid' : failure.code === 2 ? 'oversize' : failure.code === 3 ? 'outOfMemory' : t('startup.unknown');
      return t('startup.rejected', { code: failure.code === 'unknown' ? 'UNKNOWN' : failure.code, label });
    }
  }
}
