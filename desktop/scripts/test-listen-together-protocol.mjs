// Listen-together wire protocol helpers (Android-aligned ExoPlayer ints)
import assert from 'node:assert/strict'
import { desktopRepeatToWire, wireRepeatToDesktop } from '../src/stores/listenTogether/protocol.ts'

assert.equal(desktopRepeatToWire('off'), 0)
assert.equal(desktopRepeatToWire('one'), 1)
assert.equal(desktopRepeatToWire('all'), 2)
assert.equal(desktopRepeatToWire(undefined), 0)
assert.equal(wireRepeatToDesktop(0), 'off')
assert.equal(wireRepeatToDesktop(1), 'one')
assert.equal(wireRepeatToDesktop(2), 'all')
assert.equal(wireRepeatToDesktop(null), null)
assert.equal(wireRepeatToDesktop(99), null)

assert.equal(wireRepeatToDesktop(NaN), null)
assert.equal(wireRepeatToDesktop(undefined), null)
for (const mode of ['off', 'one', 'all']) {
  assert.equal(wireRepeatToDesktop(desktopRepeatToWire(mode)), mode)
}

console.log('test-listen-together-protocol: ok')
