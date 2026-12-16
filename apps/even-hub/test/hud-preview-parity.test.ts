import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { contextualView, type HudContext } from '../src/context-hud';
import { formatClock, setEnvironment, t } from '../src/i18n';
import { bare, card } from './support/i18n-corpus';

/**
 * Phase 19E.3, case K: the HUD editor preview in the app shows what the glasses draw. The app's sample strings
 * (hud_sample_*) must equal the plugin's own view of the same synthetic context, in each language: body lines, the
 * caption beside the icon, the page footer and the 12:45 sample clock in 12 and 24 h.
 */
const res = new URL('../../android/app/src/main/res/', import.meta.url);
const strings = (folder: string) => Object.fromEntries([...readFileSync(new URL(`${folder}/strings.xml`, res), 'utf8')
  .matchAll(/<string name="(hud_(?:sample|cat)[a-z0-9_]*)"[^>]*>([^<]*)<\/string>/gu)].map(([, key, value]) => [key, value.replace(/\\n/gu, '\n')]));

const ctx = (template: string, state: string, fields: Record<string, string>, ttl: number | null = null): HudContext =>
  ({ id: card.id, version: card.version, template, state, fields, clockTtlMs: ttl } as HudContext);
const samples = (es: boolean) => ({
  workout: ctx('WORKOUT', 'EXERCISE', { EXERCISE: es ? 'Press de banca' : 'Bench press', SET: '2', SET_TOTAL: '4', REPETITIONS: '12' }),
  rest: ctx('REST', 'REST_ACTIVE', { REMAINING_SECONDS: '45' }, 45_000),
  navigation: ctx('NAVIGATION', 'NAVIGATING', { MANEUVER: 'turn', DIRECTION: 'right', DISTANCE: '150 m', INSTRUCTION: es ? 'Gira a la derecha' : 'Turn right' }),
  transit: ctx('TRANSIT', 'ALIGHTING', { LINE: 'B12', TRANSPORT_MODE: 'bus', INSTRUCTION: es ? 'Baja en la próxima parada' : 'Get off at the next stop' }),
  timer: ctx('TIMER', 'TIMER_ACTIVE', { REMAINING_SECONDS: '45' }, 45_000),
});
// Without a hud_sample_caption_* the preview caption is the category title (hud_cat_*, HudCategory.caption's default).

for (const [locale, folder] of [['es', 'values-es'], ['en', 'values']] as const) {
  test(`case K (${locale}): the app's HUD editor preview equals the glasses view`, () => {
    const app = strings(folder);
    setEnvironment({ locale, clock: '24' });
    try {
      for (const [key, item] of Object.entries(samples(locale === 'es'))) for (const expanded of [false, true]) {
        const view = contextualView(bare, item, expanded, true);
        assert.ok(view, key);
        assert.equal(app[`hud_sample_${key}`], view.lines.join('\n'), `${key} body`);
        const caption = app[`hud_sample_caption_${key}`] ?? app[`hud_cat_${key}`];
        assert.equal(caption, view.label, `${key} caption`);
      }
      assert.equal(app.hud_sample_footer, t('hud.tapPages', { page: 1, count: 2 }));
    } finally { setEnvironment({ locale: 'es' }); }
  });
}

test('case K: the preview clock is formatClock for 12:45 in each language and format (Q3)', () => {
  const at = new Date(2026, 0, 1, 12, 45);
  for (const [locale, folder] of [['es', 'values-es'], ['en', 'values']] as const) {
    const app = strings(folder);
    assert.equal(app.hud_sample_clock_24, formatClock(at, { locale, clock: '24' }), `${locale} 24 h`);
    assert.equal(app.hud_sample_clock_12, formatClock(at, { locale, clock: '12' }), `${locale} 12 h`);
  }
});
