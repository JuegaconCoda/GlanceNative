import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { en, es, type StringKey } from '../src/strings';
import { localizePage, type LocalizableElement, type TextNodeLike } from '../src/page-text';
import { transformOfficialDaily } from '../html-transforms';
import { setEnvironment, tn } from '../src/i18n';

const keys = Object.keys(es) as StringKey[];
const params = (text: string) => [...text.matchAll(/\{(\w+)\}/g)].map(match => match[1]).sort();
const daily = readFileSync(new URL('../daily.html', import.meta.url), 'utf8');
const notices = readFileSync(new URL('../../../scripts/third-party-notices.mjs', import.meta.url), 'utf8');
const pages: Record<string, string> = { official: transformOfficialDaily(daily, { filename: 'daily.html' }) };

test('case C: both tables have the same keys, no empty text and the same parameters', () => {
  assert.deepEqual(Object.keys(en).sort(), [...keys].sort());
  for (const key of keys) {
    assert.ok(es[key].trim() && en[key].trim(), `${key} is empty`);
    assert.deepEqual(params(en[key]), params(es[key]), `${key}: the parameters differ`);
    assert.doesNotMatch(en[key], /[áéíóúñ¿¡]/i, `${key}: Spanish left in the English table`);
  }
  for (const key of keys.filter(key => key.endsWith('_one'))) assert.ok((key.replace(/_one$/, '_other')) in es, `${key} has no _other`);
});

test('case C: plurals follow the language rule', () => {
  try {
    assert.equal(tn('card.active', 1), '1 aviso activo');
    assert.equal(tn('card.active', 2), '2 avisos activos');
    assert.equal(tn('card.active', 0), '0 avisos activos');
    setEnvironment({ locale: 'en', clock: '24' });
    assert.equal(tn('card.active', 1), '1 active notification');
    assert.equal(tn('card.active', 0), '0 active notifications');
  } finally { setEnvironment({ locale: 'es' }); }
});

/** Text of each marked element of [html]: its first non-empty text segment, outside child tags. */
function marked(html: string): Array<[StringKey, string]> {
  return [...html.matchAll(/<(\w+)\b[^>]*\sdata-i18n="([\w.]+)"[^>]*>([\s\S]*?)<\/\1>/g)].map(([, , key, inner]) =>
    [key as StringKey, inner.split(/<[^>]+>/).find(part => part.trim())?.trim() ?? '']);
}

test('every data-i18n marker of the page (every build of this tree) names a key whose Spanish is exactly the page text', () => {
  for (const [variant, html] of Object.entries(pages)) {
    const found = marked(html);
    assert.ok(found.length >= 30, `${variant}: only ${found.length} markers`);
    for (const [key, text] of found) {
      assert.ok(key in es, `${variant}: unknown key ${key}`);
      assert.equal(text, es[key].trim(), `${variant}: ${key}`);
    }
    for (const [, key] of html.matchAll(/data-i18n-aria="([\w.]+)"/g)) assert.ok(key in es, `${variant}: unknown key ${key}`);
    assert.equal(html.match(/<title>([^<]*)<\/title>/)![1], es['page.title']);
  }
  assert.ok(marked(pages.official).some(([key]) => key === 'page.pairingIntroOfficial') && !marked(pages.official).some(([key]) => key === 'page.pairingIntro'));
  assert.ok(marked(pages.official).some(([key]) => key === 'page.downloadState') && marked(pages.official).some(([key]) => key === 'page.downloadHelp'));
  assert.match(notices, /<summary data-i18n="page\.licenses">Licencias de terceros<\/summary>/);
});

class FakeText implements TextNodeLike { nodeType = 3; constructor(public nodeValue: string | null) {} }
class FakeElement implements LocalizableElement {
  readonly attributes = new Map<string, string>();
  constructor(attributes: Record<string, string>, readonly childNodes: unknown[]) { for (const [k, v] of Object.entries(attributes)) this.attributes.set(k, v); }
  getAttribute(name: string) { return this.attributes.get(name) ?? null; }
  setAttribute(name: string, value: string) { this.attributes.set(name, value); }
}

test('localizePage changes only the own text: spaces, child controls and the address span stay', () => {
  const checkbox = { nodeType: 1 };
  const address = { nodeType: 1, textContent: 'https://example.invalid' };
  const label = new FakeElement({ 'data-i18n': 'page.hidden' }, [checkbox, new FakeText(' ' + es['page.hidden'])]);
  const download = new FakeElement({ 'data-i18n': 'page.downloadState' }, [new FakeText(es['page.downloadState'] + ' '), address]);
  const preview = new FakeElement({ 'data-i18n-aria': 'page.previewLabel', 'aria-label': es['page.previewLabel'] }, []);
  const root = { querySelectorAll: (selector: string) => selector === '[data-i18n]' ? [label, download] : [preview] };
  assert.equal(localizePage(root, key => en[key]), 3);
  assert.equal(label.childNodes[0], checkbox);
  assert.equal((label.childNodes[1] as FakeText).nodeValue, ' Allow receiving notifications while Even App is hidden or the screen is locked');
  assert.equal((download.childNodes[0] as FakeText).nodeValue, 'Don’t have the GlanceNative app for Android? Get it at: ');
  assert.equal(download.childNodes[1], address);
  assert.equal(preview.getAttribute('aria-label'), 'G2 preview');
  // Back to Spanish gives the original nodes; a second pass changes nothing.
  assert.equal(localizePage(root, key => es[key]), 3);
  assert.equal((label.childNodes[1] as FakeText).nodeValue, ' ' + es['page.hidden']);
  assert.equal(localizePage(root, key => es[key]), 0);
});
