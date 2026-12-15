// Helper for the JVM test DurableProtocolMatrixTest (not collected by `npm test`: no `.test.ts` suffix).
// Parses Kotlin-projected snapshots with the production receiver parser. Input: JSON file [{protocol, body}].
// Synthetic data only; prints fixed PASS lines and never the bodies.
import { copyFileSync, readFileSync } from 'node:fs';
import { parseDailyEnvelope } from '../src/durable-client';

const rows = JSON.parse(readFileSync(process.argv[2], 'utf8')) as { protocol: number; body: string }[];
// 19E.1: optional copy of the synthetic Kotlin projections, to replay them against an older receiver (cross-version check).
if (process.env.EI_MATRIX_DUMP) copyFileSync(process.argv[2], process.env.EI_MATRIX_DUMP);
if (!Array.isArray(rows) || rows.length === 0) throw new Error('no snapshots');
for (const { protocol, body } of rows) {
  if (new TextEncoder().encode(body).length > 16000) throw new Error(`v${protocol}: body above the 16000-byte limit`);
  const parsed = parseDailyEnvelope(body);
  if (parsed.protocol !== protocol) throw new Error(`v${protocol}: parsed as v${parsed.protocol}`);
  console.log(`PASS: v${protocol} cards=${parsed.content.cards.length}`);
}
