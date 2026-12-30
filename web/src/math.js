// Pure maths behind the stage: no DOM, no player, so Node can test it. Rig points are in rig.json pixels.

export const clamp = (v, lo, hi) => Math.min(hi, Math.max(lo, v))
export const smooth = (a, b, x) => {
  const u = clamp((x - a) / (b - a), 0, 1)
  return u * u * (3 - 2 * u)
}
/** Moves now toward goal; rate is per second and the result does not depend on the frame rate. */
export const approach = (now, goal, rate, dt) => now + (goal - now) * (1 - Math.exp(-rate * dt))

// ---- Framing ----

/** Backing store for a w x h CSS canvas. */
export function canvasSize(w, h, dpr, { maxDpr, maxPixels }) {
  const scale = Math.min(dpr, maxDpr, Math.sqrt(maxPixels / Math.max(1, w * h)))
  return { width: Math.max(1, Math.round(w * scale)), height: Math.max(1, Math.round(h * scale)) }
}

/** The part of the rig to show: from just over the head, as far down as the canvas shape allows. */
export function frameRig(w, h, rig, { width, minHeight, headroom }) {
  const full = rig.height - rig.top + 2 * headroom
  const height = clamp((width * h) / w, minHeight, full)
  return { x: rig.centerX, top: rig.top - headroom, height }
}

/** The player's zoom and pan that show `frame` (see frameRig) on a w x h canvas. */
export function viewFor(w, h, rig, frame) {
  const fit = Math.min(w / rig.width, h / rig.height)
  const scale = h / frame.height
  return {
    scale,
    zoom: scale / fit,
    panX: (1 - (2 * frame.x) / rig.width) * ((rig.width * scale) / w),
    panY: ((2 * (frame.top + frame.height / 2)) / rig.height - 1) * ((rig.height * scale) / h),
  }
}

export const toRig = (w, frame, h, x, y) => [frame.x + ((x - w / 2) * frame.height) / h, frame.top + (y * frame.height) / h]
export const toCanvas = (w, frame, h, x, y) => [w / 2 + ((x - frame.x) * h) / frame.height, ((y - frame.top) * h) / frame.height]

// ---- Hit test ----

/** Where (x, y) lies in a deformed mesh, given back as the point it was at rest; null when outside. */
export function restPoint(x, y, base, deformed, triangles) {
  // Last triangle first: it is drawn on top where a bent mesh covers itself.
  for (let i = triangles.length - 3; i >= 0; i -= 3) {
    const a = 2 * triangles[i], b = 2 * triangles[i + 1], c = 2 * triangles[i + 2]
    const ax = deformed[a], ay = deformed[a + 1]
    const bx = deformed[b] - ax, by = deformed[b + 1] - ay
    const cx = deformed[c] - ax, cy = deformed[c + 1] - ay
    const area = bx * cy - by * cx
    if (!area) continue
    const u = ((x - ax) * cy - (y - ay) * cx) / area
    const v = (bx * (y - ay) - by * (x - ax)) / area
    if (u < 0 || v < 0 || u + v > 1) continue
    const w = 1 - u - v
    return [w * base[a] + u * base[b] + v * base[c], w * base[a + 1] + u * base[b + 1] + v * base[c + 1]]
  }
  return null
}

export const REGIONS = ['head', 'hair', 'face', 'eyes', 'ears', 'chest', 'arms', 'skirt', 'tail', 'accessory', 'miss']

const HEAD_ROLES = /^(face|eye|mouth|nose|brow|blush|hair|back_hair|twintail|ahoge|maid_headdress|prop_head|butterfly|glasses|fallback_head)/

/**
 * The body region of a touched part. Decided by the part's role and the rest point (x, y), because
 * bangs, lashes and tint layers overlap the eyes and cheeks. rig: { eyes: [[x, y], [x, y]], face, waistY }.
 */
export function regionOf({ id, role, bounds }, x, y, rig) {
  if (role === 'whale_tail' || /^tail_|wing/.test(id)) return 'tail'
  if (/^(cat_ear|head_fin|ear)$/.test(role) || /^dragon_/.test(id)) return 'ears'
  if (role === 'arm_limb') return 'arms'
  if (!HEAD_ROLES.test(role)) return /^(skirt|cloth|lower|hip|waist)/.test(role) || y > rig.waistY ? 'skirt' : 'chest'
  // Headwear as wide as the face (a maid's band, a cap) is what a pat on the head lands on.
  if (/^(maid_headdress|prop_head|butterfly|glasses|fallback_head)$/.test(role)) return bounds.w < rig.face.w ? 'accessory' : 'head'
  const { face } = rig
  if (rig.eyes.some(([ex, ey]) => ((x - ex) / (0.2 * face.w)) ** 2 + ((y - ey) / (0.13 * face.h)) ** 2 < 1)) return 'eyes'
  if (y < (rig.eyes[0][1] + rig.eyes[1][1]) / 2) return 'head'
  const inFace = Math.abs(x - face.x - face.w / 2) < face.w / 2 && y < face.y + face.h
  return inFace ? 'face' : 'hair'
}

// ---- Gestures ----

/**
 * One finger's tap, double tap, long press and drag. Each call returns an event name or null;
 * tick runs every frame, because a long press is noticed while nothing moves.
 */
export function createGestures({ slop, longMs, doubleMs, doubleSlop }) {
  let down = null // { t, x, y, kind: null | 'long' | 'drag' }
  let last = null // the latest tap
  const far = (a, x, y, d) => Math.hypot(x - a.x, y - a.y) > d
  return {
    down(t, x, y) {
      down = { t, x, y, kind: null }
    },
    move(t, x, y) {
      if (!down || (!down.kind && !far(down, x, y, slop))) return null
      if (!down.kind) down.kind = 'drag'
      return 'drag'
    },
    tick(t) {
      if (!down || down.kind || t - down.t < longMs) return null
      down.kind = 'long'
      return 'long'
    },
    up(t, x, y) {
      const was = down
      down = null
      if (!was) return null
      if (was.kind) return 'end'
      if (last && t - last.t < doubleMs && !far(last, x, y, doubleSlop)) {
        last = null
        return 'double'
      }
      last = { t, x, y }
      return 'tap'
    },
    cancel() {
      const was = down
      down = null
      return was?.kind ? 'end' : null
    },
  }
}

/** Counts touches: tier 0, 1, 2 for the same region touched again and again, rapid for a flurry anywhere. */
export function createEscalation({ memoryMs, tierAt, rapidCount, rapidMs }) {
  let hits = []
  return {
    hit(region, t) {
      hits = hits.filter((h) => t - h.t < memoryMs)
      hits.push({ region, t })
      const same = hits.filter((h) => h.region === region).length
      return {
        tier: tierAt.filter((n) => same >= n).length,
        rapid: hits.filter((h) => t - h.t < rapidMs).length >= rapidCount,
      }
    },
    reset() {
      hits = []
    },
  }
}

// ---- Timing curves ----

/** 0 to 1 over `rise`, 1 until `end` (which may be Infinity), back to 0 over `fall` (all ms). */
export const envelope = (t, rise, end, fall) => smooth(0, rise, t) * (t > end ? 1 - smooth(0, fall, t - end) : 1)
/** A quick start that settles by itself: 0 at 0, 1 after about 110 ms, near 0 after 700 ms. */
export const jolt = (t) => (t <= 0 ? 0 : (t / 110) * Math.exp(1 - t / 110))
/** Slow noise in -1..1; each seed gives its own path. */
export const drift = (sec, seed) =>
  0.5 * Math.sin(sec * 0.53 + seed * 1.7) + 0.32 * Math.sin(sec * 0.91 + seed * 4.1) + 0.18 * Math.sin(sec * 1.73 + seed * 2.9)

// ---- Arms ----

const STEPS = 64
/** Along the arm (0 shoulder, 1 fingertips) the elbow bends between these. */
const ELBOW = [0.33, 0.59]

/** The arm's centre line for a shoulder swing and an elbow bend (radians, positive is toward the body). */
function centreLine(arm, { swing, bend, reach }) {
  const line = { x: [arm.shoulder[0]], y: [arm.shoulder[1]], turn: [] }
  for (let i = 0; i <= STEPS; i++) {
    const t = i / STEPS
    const turn = arm.side * (swing * smooth(0, 0.12, t) + bend * smooth(...ELBOW, t))
    const step = (arm.length / STEPS) * (1 + (reach - 1) * smooth(...ELBOW, t))
    const c = Math.cos(turn), s = Math.sin(turn)
    line.turn.push(turn)
    line.x.push(line.x[i] + (arm.axis[0] * c - arm.axis[1] * s) * step)
    line.y.push(line.y[i] + (arm.axis[0] * s + arm.axis[1] * c) * step)
  }
  return line
}

/** Bends a rest mesh of the arm. arm: { side, shoulder, axis (unit, shoulder to fingers), length }. */
export function bendArm(base, arm, pose) {
  const line = centreLine(arm, pose)
  const out = new Float32Array(base.length)
  const [ux, uy] = arm.axis
  for (let i = 0; i < base.length; i += 2) {
    const dx = base[i] - arm.shoulder[0], dy = base[i + 1] - arm.shoulder[1]
    const along = ((dx * ux + dy * uy) / arm.length) * STEPS
    const j = clamp(Math.floor(along), 0, STEPS)
    const next = Math.min(STEPS, j + 1)
    const turn = line.turn[j] + (line.turn[next] - line.turn[j]) * clamp(along - j, 0, 1)
    const c = Math.cos(turn), s = Math.sin(turn)
    const ax = ux * c - uy * s, ay = ux * s + uy * c
    const across = dy * ux - dx * uy
    const rest = ((along - j) * arm.length) / STEPS
    // Within the line, follow its own (possibly shortened) steps; past its ends go straight on.
    const inside = along >= 0 && along < STEPS
    const px = inside ? line.x[j] + (line.x[j + 1] - line.x[j]) * (along - j) : line.x[j] + ax * rest
    const py = inside ? line.y[j] + (line.y[j + 1] - line.y[j]) * (along - j) : line.y[j] + ay * rest
    out[i] = px - ay * across
    out[i + 1] = py + ax * across
  }
  return out
}

/** Where the palm is in a pose. */
export function palm(arm, pose) {
  const line = centreLine(arm, pose)
  const i = Math.round(0.9 * STEPS)
  return [line.x[i], line.y[i]]
}

/** The pose that brings the palm to (x, y), or as near as a natural arm gets. */
export function reachFor(arm, x, y, { maxSwing, maxOut, maxBend }) {
  let best = null
  // shortcut: a coarse search then a fine one, about 1,500 poses per touch; solve it directly if it shows up in a profile
  const search = (swings, bends, reaches) => {
    for (const swing of swings) for (const bend of bends) for (const reach of reaches) {
      const p = { swing: clamp(swing, -maxOut, maxSwing), bend: clamp(bend, 0, maxBend), reach: clamp(reach, 0.75, 1) }
      const [px, py] = palm(arm, p)
      // Prefer an arm of full length and a low shoulder when several poses reach.
      const cost = Math.hypot(px - x, py - y) + 40 * (1 - p.reach) + 12 * Math.abs(p.swing)
      if (!best || cost < best.cost) best = { ...p, cost }
    }
  }
  const range = (mid, half, n) => Array.from({ length: n }, (_, i) => mid - half + (2 * half * i) / (n - 1))
  search(range((maxSwing - maxOut) / 2, (maxSwing + maxOut) / 2, 12), range(maxBend / 2, maxBend / 2, 14), [0.75, 0.88, 1])
  search(range(best.swing, 0.06, 7), range(best.bend, 0.12, 7), range(best.reach, 0.06, 3))
  const { swing, bend, reach } = best
  return { swing, bend, reach }
}

/** Smoothed loudness and its slow average: `beat` is how far a syllable rises over the average, 0..1. */
export function createBeat() {
  let fast = 0
  let slow = 0
  return (loud, dt) => {
    fast = approach(fast, loud, loud > fast ? 18 : 7, dt)
    slow = approach(slow, loud, 1.5, dt)
    return clamp((fast - slow) * 1.6, 0, 1)
  }
}
