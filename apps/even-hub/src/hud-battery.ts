// SPDX-License-Identifier: GPL-3.0-only
import { gray4 } from './hud-gray4';

export type BatteryLabel = 'G' | 'R' | 'M';
export interface BatteryBars { label: BatteryLabel; filled: number }

export const hudBattery = { containerID: 6, containerName: 'ei-battery', xPosition: 430, width: 124, height: 20 };
export const BATTERY_STALE_MS = 6 * 60_000;

export function batteryLevel(value: unknown): number | null {
  return typeof value === 'number' && Number.isInteger(value) && value >= 0 && value <= 100 ? value : null;
}

interface DeviceReading { serial: string; level: number | null; at: number }

export class HudBatteries {
  private readonly devices = new Map<'G' | 'R', DeviceReading>();

  identify(label: 'G' | 'R', serial: string, connected: boolean, level: unknown, at: number): void {
    if (!serial || serial.length > 128) return;
    const measured = connected ? batteryLevel(level) : null;
    // A partial connected status carries no new measurement and cannot extend its lifetime.
    if (connected && measured === null && this.devices.get(label)?.serial === serial) return;
    this.devices.set(label, { serial, level: measured, at });
  }

  update(serial: string, connected: boolean, level: unknown, at: number): void {
    for (const [label, reading] of this.devices) {
      if (reading.serial === serial) this.identify(label, serial, connected, level, at);
    }
  }

  bars(at: number, phone: unknown): BatteryBars[] {
    const levels = ['G', 'R'].map(label => {
      const reading = this.devices.get(label as 'G' | 'R');
      return reading && at >= reading.at && at - reading.at < BATTERY_STALE_MS ? reading.level : null;
    });
    return (['G', 'R', 'M'] as const).flatMap((label, index) => {
      const level = index === 2 ? batteryLevel(phone) : levels[index];
      return level === null ? [] : [{ label, filled: Math.ceil(level / 25) }];
    });
  }

  clear(): void { this.devices.clear(); }
}

export function batterySignature(bars?: BatteryBars[]): string {
  return bars?.map(({ label, filled }) => label + filled).join('') ?? '';
}

export function batteryText(bars?: BatteryBars[]): string {
  return bars?.map(({ label, filled }) => label + '|'.repeat(filled) + '.'.repeat(4 - filled)).join(' ') ?? '';
}

const glyphs: Record<BatteryLabel, string[]> = {
  G: ['0111', '1000', '1011', '1001', '0111'],
  R: ['1110', '1001', '1110', '1010', '1001'],
  M: ['10001', '11011', '10101', '10001', '10001'],
};

export function batteryPixels(bars: BatteryBars[]): Uint8Array {
  const image = gray4(hudBattery.width, hudBattery.height);
  const start = hudBattery.width - bars.length * 40;
  for (const [index, { label, filled }] of bars.entries()) {
    const x = start + index * 40;
    glyphs[label].forEach((row, y) => [...row].forEach((pixel, dx) => {
      if (pixel === '1') image.fillRect(x + dx * 2, 5 + y * 2, 2, 2);
    }));
    for (let step = 0; step < 4; step++) {
      const barX = x + 14 + step * 5;
      if (step < filled) image.fillRect(barX, 5, 3, 10);
      else image.fillRect(barX, 13, 3, 2);
    }
  }
  return image.bytes;
}
