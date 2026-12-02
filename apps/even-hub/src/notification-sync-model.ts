export const SYNC_BUILD = 'EI-F6-SYNC-01';
export const SYNC_URL = 'http://127.0.0.1:4179/v1/sync';
export type SyncKind = 'created' | 'updated' | 'removed';
export interface SyncEvent {
  id: 'test-001'; source: 'com.android.shell'; kind: SyncKind;
  sequence: number; timestamp: number; category: string;
  text: 'Prueba de notificacion' | 'Prueba de notificacion actualizada';
}
export interface SyncSnapshot { build: typeof SYNC_BUILD; session: string; sequence: number; event: SyncEvent | null }
function keys(value: Record<string, unknown>, fields: string): boolean { return Object.keys(value).sort().join(',') === fields.split(',').sort().join(','); }
function record(value: unknown): value is Record<string, unknown> { return !!value && typeof value === 'object' && !Array.isArray(value); }
export function parseSyncSnapshot(raw: string): SyncSnapshot {
  if (raw.length > 2048) throw new Error('size');
  const value: unknown = JSON.parse(raw);
  if (!record(value) || !keys(value, 'build,session,sequence,event') || value.build !== SYNC_BUILD || typeof value.session !== 'string' || !/^[a-f0-9]{32}$/.test(value.session) || !Number.isSafeInteger(value.sequence) || (value.sequence as number) < 0 || (value.sequence as number) > 100) throw new Error('snapshot');
  const event = value.event;
  if (value.sequence === 0) { if (event !== null) throw new Error('empty'); }
  else {
    if (!record(event) || !keys(event, 'id,source,kind,sequence,timestamp,category,text') || event.id !== 'test-001' || event.source !== 'com.android.shell' || !['created', 'updated', 'removed'].includes(String(event.kind)) || event.sequence !== value.sequence || !Number.isSafeInteger(event.timestamp) || (event.timestamp as number) < 0 || !['none', 'other', 'call', 'navigation', 'msg', 'email', 'event', 'alarm', 'progress', 'status', 'service', 'reminder', 'stopwatch'].includes(String(event.category)) || event.text !== (event.kind === 'updated' ? 'Prueba de notificacion actualizada' : 'Prueba de notificacion')) throw new Error('event');
  }
  return value as unknown as SyncSnapshot;
}

export interface SnapshotEnvelope { session: string; sequence: number }

/** Shared F6/F7 ordering, SDK ACK and cancellation. */
export abstract class SnapshotReceiver<S extends SnapshotEnvelope> {
  protected snapshot?: S;
  private drawnSequence = 0;
  protected available = false;
  private lastRaw?: string;
  private epoch = 0;
  get ack(): { session: string; sequence: number } | undefined { return this.snapshot ? { session: this.snapshot.session, sequence: this.drawnSequence } : undefined; }
  constructor(private readonly parse: (raw: string) => S) {}
  abstract get cardCount(): number;
  abstract content(): string;
  get sequence(): number { return this.snapshot?.sequence ?? 0; }
  async receive(raw: string, draw: (content: string) => Promise<void>): Promise<'applied' | 'duplicate' | 'stale'> {
    const epoch = this.epoch;
    const next = this.parse(raw);
    if (this.snapshot && next.session !== this.snapshot.session) throw new Error('session');
    if (next.sequence < this.sequence) return 'stale';
    const duplicate = !!this.snapshot && next.sequence === this.sequence;
    if (duplicate && raw !== this.lastRaw) throw new Error('conflicting-version');
    const needsDraw = !duplicate || !this.available;
    if (!duplicate) { this.snapshot = next; this.lastRaw = raw; }
    if (needsDraw) {
      this.available = true;
      try { await draw(this.content()); } catch (failure) { if (epoch === this.epoch) this.available = false; throw failure; }
    }
    // A pause/revoke/pagehide during SDK work must never resurrect or ACK stale data.
    if (epoch !== this.epoch) return 'stale';
    this.available = true; this.drawnSequence = next.sequence;
    return duplicate ? 'duplicate' : 'applied';
  }
  unavailable(): void { this.epoch++; this.available = false; }
  clear(): void { this.epoch++; this.snapshot = undefined; this.lastRaw = undefined; this.drawnSequence = 0; this.available = false; }
}

/** Existing synthetic mode retains its contract and display. */
export class SyncReceiver extends SnapshotReceiver<SyncSnapshot> {
  constructor() { super(parseSyncSnapshot); }
  get cardCount(): number { return this.available && this.snapshot?.event && this.snapshot.event.kind !== 'removed' ? 1 : 0; }
  content(): string {
    const event = this.snapshot?.event;
    return [SYNC_BUILD, this.available ? 'HTTP local / receptor activo' : 'Sin conexion / datos no vigentes', this.cardCount && event ? event.text : 'Sin notificaciones de prueba', event ? `test-001 / ${event.kind} / v${event.sequence}` : 'Esperando sintetica controlada', 'Doble toque: salir'].join('\n');
  }
}

/** Three retries, then explicit reconnect. Successful polls are bounded by the ten-minute session. */
export class RetryBudget {
  private failures = 0;
  success(): void { this.failures = 0; }
  failure(): number | undefined { return [1000, 2000, 4000][this.failures++]; }
}
