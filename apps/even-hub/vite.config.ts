import { defineConfig } from 'vite';
import { transformOfficialDaily } from './html-transforms';

// GlanceNative for Even G2: this public tree builds only the Official plugin (mode `hub-official`).
export default defineConfig(({ mode }) => {
  if (mode !== 'hub-official') throw new Error('Use `npm run build:official`: this tree only contains the Official plugin.');
  return {
    base: './',
    define: { __EI_OFFICIAL_HUB__: 'true' },
    // Mandatory HTML transformations are verified (html-transforms.ts): a missing, duplicated or misplaced
    // target fails the build instead of shipping a page with the wrong controls.
    plugins: [{ name: 'official-daily-entry', transformIndexHtml: (html: string, context?: { filename?: string; path?: string }) => transformOfficialDaily(html, context) }],
    build: { outDir: 'dist-official', target: 'es2022', rollupOptions: { input: { daily: 'daily.html' } } },
  };
});
