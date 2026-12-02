import test from 'node:test';
import assert from 'node:assert/strict';
import { parseDailyPreferences, serializeDailyPreferences } from '../src/daily-preferences';

// Persisted contract of `<namespace>.durable-preferences.v1` (phase 18.5B-7). daily-ui.test.ts checks the same
// cases through the real startup; these pin the codec on its own.
const valid = '{"auto":true,"hidden":false}';

test('an empty stored value means no preference, not an error', () => {
  assert.equal(parseDailyPreferences(''), undefined);
});

test('exact keys in any order and up to 128 characters are accepted', () => {
  assert.deepEqual(parseDailyPreferences(valid), { auto: true, hidden: false });
  assert.deepEqual(parseDailyPreferences('{"hidden":true,"auto":false}'), { auto: false, hidden: true });
  assert.deepEqual(parseDailyPreferences(valid + ' '.repeat(128 - valid.length)), { auto: true, hidden: false });
});

test('every value outside the format throws the same preferences error', () => {
  for (const raw of [valid + ' '.repeat(129 - valid.length), '{"auto":true,"hidden":false,"x":1}', '{"auto":true}',
    '{"auto":"yes","hidden":false}', '{"auto":true,"hidden":0}', 'null', '[]', 'true', '"text"']) {
    assert.throws(() => parseDailyPreferences(raw), (error: unknown) => error instanceof Error && error.message === 'preferences', raw);
  }
});

test('malformed JSON fails as a parse error, which startup also treats as unreadable', () => {
  assert.throws(() => parseDailyPreferences('{'), SyntaxError);
});

test('the written value is byte-identical to the previous inline JSON.stringify', () => {
  assert.equal(serializeDailyPreferences(true, false), '{"auto":true,"hidden":false}');
  assert.equal(serializeDailyPreferences(false, true), '{"auto":false,"hidden":true}');
  for (const auto of [false, true]) for (const hidden of [false, true])
    assert.deepEqual(parseDailyPreferences(serializeDailyPreferences(auto, hidden)), { auto, hidden });
});
