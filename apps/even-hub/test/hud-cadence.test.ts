import assert from 'node:assert/strict';
import test from 'node:test';
import { HudCadence } from '../src/hud-cadence';

test('a fixed card uses fewer signed snapshots while timers and directions keep the same cadence', () => {
  function reads(timeSensitive: boolean): number {
    const cadence = new HudCadence();
    let count = 0;
    for (let time = 0; time < 20_000; count++) time += cadence.interval(true, timeSensitive, count === 0);
    return count;
  }
  assert.equal(reads(false), 12);
  assert.equal(reads(true), 20);
  const cadence = new HudCadence();
  assert.deepEqual(Array.from({ length: 4 }, () => cadence.interval(true, false, false)), [1000, 1000, 2000, 2000]);
  assert.equal(cadence.interval(true, false, true), 1000);
  assert.equal(cadence.interval(false, false, false), 5000);
  cadence.reset();
  assert.equal(cadence.interval(true, true, false), 1000);
});
