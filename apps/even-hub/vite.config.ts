// SPDX-License-Identifier: GPL-3.0-only
import { defineConfig } from 'vite';
import { transformOfficialDaily } from './html-transforms';

// GlanceNative for Even G2 (the only plugin this tree builds). Use `npm run build:official`.
export default defineConfig(() => {
  return {
    base: './',
    // Mandatory HTML transformations are verified (html-transforms.ts): a missing, duplicated or misplaced
    // target fails the build instead of shipping a page with the wrong controls.
    plugins: [{ name: 'official-daily-entry', transformIndexHtml: (html: string, context?: { filename?: string; path?: string }) => transformOfficialDaily(html, context) }],
    build: { outDir: 'dist-official', target: 'es2022', rollupOptions: { input: { daily: 'daily.html' } } },
  };
});
