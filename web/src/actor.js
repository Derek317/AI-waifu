// What she does each frame, as changes to the rig's parameters. No DOM and no player, so Node can run it.
import { PARAM_DEFINITIONS } from 'banana-live2d-player'
import { approach, clamp, createBeat, createEscalation, drift, envelope, jolt, smooth } from './math.js'
import { ARM_SPEED, ESCALATION, FACE, FLINCH, FLUSH, IDLE_ACTIONS, LIFE, RAPID, REACTIONS, SLEEPING, STATES } from './tuning.js'

const RANGE = Object.fromEntries(PARAM_DEFINITIONS.map((d) => [d.id, [d.min, d.max]]))
/** The physics writes these itself, so what is added to them has to come after it. */
const AFTER = new Set(PARAM_DEFINITIONS.filter((d) => d.group === 'physics').map((d) => d.id))
const MOUTH = new Set(['mouth', 'form', 'funnel', 'pucker', 'mouthX'])
const ATTACK = 180
const RELEASE = 420

// Each gesture is an offset on one head angle that starts and ends at 0; u runs from 0 to 1.
export const GESTURES = {
  nod: { name: 'nod', ms: 900, at: (u) => -14 * Math.sin(2 * Math.PI * u) ** 2 },
  shake: { name: 'turn', ms: 1000, at: (u) => 18 * Math.sin(4 * Math.PI * u) * Math.sin(Math.PI * u) },
  tilt: { name: 'tilt', ms: 1200, at: (u) => 14 * Math.sin(Math.PI * u) ** 2 },
}
const quickNod = (amount, ms) => ({ name: 'nod', ms, at: (u) => amount * Math.sin(Math.PI * u) ** 2 })

export function createActor({ random = Math.random, reducedMotion = () => false } = {}) {
  const between = ([lo, hi]) => lo + (hi - lo) * random()
  const escalation = createEscalation(ESCALATION)
  const beat = createBeat()
  const seeds = Object.fromEntries(Object.keys(LIFE.drift).map((name, i) => [name, 10 * random() + i]))

  let clock = 0 // ms, moved on by perform
  let state = 'idle'
  let table = REACTIONS
  let nodUp = 1 // above 1, small looks up go further, for a rig whose whole range is a slight tilt
  let alive = true // the debug switch for idle life
  let playing = [] // { r, start, end, side, point }
  let lastId = null
  let flush = 0
  let gestures = []
  let shut = false // after speech the mouth stays closed (some faces rest open) until the face changes
  let mouthFree = 1 // 0 while she speaks: reactions leave the mouth alone
  let speaking = 0
  let silent = Infinity // how long the voice has been quiet, ms
  let heard = false
  let finger = null // where a finger is, -1..1 from her face
  let pose = {}
  let driftSize = 1
  let glance = { x: 0, y: 0, until: 0, next: 5000 }
  let eyes = { x: 0, y: 0 }
  let head = { x: 0, y: 0 }
  let shift = { goal: 0, now: 0, next: 9000 }
  let nextNod = 4000
  let nextRare = 26000
  let quietSince = 0
  let ponderSide = 1
  let arms = { L: { swing: 0, bend: 0, reach: 1 }, R: { swing: 0, bend: 0, reach: 1 } }
  let after = {}

  const add = (params, name, value) => {
    if (!value) return
    for (const id of FACE[name]) {
      if (AFTER.has(id)) after[id] = (after[id] ?? 0) + value
      else params[id] += value
    }
  }
  const blend = (params, name, value, weight) => {
    for (const id of FACE[name]) params[id] += (value - params[id]) * weight
  }

  function play(r, { side = 0, point = null, held = false } = {}) {
    for (const p of playing) p.end = Math.min(p.end, clock)
    playing.push({ r, start: clock, end: held ? Infinity : clock + (r.attack ?? ATTACK) + r.ms, side, point, held })
  }

  const weight = (p) => envelope(clock - p.start, p.r.attack ?? ATTACK, Math.max(0, p.end - p.start), RELEASE)
  const current = () => playing.findLast((p) => p.end > clock)

  function pick(pool) {
    const fresh = pool.filter((r) => r.id !== lastId)
    const from = fresh.length ? fresh : pool
    return from[Math.floor(random() * from.length)]
  }

  /**
   * A touch on a region. gesture: 'tap' | 'double' | 'long'. side: -1..1, which side of her it is on.
   * point: the touched rest point of the rig. Gives back what to tell the app, or null when she is
   * already busy with a flurry of taps.
   */
  function touch(region, gesture, { side = 0, point = null } = {}) {
    quietSince = clock
    nextRare = clock + 1000 * between(STATES.idle.rare)
    if (gesture !== 'long' && current() && RAPID.includes(current().r)) {
      current().flinch = clock
      return null
    }
    const { tier, rapid } = escalation.hit(region, clock)
    let r
    if (state === 'sleeping') r = pick(SLEEPING)
    else if (rapid) {
      r = pick(RAPID)
      escalation.reset()
    } else if (gesture === 'long') r = table[region].long
    else if (gesture === 'double') r = pick(table[region].double)
    else r = pick(table[region].tiers[tier])
    lastId = r.id
    flush = Math.min(FLUSH.max, flush + (region === 'miss' ? 0 : FLUSH.perTouch))
    play(r, { side, point, held: gesture === 'long' && r === table[region].long })
    return { type: 'touch', region, gesture, reaction: r.id, intensity: clamp(r.intensity + 0.1 * tier, 0, 1) }
  }

  /** The finger of a long press has gone. */
  function release() {
    for (const p of playing) if (p.held && p.end > clock) p.end = Math.max(clock, p.start + (p.r.attack ?? ATTACK) + 250)
  }

  function react(params, p) {
    const { r } = p
    const still = reducedMotion()
    const w = weight(p)
    const t = clock - p.start
    const half = r.then && Number.isFinite(p.end) ? smooth(0.42, 0.62, t / (p.end - p.start)) : 0
    const faces = half ? [[r.face, w * (1 - half)], [r.then, half * w]] : [[r.face, w]]
    for (const [face, fw] of faces) {
      for (const [name, value] of Object.entries(face)) {
        // Blends share the weight, so a value both faces name is not blended twice from her own face.
        blend(params, name, value, fw * (MOUTH.has(name) ? mouthFree : 1))
      }
    }
    if (still) return
    // Which way is away: a touch in the middle still has to pick a side.
    const from = Math.sign(p.side || 1) * Math.max(0.55, Math.abs(p.side))
    for (const [name, v] of Object.entries(r.hold ?? {})) add(params, name, v * w)
    for (const [name, v] of Object.entries(r.away ?? {})) add(params, name, -v * from * w)
    for (const [name, v] of Object.entries(r.jolt ?? {})) add(params, name, v * jolt(t))
    const swing = Math.sin((2 * Math.PI * (r.hz ?? 1) * t) / 1000)
    for (const [name, v] of Object.entries(r.wobble ?? {})) add(params, name, v * swing * w)
    if (r.look) {
      add(params, 'eyeX', 0.55 * r.look * (finger ? 0 : p.side) * w)
    }
    if (p.flinch !== undefined) for (const [name, v] of Object.entries(FLINCH)) add(params, name, v * jolt(clock - p.flinch))
  }

  function live(params, dt) {
    const s = STATES[state]
    const busy = playing.some((p) => p.end > clock) || finger || speaking
    const sec = clock / 1000
    // Pose and slow wandering.
    for (const name of new Set([...Object.keys(pose), ...Object.keys(s.pose)])) {
      pose[name] = approach(pose[name] ?? 0, s.pose[name] ?? 0, LIFE.poseSpeed, dt)
      add(params, name, pose[name])
    }
    driftSize = approach(driftSize, s.drift, LIFE.poseSpeed, dt)
    for (const [name, size] of Object.entries(LIFE.drift)) add(params, name, size * driftSize * drift(sec, seeds[name]))
    if (clock > shift.next) {
      shift.next = clock + 1000 * between(LIFE.shift.every)
      shift.goal = shift.goal > 0 ? -between([0.5, 1]) : between([0.5, 1])
    }
    shift.now = approach(shift.now, state === 'sleeping' ? 0 : shift.goal, LIFE.shift.speed, dt)
    for (const name of ['bodyTilt', 'slide', 'tilt']) add(params, name, LIFE.shift[name] * shift.now)

    // Where the eyes wander.
    if (s.ponder) {
      if (clock > glance.next) {
        glance.next = clock + 1000 * between(s.ponder)
        ponderSide = -ponderSide
      }
      glance.x = (ponderSide * LIFE.ponder.eyeX) / LIFE.glance.eyeX
      glance.y = LIFE.ponder.eyeY / LIFE.glance.eyeY
      glance.until = clock + 1
    } else if (s.glance && clock > glance.next) {
      const holdMs = between(LIFE.glance.holdMs)
      glance = { x: random() < 0.5 ? -between([0.5, 1]) : between([0.5, 1]), y: between([-1, 1]), until: clock + holdMs, next: clock + holdMs + 1000 * between(s.glance) }
    }
    const aside = !busy && clock < glance.until
    for (const axis of ['x', 'y']) {
      eyes[axis] = approach(eyes[axis], aside ? glance[axis] : 0, LIFE.glance.eyeSpeed, dt)
      head[axis] = approach(head[axis], aside ? glance[axis] : 0, LIFE.glance.headSpeed, dt)
    }
    add(params, 'eyeX', LIFE.glance.eyeX * eyes.x)
    add(params, 'eyeY', LIFE.glance.eyeY * eyes.y)
    add(params, 'turn', LIFE.glance.turn * head.x)
    add(params, 'nod', LIFE.glance.nod * head.y)

    if (s.nods && clock > nextNod) {
      nextNod = clock + 1000 * between(s.nods)
      if (!busy) gestures.push({ ...quickNod(LIFE.listenNod.nod, LIFE.listenNod.ms), start: clock })
    }
    if (s.rare && !busy && clock > nextRare) {
      nextRare = clock + 1000 * between(s.rare)
      idle(clock - quietSince > 1000 * LIFE.yawnAfter && random() < 0.5 ? 'yawn' : ['smile', 'hum', 'stretch', 'tuck'][Math.floor(random() * 4)])
    }
  }

  const idle = (name) => Object.hasOwn(IDLE_ACTIONS, name) && play(IDLE_ACTIONS[name], { side: random() < 0.5 ? -1 : 1 })

  function talk(params, loud, dt) {
    const s = LIFE.speech
    const up = beat(loud ?? 0, dt)
    silent = loud > 0.05 ? 0 : silent + 1000 * dt
    if (loud > 0.05) heard = true
    // A pause, or the end, after something was said.
    if (heard && silent > s.gapMs) {
      heard = false
      gestures.push({ ...quickNod(s.sentenceNod, s.sentenceMs), start: clock })
    }
    speaking = approach(speaking, loud === null ? 0 : 1, 5, dt)
    if (speaking < 0.01) speaking = 0
    if (!speaking) return
    for (const name of ['nod', 'brow', 'bodyNod', 'rise']) add(params, name, s[name] * up * speaking)
    add(params, 'tilt', s.tiltDrift * drift(clock / 520, 7) * speaking)
  }

  /**
   * Runs before each physics step. params: the player's values so far, changed in place.
   * mouth: null when she is silent, else { loud, open, shape: { ParamMouthForm, ... } }.
   */
  function perform(params, dt, mouth) {
    clock += 1000 * dt
    after = {}
    const still = reducedMotion()
    if (!still) {
      if (alive) live(params, dt)
      talk(params, mouth && mouth.loud, dt)
    }
    if (mouth) shut = true
    mouthFree = approach(mouthFree, mouth ? 0 : 1, mouth ? 25 : 8, dt)
    if (shut) params.ParamMouthOpenY = 0

    flush = Math.max(0, flush - FLUSH.fadePerSec * dt)
    for (const id of FACE.blush) params[id] += flush
    playing = playing.filter((p) => clock < p.end + RELEASE)
    for (const p of playing) react(params, p)

    gestures = gestures.filter((g) => clock < g.start + g.ms)
    if (!still) for (const g of gestures) add(params, g.name, g.at((clock - g.start) / g.ms))

    if (mouth) {
      params.ParamMouthOpenY = mouth.open
      for (const [id, v] of Object.entries(mouth.shape)) params[id] += (v - params[id]) * mouth.loud
    }
    for (const [id, [lo, hi]] of Object.entries(RANGE)) params[id] = clamp(params[id], lo, hi)
    const top = RANGE.ParamAngleY[1]
    if (params.ParamAngleY > 0) params.ParamAngleY = top * (1 - (1 - params.ParamAngleY / top) ** nodUp)
  }

  /** Runs after the physics step, on its result. */
  function finish(out) {
    for (const [id, v] of Object.entries(after)) out[id] = clamp(out[id] + v, ...RANGE[id])
  }

  /**
   * Eases both arms toward what the current reaction asks for. solve(side, place) gives the pose that
   * takes that hand ('L' is the one on the right of the picture) to a named place or a rig point.
   */
  function moveArms(dt, solve) {
    const p = reducedMotion() ? null : current()
    for (const hand of ['L', 'R']) {
      let goal = null
      if (p?.r.arms) {
        const near = (p.side || 1) > 0 ? 'L' : 'R'
        if (hand === near || !p.r.one) {
          const cover = p.r.arms === 'cover'
          p.poses ??= {}
          goal = p.poses[hand] ??= solve(hand, cover ? (hand === near && p.point) || 'chest' : p.r.arms)
        }
      }
      const arm = arms[hand]
      for (const key of ['swing', 'bend', 'reach']) arm[key] = approach(arm[key], goal ? goal[key] : key === 'reach' ? 1 : 0, goal ? ARM_SPEED : ARM_SPEED * 0.6, dt)
      if (!goal && arm.bend < 0.002 && Math.abs(arm.swing) < 0.002) arms[hand] = { swing: 0, bend: 0, reach: 1 }
    }
    return arms
  }

  /** The push on hair and cloth right now, for the player's setExternalForce; null when there is none. */
  function push() {
    const p = current()
    if (!p?.r.shake || reducedMotion() || clock - p.start > 700) return null
    return { gravityX: 0, gravityY: 0, impulseX: -Math.sign(p.side || 1) * p.r.shake * jolt(clock - p.start), impulseY: 0.4 * p.r.shake * jolt(clock - p.start) }
  }

  return {
    perform, finish, moveArms, push, touch, release, idle,
    /** Her face changed: a mouth kept shut after speech may open again. */
    faceChanged: () => (shut = false),
    setState(name) {
      state = name
      quietSince = clock
      glance = { x: 0, y: 0, until: 0, next: clock + 2500 }
      nextNod = clock + 1500
      nextRare = clock + 1000 * between(STATES.idle.rare)
    },
    setAlive: (on) => (alive = on),
    setFinger: (at) => (finger = at),
    /** Another character: her own table, and nothing left over from the last one. */
    setPack(overrides, up = 1) {
      nodUp = up
      table = { ...REACTIONS, ...overrides?.reactions }
      playing = []
      flush = 0
      escalation.reset()
      arms = { L: { swing: 0, bend: 0, reach: 1 }, R: { swing: 0, bend: 0, reach: 1 } }
    },
    gesture(name) {
      if (Object.hasOwn(GESTURES, name)) gestures = [{ ...GESTURES[name], start: clock }]
    },
    status: () => ({ reaction: current()?.r.id ?? null, flush, state, clock }),
  }
}
