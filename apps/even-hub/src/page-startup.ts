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
    case 'bridge-error': return 'SDK B-ERROR: falló la inicialización del puente. Sin consultas HTTP.';
    case 'bridge-timeout': return 'SDK B-TIMEOUT: puente sin respuesta tras 8 s. Sin consultas HTTP.';
    case 'page-error': return 'SDK P-ERROR: falló la llamada para crear la pantalla G2. Sin consultas HTTP.';
    case 'page-timeout': return 'SDK P-TIMEOUT: creación de pantalla sin confirmar tras 8 s. Sin consultas HTTP.';
    case 'cancelled': return 'SDK CANCEL: página cerrada o sesión caducada. Sin consultas HTTP.';
    case 'page-rejected': {
      const label = failure.code === 1 ? 'invalid' : failure.code === 2 ? 'oversize' : failure.code === 3 ? 'outOfMemory' : 'desconocido';
      return `SDK P-${failure.code === 'unknown' ? 'UNKNOWN' : failure.code}: creación rechazada (${label}). Sin consultas HTTP.`;
    }
  }
}
