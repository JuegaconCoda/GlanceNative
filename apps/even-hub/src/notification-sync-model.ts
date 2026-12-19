// SPDX-License-Identifier: GPL-3.0-only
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
