// SPDX-License-Identifier: GPL-3.0-only
/** The native image channel expects two grayscale pixels per byte, left pixel first. */
export function gray4(width: number, height: number) {
  const bytes = new Uint8Array(width * height / 2);
  return {
    bytes,
    fillRect(x: number, y: number, w: number, h: number, intensity = 15): void {
      for (let row = y; row < y + h; row++) {
        for (let col = x; col < x + w; col++) {
          bytes[(row * width + col) >> 1] |= col % 2 ? intensity : intensity << 4;
        }
      }
    },
  };
}
