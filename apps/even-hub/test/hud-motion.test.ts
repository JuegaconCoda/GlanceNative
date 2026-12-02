import test from 'node:test';
import assert from 'node:assert/strict';
import { hudMotion, hudMotionSteps, type HudFrame, type HudMotionKind } from '../src/daily-hud';

// Phase 18.8: pure rules of the G2 microanimations. Every motion ends on exactly the final frame, a countdown tick
// never animates, and a recovery or first paint shows the final state at once.
const card = (id: string, body: string, extra: Partial<HudFrame> = {}): HudFrame =>
  ({ mode: 'compact', header: 'maps', body, footer: '', hasContent: true, notice: { id, version: 1 }, ...extra });
const NL = String.fromCharCode(10);

test('the kind of motion follows the event, never the countdown', () => {
  const rest = card('n-001', 'Restan 0:42', { template: 'REST', contextState: 'REST_ACTIVE' });
  assert.equal(hudMotion(rest, { ...rest, body: 'Restan 0:41' }), undefined, 'a tick is a text update');
  assert.equal(hudMotion(rest, { ...rest, body: 'Descanso terminado', contextState: 'REST_ENDED' }), 'fade');
  assert.equal(hudMotion(rest, card('n-002', 'Hevy'), 'next'), 'next');
  assert.equal(hudMotion(rest, { ...rest, bubble: '+ chat · Hola' }), 'bubble');
  assert.equal(hudMotion(rest, { ...rest, body: 'Página 2' }, 'down'), 'down');
  assert.equal(hudMotion(rest, { ...rest, body: 'Página 1' }, 'up'), 'up');
  assert.equal(hudMotion(undefined, rest), undefined, 'first paint');
  const recovering: HudFrame = { mode: 'compact', header: 'GLANCENATIVE', body: 'Recuperando conexion', footer: '', hasContent: false };
  assert.equal(hudMotion(recovering, rest, 'next'), undefined, 'after a recovery screen the final state is shown at once');
});

test('every motion ends on exactly the final frame, keeps its container and never adds text', () => {
  const previous = card('n-001', `Linea 1${NL}Linea 2${NL}Linea 3`);
  const frame = card('n-002', `Uno${NL}Dos${NL}Tres`, { bubble: '+ chat · Hola' });
  for (const kind of ['single', 'fade', 'next', 'bubble', 'down', 'up'] as HudMotionKind[]) {
    const steps = hudMotionSteps(previous, frame, kind);
    assert.ok(steps.length >= 2 && steps.length <= 4, `${kind}: few steps`);
    for (const write of steps.at(-1)!) {
      assert.equal(write.content, write.containerID === 1 ? frame.bubble : frame.body, `${kind}: final content`);
      if (write.textColor !== undefined) assert.equal(write.textColor, 4, `${kind}: final brightness`);
    }
    const words = new Set([...frame.body.split(/\s+/u), ...(frame.bubble ?? '').split(/\s+/u)].filter(Boolean));
    for (const step of steps) for (const write of step) {
      assert.ok([1, 2].includes(write.containerID), `${kind}: only head or body`);
      for (const word of write.content.split(/\s+/u).filter(Boolean)) assert.ok(words.has(word), `${kind}: no foreign text (${word})`);
    }
  }
});

test('a custom body brightness is the end point of the fade', () => {
  const frame = card('n-002', 'Hola', { layout: [104, 100, 440, 118, 20, 65, 36, 0, 3] });
  const steps = hudMotionSteps(card('n-001', 'x'), frame, 'fade');
  assert.deepEqual(steps.map(([write]) => write.textColor), [1, 1, 2, 3]);
});
