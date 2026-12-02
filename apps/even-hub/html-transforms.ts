// Verified HTML transformations used by vite.config.ts (phase 18.5B-4C).
//
// The substitutions are the same ones the build always applied. What changed is that every mandatory one now
// proves it was applied: its target must exist exactly once, and the result is checked afterwards. A transformation
// that does not apply, applies twice, or leaves an invalid page throws, which fails the build instead of silently
// shipping a page that still shows (or hides) the wrong controls. Only daily.html is transformed; any other
// document passes through untouched.

export class HtmlTransformError extends Error {}

const occurrences = (html: string, needle: string | RegExp): number => {
  if (typeof needle === 'string') return needle === '' ? 0 : html.split(needle).length - 1;
  const flags = needle.flags.includes('g') ? needle.flags : needle.flags + 'g';
  return [...html.matchAll(new RegExp(needle.source, flags))].length;
};

/** Replaces [needle] only if it occurs exactly once. The replacement is literal ($ has no special meaning). */
export function replaceExactlyOnce(html: string, needle: string | RegExp, replacement: string, label: string): string {
  const found = occurrences(html, needle);
  if (found !== 1) throw new HtmlTransformError(`HTML transformation "${label}" expected exactly one target but found ${found}.`);
  return html.replace(needle, () => replacement);
}

function expect(condition: boolean, message: string): void {
  if (!condition) throw new HtmlTransformError(`HTML transformation produced an invalid page: ${message}`);
}
const once = (html: string, needle: string | RegExp) => occurrences(html, needle) === 1;
/** True only for the daily document (the single HTML file these transformations know). */
export function isDailyDocument(context?: { filename?: string; path?: string }): boolean {
  return /(^|[\\/])daily\.html$/.test(context?.filename ?? context?.path ?? '');
}

export const AUTO_MARKER = '<!-- automatic-detail -->';
const AUTO_OPTION = '<option value="auto">Automática</option>';
const PAIRING_TEXT = 'En GlanceNative para Android, crea el vínculo';
const PAIRING_PARAGRAPH = 'En GlanceNative para Android, crea el vínculo y usa «Copiar código de vínculo». Pégalo aquí una sola vez.';
const CODE_INPUT = 'id="daily-code" type="password"';

const densitySelect = (html: string) => html.match(/<select id="daily-density">[\s\S]*?<\/select>/)?.[0] ?? '';
const pairingBlock = (html: string) => html.match(/<details id="daily-pairing"[\s\S]*?<\/details>/)?.[0] ?? '';

function applyAutomaticDetail(html: string): string {
  const select = densitySelect(html);
  expect(select !== '' && once(select, AUTO_MARKER), 'the automatic-detail marker must be inside the #daily-density selector');
  return replaceExactlyOnce(html, AUTO_MARKER, AUTO_OPTION, 'automatic detail option');
}
function checkAutomaticDetail(html: string): void {
  expect(once(densitySelect(html), AUTO_OPTION) && once(html, AUTO_OPTION), 'the Automática option must exist once, inside #daily-density');
  expect(!html.includes(AUTO_MARKER), 'the automatic-detail marker must be consumed');
}

/** Official (hub-official): automatic option, no synthetic-turn control, Official wording for the pairing step. */
export function transformOfficialDaily(html: string, context?: { filename?: string; path?: string }): string {
  if (!isDailyDocument(context)) return html;
  let output = applyAutomaticDetail(html);
  output = replaceExactlyOnce(output, PAIRING_TEXT, 'En la app oficial GlanceNative para Android, crea su propio vínculo', 'Official pairing wording');
  checkAutomaticDetail(output);
  expect(once(output, 'id="daily-test-turn"') && once(output, '<button id="daily-test-turn" hidden disabled></button>'), 'the synthetic-turn button must be a single hidden, disabled stub');
  expect(once(output, 'id="daily-test-turn-result"') && once(output, '<p id="daily-test-turn-result" hidden></p>'), 'the synthetic-turn result must be a single hidden stub');
  expect(!/Probar giro sintético|La flecha de prueba/.test(output), 'synthetic-turn text must not remain in the Official page');
  expect(once(pairingBlock(output), 'En la app oficial GlanceNative para Android, crea su propio vínculo') && !output.includes(PAIRING_TEXT),
    'the Official pairing wording must appear once inside the pairing block');
  expect(once(output, CODE_INPUT) && !/<input id="daily-code"[^>]*\bdisabled\b/.test(output), 'the Official pairing field must not be locked');
  return output;
}

