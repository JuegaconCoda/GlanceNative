// Loaders for the shared synthetic fixtures in test/fixtures (phase 18.5B-5, group B).
// Every call parses the file again so a test that mutates its copy cannot leak state into another one.
// The files themselves stay where they are: Gradle (apps/android/app/build.gradle.kts), the Kotlin tests and
// the simulator scenarios read them by path. Nothing here is imported by production code.
import { readFileSync } from 'node:fs';
import { createHash } from 'node:crypto';

const read = (name: string) => readFileSync(new URL(`../fixtures/${name}`, import.meta.url), 'utf8');

/** Signed content snapshot with one synthetic timer card (`content-created.json`). */
export const contentFixture = () => JSON.parse(read('content-created.json'));
/** Content snapshot with the context (HUD) block (`context-hud-created.json`). */
export const contextFixture = () => JSON.parse(read('context-hud-created.json'));
/** Public synthetic pairing vector: `{ request, response, id, ... }` from `durable-auth-v1.tsv`. Never a device key. */
export const authVector = (): Record<string, string> =>
  Object.fromEntries(read('durable-auth-v1.tsv').split(/\r?\n/).filter(l => l && !l.startsWith('#')).map(l => l.split('\t')));
/**
 * The same synthetic keys as an Official (EIO) pairing, the only family the plugin accepts (19E.4): `id` is the EIO
 * derived id and `code` the pairing code. The MAC vectors of the file stay valid for messages that name the EI1 id.
 */
export function officialAuthVector(): Record<string, string> {
  const v = authVector();
  const id = createHash('sha256').update('com.even.intelligence\n').update(Buffer.from(v.request + v.response, 'hex')).digest('hex').slice(0, 32);
  return { ...v, otherId: v.id, id, code: `EIO.${id}.${v.request}.${v.response}` };
}
