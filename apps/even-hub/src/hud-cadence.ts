// SPDX-License-Identifier: GPL-3.0-only
import type { HudFrame } from './daily-hud';

/** Keep the signed receiver responsive without redrawing stable content. */
export class HudCadence {
  private stableReads = 0;

  reset(): void { this.stableReads = 0; }

  interval(hasCards: boolean, timeSensitive: boolean, changed: boolean): number {
    if (!hasCards) { this.reset(); return 5000; }
    if (timeSensitive || changed) { this.reset(); return 1000; }
    this.stableReads = Math.min(3, this.stableReads + 1);
    return this.stableReads === 3 ? 2000 : 1000;
  }
}
export function timeSensitiveHud(frame?: HudFrame): boolean {
  return !!frame && ((frame.template === 'NAVIGATION' || frame.template === 'TRANSIT') && !frame.waitingForContext ||
    frame.template === 'REST' || frame.template === 'TIMER' || Boolean(frame.bubble || frame.temporary));
}
