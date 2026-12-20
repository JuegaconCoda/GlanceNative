// SPDX-License-Identifier: GPL-3.0-only
import type { ContextIcon } from './context-hud';
import { gray4 } from './hud-gray4';
import hud from '../../android/app/src/main/assets/presentation/hud.json';

// Each row is a 12-bit monochrome mask. Integer scaling keeps edges sharp on the G2.
const glyphs: Record<ContextIcon, readonly number[]> = hud.glyphs;

export const hudContextIcon = { containerID: 7, containerName: 'ei-context', xPosition: 26, width: 48, height: 48 };
export const hudPin = { containerID: 5, containerName: 'ei-pin', xPosition: 22, yPosition: 17, width: 20, height: 20 };
const cache = new Map<string, Uint8Array>();

export function contextIconPixels(icon: ContextIcon, size = 48, pixels?: string, mirrored = false): Uint8Array {
  const key = `${icon}/${size}/${pixels ?? ''}/${mirrored}`;
  const cached = cache.get(key);
  if (cached) return cached;
  const image = gray4(size, size);
  const scale = size / 12;
  // Only the original glyph is mirrored: a drawing from the HUD editor shows exactly as drawn.
  const flip = mirrored && !pixels;
  glyphs[icon].forEach((row, y) => {
    for (let x = 0; x < 12; x++) {
      const intensity = pixels ? Number.parseInt(pixels[y * 12 + x], 16) : row & (1 << (11 - x)) ? 15 : 0;
      if (intensity) image.fillRect((flip ? 11 - x : x) * scale, y * scale, scale, scale, intensity);
    }
  });
  if (cache.size >= 48) cache.delete(cache.keys().next().value!);
  cache.set(key, image.bytes);
  return image.bytes;
}

// Same monochrome pixels as the 20 × 20 pin shown by the browser preview.
export function pinPixels(): Uint8Array {
  const { width, height } = hudPin;
  const rows = [0, 0, 0xe0, 0x1f0, 0x1f8, 0x3f0, 0x7e0, 0x7c0, 0x1f80, 0x3fc0,
    0x3fe0, 0x3fc0, 0x1f80, 0x3800, 0x7000, 0xe000, 0x1c000, 0x10000, 0, 0];
  const image = gray4(width, height);
  rows.forEach((row, y) => {
    for (let x = 0; x < width; x++) if (row & (1 << (width - 1 - x))) image.fillRect(x, y, 1, 1);
  });
  return image.bytes;
}
