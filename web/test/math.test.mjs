import assert from 'node:assert/strict'
import { test } from 'node:test'
import { PARAM_DEFINITIONS } from 'banana-live2d-player'
import { createActor } from '../src/actor.js'
import * as m from '../src/math.js'
import { ARM_LIMITS, ESCALATION, FACE, FRAMING, GESTURE, PIXELS, RAPID, REACTIONS, SLEEPING } from '../src/tuning.js'

const rig = {
  width: 1728, height: 2304, top: 241, centerX: 864, waistY: 984,
  eyes: [[912, 556], [804, 561]], face: { x: 743, y: 378, w: 230, h: 293 },
}
const near = (a, b, d, msg) => assert.ok(Math.abs(a - b) <= d, `${msg ?? ''} ${a} is not within ${d} of ${b}`)

test('the whole head is in the picture at every stage shape, within the limits of the player view', () => {
  for (const [w, h] of [[390, 150], [390, 220], [390, 420], [390, 780], [320, 480], [800, 360]]) {
    const frame = m.frameRig(w, h, rig, FRAMING)
    const [, top] = m.toCanvas(w, frame, h, 864, rig.top)
    const [, chin] = m.toCanvas(w, frame, h, 864, rig.face.y + rig.face.h)
    assert.ok(top >= 0 && chin < h * 0.9, `${w}x${h}: head from ${top} to ${chin}`)
    const v = m.viewFor(w, h, rig, frame)
    assert.ok(v.zoom >= 0.25 && v.zoom <= 4 && Math.abs(v.panX) <= 2 && Math.abs(v.panY) <= 2, `${w}x${h}: ${JSON.stringify(v)}`)
  }
})

test('the view puts a rig point where the shader draws it, and touches map back', () => {
  const [w, h] = [390, 420]
  const frame = m.frameRig(w, h, rig, FRAMING)
  const v = m.viewFor(w, h, rig, frame)
  // The vertex shader of banana-live2d-player 0.18.0.
  const model = rig.width / rig.height, view = w / h
  const sx = view > model ? model / view : 1, sy = view > model ? 1 : view / model
  const px = (((500 / rig.width) * 2 - 1) * sx * v.zoom + v.panX + 1) * w / 2
  const py = (1 - (-((900 / rig.height) * 2 - 1) * sy * v.zoom + v.panY)) * h / 2
  const [x, y] = m.toCanvas(w, frame, h, 500, 900)
  near(x, px, 1e-6)
  near(y, py, 1e-6)
  const [rx, ry] = m.toRig(w, frame, h, x, y)
  near(rx, 500, 1e-6)
  near(ry, 900, 1e-6)
})

test('the backing store obeys both caps and keeps the shape', () => {
  assert.deepEqual(m.canvasSize(100, 200, 3, PIXELS), { width: 200, height: 400 })
  const big = m.canvasSize(1000, 2000, 3, PIXELS)
  assert.ok(big.width * big.height <= PIXELS.maxPixels * 1.01)
  near(big.height / big.width, 2, 0.01)
})

test('a touch on a moved mesh finds the point it had at rest', () => {
  const base = new Float32Array([0, 0, 10, 0, 0, 10, 10, 10])
  const moved = base.map((v, i) => (i % 2 ? v * 2 + 5 : v + 100))
  const tri = new Uint16Array([0, 1, 2, 1, 3, 2])
  assert.deepEqual(m.restPoint(108, 21, base, moved, tri).map((v) => Math.round(v)), [8, 8])
  assert.equal(m.restPoint(99, 10, base, moved, tri), null)
})

test('regions come from the part and the place', () => {
  const b = { w: 200 }
  const at = (id, role, x, y, bounds = b) => m.regionOf({ id, role, bounds }, x, y, rig)
  assert.equal(at('hair_bangs', 'hair_bangs', 912, 556), 'eyes')
  assert.equal(at('hair_bangs', 'hair_bangs', 860, 400), 'head')
  assert.equal(at('face_blend', 'face_extra', 780, 610), 'face')
  assert.equal(at('hair_back_L', 'hair_back_strand', 1200, 1000), 'hair')
  assert.equal(at('head_fin_R', 'head_fin', 640, 560), 'ears')
  assert.equal(at('dragon_L', 'fallback_head', 1000, 300), 'ears')
  assert.equal(at('maid_headdress', 'maid_headdress', 860, 330, { w: 341 }), 'head')
  assert.equal(at('headdress_bow', 'maid_headdress', 1010, 490, { w: 68 }), 'accessory')
  assert.equal(at('body_inner', 'body_inner', 864, 820), 'chest')
  assert.equal(at('body_inner', 'body_inner', 864, 1040), 'skirt')
  assert.equal(at('leg_L', 'lower_body', 900, 1900), 'skirt')
  assert.equal(at('arm_L_waist', 'arm_limb', 1100, 1200), 'arms')
  assert.equal(at('tail_tip', 'whale_tail', 1300, 1300), 'tail')
  assert.equal(at('body_wing_R', 'body_generic', 300, 900), 'tail')
})

test('tap, double tap, long press and drag are told apart', () => {
  const g = m.createGestures(GESTURE)
  g.down(0, 5, 5)
  assert.equal(g.tick(100), null)
  assert.equal(g.move(100, 8, 8), null)
  assert.equal(g.up(120, 8, 8), 'tap')
  g.down(250, 9, 9)
  assert.equal(g.up(300, 9, 9), 'double')
  g.down(400, 9, 9)
  assert.equal(g.up(450, 9, 9), 'tap', 'a third tap starts again')
  g.down(1000, 0, 0)
  assert.equal(g.tick(1000 + GESTURE.longMs), 'long')
  assert.equal(g.tick(2000), null, 'a long press is told once')
  assert.equal(g.move(2100, 1, 0), 'drag', 'and follows the finger from then on')
  assert.equal(g.up(2200, 1, 0), 'end')
  g.down(5000, 0, 0)
  assert.equal(g.move(5010, 40, 0), 'drag')
  assert.equal(g.tick(9000), null)
  assert.equal(g.cancel(), 'end')
  assert.equal(g.up(9100, 0, 0), null)
})

test('repeated touches escalate, a flurry is rapid, and both are forgotten', () => {
  const e = m.createEscalation(ESCALATION)
  assert.deepEqual(e.hit('face', 0), { tier: 0, rapid: false })
  assert.equal(e.hit('face', 1500).tier, 1)
  assert.equal(e.hit('head', 1600).tier, 0)
  e.hit('face', 3000)
  assert.equal(e.hit('face', 4500).tier, 2)
  assert.deepEqual(e.hit('face', 4500 + ESCALATION.memoryMs), { tier: 0, rapid: false })
  let last
  for (let i = 0; i < ESCALATION.rapidCount; i++) last = e.hit('face', 60000 + i * 200)
  assert.equal(last.rapid, true)
})

test('curves start and end at rest', () => {
  assert.equal(m.envelope(0, 200, 1000, 300), 0)
  assert.equal(m.envelope(600, 200, 1000, 300), 1)
  assert.equal(m.envelope(1300, 200, 1000, 300), 0)
  assert.equal(m.envelope(600, 200, Infinity, 300), 1, 'held')
  assert.equal(m.jolt(0), 0)
  near(m.jolt(110), 1, 1e-9)
  assert.ok(m.jolt(900) < 0.01)
  for (let s = 0; s < 500; s += 0.7) assert.ok(Math.abs(m.drift(s, 3)) <= 1)
})

test('an unbent arm is untouched, a bent one keeps its length, and the palm reaches the chest', () => {
  for (const side of [1, -1]) {
    const arm = { side, shoulder: [864 + side * 120, 756], axis: [side * 0.24, 0.9708], length: 690 }
    const base = new Float32Array([...arm.shoulder, 864 + side * 200, 1000, 864 + side * 280, 1400])
    m.bendArm(base, arm, { swing: 0, bend: 0, reach: 1 }).forEach((v, i) => near(v, base[i], 0.05))
    const pose = m.reachFor(arm, 864 + side * 20, 860, ARM_LIMITS)
    const [x, y] = m.palm(arm, pose)
    assert.ok(Math.hypot(x - 864 - side * 20, y - 860) < 60, `palm at ${x}, ${y} for ${JSON.stringify(pose)}`)
  }
})

test('a syllable raises the beat and a steady tone does not', () => {
  const beat = m.createBeat()
  let peak = 0
  for (let i = 0; i < 6; i++) peak = Math.max(peak, beat(1, 1 / 60))
  assert.ok(peak > 0.5)
  let v
  for (let i = 0; i < 240; i++) v = beat(0.6, 1 / 60)
  assert.ok(v < 0.1)
})

test('the reaction tables are complete', () => {
  const ids = new Set()
  const check = (r, where) => {
    assert.match(r.id, /^[a-z][a-z0-9_]{0,31}$/, where)
    assert.ok(!ids.has(r.id), `${r.id} is used twice`)
    ids.add(r.id)
    assert.ok(r.intensity >= 0 && r.intensity <= 1, r.id)
    for (const part of ['face', 'hold', 'away', 'jolt', 'wobble']) {
      for (const [name, v] of Object.entries(r[part] ?? {})) {
        assert.ok(FACE[name], `${r.id}: unknown name ${name}`)
        assert.ok(Number.isFinite(v), `${r.id}: ${name}`)
      }
    }
  }
  assert.deepEqual(Object.keys(REACTIONS), m.REGIONS)
  for (const [region, table] of Object.entries(REACTIONS)) {
    assert.equal(table.tiers.length, 3, region)
    for (const r of [...table.tiers.flat(), ...table.double, table.long]) check(r, region)
  }
  for (const r of [...RAPID, ...SLEEPING]) check(r)
})

test('every reaction makes an event that StageEvent.kt accepts', () => {
  // The same names as StageRegion in StageEvent.kt.
  assert.deepEqual(m.REGIONS, ['head', 'hair', 'face', 'eyes', 'ears', 'chest', 'arms', 'skirt', 'tail', 'accessory', 'miss'])
  const all = [...Object.values(REACTIONS).flatMap((r) => [...r.tiers.flat(), ...r.double, r.long]), ...RAPID, ...SLEEPING]
  for (const { id, intensity } of all) {
    assert.match(id, /^[a-z][a-z0-9_]{0,31}$/)
    assert.ok(intensity >= 0 && intensity <= 1, `${id}: ${intensity}`)
  }
})

test('a pack can make looks up go further, never past the end, and leaves looks down alone', () => {
  const nod = (y, up) => {
    const actor = createActor({ reducedMotion: () => true })
    actor.setPack(undefined, up)
    const params = Object.fromEntries(PARAM_DEFINITIONS.map((d) => [d.id, d.default]))
    params.ParamAngleY = y
    actor.perform(params, 0.016, null)
    return params.ParamAngleY
  }
  assert.ok(Math.abs(nod(9) - 9) < 1e-9)
  assert.ok(nod(9, 3) > 18 && nod(9, 3) < 21)
  assert.ok(nod(4, 3) < nod(9, 3) && nod(9, 3) < nod(20, 3))
  assert.equal(nod(45, 3), 30)
  assert.equal(nod(-14, 3), -14)
})
