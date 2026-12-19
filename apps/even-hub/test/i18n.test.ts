import test from 'node:test';
import assert from 'node:assert/strict';
import { currentEnvironment, detectLocale, formatClock, matchLocale, parseStoredEnvironment, serializeEnvironment, setEnvironment, t } from '../src/i18n';
import { localClock } from '../src/daily-hud';

/** 19E.1: language and clock of the plugin (detection order and clock format of i18n.ts). Synthetic dates only. */
const at = (hours: number, minutes: number) => new Date(2026, 11, 15, hours, minutes);

test('the clock follows the app language and the 12/24 h setting, with plain ASCII spaces', () => {
  const cases: Array<[number, number, 'es' | 'en', '12' | '24', string]> = [
    [14, 3, 'es', '24', '14:03'], [14, 3, 'en', '24', '14:03'],
    [14, 3, 'en', '12', '2:03 PM'], [14, 3, 'es', '12', '2:03 p. m.'],
    [0, 3, 'es', '24', '0:03'], [0, 3, 'en', '24', '00:03'],
    [0, 3, 'en', '12', '12:03 AM'], [0, 3, 'es', '12', '12:03 a. m.'],
    [12, 0, 'en', '12', '12:00 PM'], [12, 0, 'es', '12', '12:00 p. m.'],
    [9, 59, 'es', '24', '9:59'], [9, 59, 'en', '24', '09:59'], [23, 59, 'en', '12', '11:59 PM'],
  ];
  for (const [hours, minutes, locale, clock, expected] of cases) {
    const text = formatClock(at(hours, minutes), { locale, clock });
    assert.equal(text, expected, `${hours}:${minutes} ${locale} ${clock}`);
    assert.match(text, /^[\x20-\x7e]+$/, 'no narrow or non-breaking spaces from Intl');
  }
});

test('without a clock format (Android 0.9.x) the clock is exactly the 0.9.x WebView output', () => {
  const date = at(14, 3), legacy = date.toLocaleTimeString(undefined, { hour: 'numeric', minute: '2-digit' });
  assert.equal(formatClock(date), legacy);
  assert.equal(formatClock(date, { locale: 'en' }), legacy);
  assert.equal(formatClock(date, { locale: 'es' }), legacy);
});

test('the HUD clock uses the current environment and goes back to the legacy format when the clock is unknown', () => {
  const date = at(14, 3);
  try {
    assert.equal(setEnvironment({ locale: 'en', clock: '12' }), true);
    assert.equal(localClock(date), '2:03 PM');
    assert.equal(setEnvironment({ locale: 'en', clock: '12' }), false, 'no change, no redraw');
    assert.equal(setEnvironment({ locale: 'es', clock: '24' }), true);
    assert.equal(localClock(date), '14:03');
    assert.equal(setEnvironment({ locale: 'es' }), true);
    assert.equal(currentEnvironment().clock, undefined);
    assert.equal(localClock(date), date.toLocaleTimeString(undefined, { hour: 'numeric', minute: '2-digit' }));
  } finally { setEnvironment({ locale: 'es' }); }
});

test('language detection: en* is English, any other language Spanish, and the documented order of sources', () => {
  for (const tag of ['en', 'EN', 'en-US', 'en_GB', 'en-Latn-US']) assert.equal(matchLocale(tag), 'en', tag);
  for (const tag of ['es', 'es-419', 'es_ES', 'fr-FR', 'de', 'ca', 'pt-BR']) assert.equal(matchLocale(tag), 'es', tag);
  for (const tag of ['', ' ', 'e', 'english', '123', null, undefined, 42, {}]) assert.equal(matchLocale(tag), undefined, String(tag));
  assert.equal(detectLocale(), 'es');
  assert.equal(detectLocale(undefined, undefined, 'en-US'), 'en');
  assert.equal(detectLocale(undefined, 'es-ES', 'en-US'), 'es', 'the host device locale wins over the WebView');
  assert.equal(detectLocale(undefined, undefined, 'fr-FR'), 'es');
  assert.equal(detectLocale('en', 'es', 'es'), 'en', 'the last value from Android wins');
  assert.equal(detectLocale(undefined, 7, 'en'), 'en', 'a malformed device locale is ignored');
});

test('the stored environment has one exact format', () => {
  const raw = serializeEnvironment({ locale: 'en', clock: '12' });
  assert.equal(raw, '{"clock":"12","locale":"en"}');
  assert.deepEqual(parseStoredEnvironment(raw), { locale: 'en', clock: '12' });
  assert.deepEqual(parseStoredEnvironment('{"locale":"es","clock":"24"}'), { locale: 'es', clock: '24' });
  for (const bad of ['', 'x', '[]', 'null', '{"locale":"es"}', '{"locale":"fr","clock":"24"}', '{"locale":"es","clock":"12h"}',
    '{"locale":"es","clock":"24","extra":1}', '{"locale":"es","clock":24}', `{"locale":"es","clock":"24"${' '.repeat(64)}}`])
    assert.equal(parseStoredEnvironment(bad), undefined, bad);
});

test('19E.3: t() reads the table of the current language, fills parameters and keeps Spanish as the default', () => {
  try {
    assert.equal(t('hud.waiting'), 'Sin conexion\nEsperando Android');
    setEnvironment({ locale: 'en', clock: '24' });
    assert.equal(t('hud.waiting'), 'Not connected\nWaiting for Android');
    assert.equal(t('hud.swipe', { page: 2, count: 3 }), '2/3  Swipe');
    assert.equal(t('ctx.line', { line: '{page}' }), 'Line {page}', 'a value is inserted once, never read as a marker');
    assert.equal(t('ctx.line'), 'Line {line}', 'a missing parameter stays visible instead of becoming empty');
  } finally { setEnvironment({ locale: 'es' }); }
});
