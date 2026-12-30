import { createPlayer, EXPRESSION_PRESETS, loadRigFromUrl, resolveRole, VOWEL_PRESETS } from 'banana-live2d-player'
import { buildVisemeTimeline, findSegmentAt, scaleTimeline } from 'banana-live2d-player/lipsync'
import { loadPinyin } from 'banana-live2d-player/lipsync/pinyin'
import { createActor, GESTURES } from './actor.js'
import { approach, bendArm, canvasSize, clamp, createGestures, frameRig, reachFor, REGIONS, regionOf, restPoint, toCanvas, toRig, viewFor } from './math.js'
import { ARM_LIMITS, FRAMING, GESTURE, HANDS, IDLE_ACTIONS, MESH, PACKS, PIXELS } from './tuning.js'

const canvas = document.getElementById('stage')
let player
let shown // address of the loaded character, see webglcontextrestored
let rig // what the hit test, framing and arms need to know about the loaded character
let frame // the part of the rig now shown, see frameRig

function report(error) {
  console.error(error)
  document.getElementById('error').textContent = String(error?.message ?? error)
}
addEventListener('error', (e) => report(e.error ?? e.message))
addEventListener('unhandledrejection', (e) => report(e.reason))

const preset = (id) => EXPRESSION_PRESETS.find((e) => e.id === id)
// Resting faces the built-ins lack.
const OWN_PRESETS = [
  { id: 'listening', name: 'Listening', params: { ParamBrowLY: 0.3, ParamBrowRY: 0.3, ParamEyeLOpen: 1.08, ParamEyeROpen: 1.08, ParamMouthForm: 0.4 } },
  { id: 'sleeping', name: 'Sleeping', params: { ...preset('sleepy').params, ParamEyeLOpen: 0, ParamEyeROpen: 0, ParamMouthOpenY: 0 } },
]
const STATE_FACES = {
  idle: 'default', listening: 'listening', thinking: 'focused', speaking: 'default',
  happy: 'happy', oops: 'shy', sleeping: 'sleeping',
}

const MOUTH_SHAPE = ['ParamMouthForm', 'ParamMouthFunnel', 'ParamMouthPucker']
const VOWELS = Object.fromEntries(VOWEL_PRESETS.map((v) => [v.id, v.params]))

let state = 'idle'
let expression = null // set by a reply; wins over the state's face until the state changes
let loads = Promise.resolve()
let pending = 0
let speech = null
const reducedMotion = matchMedia('(prefers-reduced-motion: reduce)')
const actor = createActor({ reducedMotion: () => reducedMotion.matches })

const applyFace = () => player?.setExpression(expression ?? STATE_FACES[state])

function endSpeech() {
  speech = null
}

/** What the voice does to the mouth right now; null when she is silent. */
function mouthNow() {
  const now = performance.now()
  if (speech && now - speech.start >= speech.durationMs) endSpeech()
  if (!speech) return null
  const t = now - speech.start
  const loud = Math.min(1, Math.max(0, Number(speech.envelope[Math.floor(t / speech.stepMs)]) || 0))
  const open = loud < 0.02 ? 0 : loud
  const viseme = speech.timeline && findSegmentAt(speech.timeline, t)?.viseme
  const vowel = VOWELS[viseme] ?? VOWELS.A
  // A pause in the text that is still audible opens only a little.
  return { loud: open, open: open * (vowel.ParamMouthOpenY || 0.3), shape: Object.fromEntries(MOUTH_SHAPE.map((id) => [id, vowel[id]])) }
}

// ---- The character ----

const FRONT = '#front'
const alphas = new Map() // image address -> { w, h, a }: a small copy of its transparency, for the hit test

/** Loads a part's picture for the player and keeps its transparency. A forearm's copy loses its shoulder. */
async function loadImage(src) {
  const img = new Image()
  img.src = src
  await img.decode()
  const w = Math.min(96, img.width), h = Math.min(96, img.height)
  const small = new OffscreenCanvas(w, h).getContext('2d', { willReadFrequently: true })
  small.drawImage(img, 0, 0, w, h)
  const { data } = small.getImageData(0, 0, w, h)
  alphas.set(src, { w, h, a: Uint8Array.from({ length: w * h }, (_, i) => data[4 * i + 3]) })
  if (!src.endsWith(FRONT)) return img
  const cut = Object.assign(document.createElement('canvas'), { width: img.width, height: img.height })
  const g = cut.getContext('2d')
  g.drawImage(img, 0, 0)
  const fade = g.createLinearGradient(0, img.height * 0.3, 0, img.height * 0.42)
  fade.addColorStop(0, '#000')
  fade.addColorStop(1, '#0000')
  g.globalCompositeOperation = 'destination-out'
  g.fillStyle = fade
  g.fillRect(0, 0, img.width, img.height)
  return cut
}

/**
 * Layers for a turned or raised head that this player puts in the wrong place, so they are never shown: shading that
 * lands as a dark patch across the nose and mouth, and Claude's extra lock of hair, a see-through second head of hair.
 */
const MISPLACED = /^(face_((sky|left|right|cast|left_cast|right_cast)$|rise|zenith|leftsky|jaw|underturn|sky_line|sky_contour)|mouth_closed_rise$|hair_back_R_temple$)/

/** Gives back the landmarks and adds what the pack lacks: a tail that swings, and forearms that pass before the body. */
function prepareRig(manifest, pack) {
  const parts = manifest.parts
  const byId = Object.fromEntries(parts.map((p) => [p.id, p]))
  // The packs name no role for their tails, which leaves them stiff.
  for (const p of parts) if (/^tail_/.test(p.id)) p.role = 'whale_tail'
  for (const p of parts) {
    if (MISPLACED.test(p.id)) p.visible = false
    if (p.meshCols * p.meshRows > MESH.overCells && !/^(eye|mouth|brow|blush|nose)/.test(p.id)) {
      p.meshCols = Math.round(p.meshCols * MESH.keep)
      p.meshRows = Math.round(p.meshRows * MESH.keep)
    }
  }
  const face = byId.face_base.bounds
  const eyes = [manifest.eyeLCenter, manifest.eyeRCenter]
  const heads = parts.filter((p) => p.group === 'hair' || p.group === 'head')
  const capes = parts.filter((p) => /cape/.test(p.id)).map((p) => p.zIndex)
  const arms = {}
  for (const [hand, side] of [['L', 1], ['R', -1]]) {
    const { pivot, bounds: b, ...arm } = byId[`arm_${hand}`]
    // Arms hang down and out, so the fingers are in the lower outer corner.
    const tip = [side > 0 ? b.x + b.w * 0.8 : b.x + b.w * 0.2, b.y + b.h]
    const length = Math.hypot(tip[0] - pivot[0], tip[1] - pivot[1])
    arms[hand] = { side, shoulder: pivot, length, axis: [(tip[0] - pivot[0]) / length, (tip[1] - pivot[1]) / length] }
    // The arms are drawn behind the body and the face. Raised, a copy of the forearm is drawn over both,
    // but under a cape, which has to hide where the copy begins.
    parts.push({ ...arm, pivot, bounds: b, id: `arm_${hand}_front`, src: arm.src + FRONT, zIndex: Math.min(900, ...capes) + 0.01 * side - 0.02, opacity: 0 })
  }
  return {
    width: manifest.canvasWidth, height: manifest.canvasHeight, face, eyes, arms,
    centerX: face.x + face.w / 2,
    top: Math.min(...heads.map((p) => p.bounds.y)),
    waistY: byId.skirt_pleated.bounds.y,
    hands: { ...HANDS, ...PACKS[pack.id]?.hands },
    // Drawn last is touched first.
    touch: parts.filter((p) => p.visible).sort((a, b) => b.zIndex - a.zIndex).map((p) => ({ id: p.id, src: p.src, bounds: p.bounds, role: resolveRole(p).role, clip: p.clipBy, outside: p.clipInvert })),
  }
}

/** A hand's pose for a named place or a rig point. */
function solveArm(hand, place) {
  const arm = rig.arms[hand]
  const chin = rig.face.y + rig.face.h
  const at = typeof place === 'string' && rig.hands[place]
  const [x, y] = at ? [rig.centerX + arm.side * at.x * rig.face.w, chin + at.y * (rig.waistY - chin)] : place
  return reachFor(arm, x, y, ARM_LIMITS)
}

let arms = { L: null, R: null }
let armsKey = ''

const NO_VERTICES = new Float32Array(0)
const warped = new Set() // face overlays whose mesh was worked out in this frame
const twins = new WeakMap() // face overlay -> the first overlay with the same rest mesh

function twinOf(renderer, part) {
  if (!twins.has(part)) {
    const same = (p) => p.role === part.role && p.basePositions.length === part.basePositions.length && p.basePositions.every((v, i) => v === part.basePositions[i])
    twins.set(part, renderer.parts.filter(same))
  }
  return twins.get(part).find((p) => warped.has(p))
}

/**
 * Two changes to how the player (0.18.0, private API) moves a part's mesh. Check both after an upgrade.
 * - Arms: it can only swing them by 14 degrees at the shoulder, so their mesh is bent first.
 * - Face overlays: a rig has a dozen, most on the same mesh, many invisible, and while her head is
 *   turned they were two thirds of all the work of a frame. Each mesh is now worked out once.
 */
function patchDeform(renderer) {
  const deform = renderer.deformPart.bind(renderer)
  renderer.deformPart = (part, ...rest) => {
    const overlay = part.role === 'face_extra'
    if (rest.length === 2 && (overlay || part.meta.src.endsWith(FRONT))) {
      const base = part.basePositions
      part.basePositions = NO_VERTICES // everything but the mesh: its opacity, above all
      try {
        deform(part, ...rest)
      } finally {
        part.basePositions = base
      }
      if (!(part.liveOpacity > 0)) return
      const twin = overlay && twinOf(renderer, part)
      if (twin) return part.deformedPositions.set(twin.deformedPositions)
      if (overlay) warped.add(part)
    }
    const hand = part.role === 'arm_limb' && (part.sideSign < 0 ? 'R' : 'L')
    const pose = hand && arms[hand]
    if (!pose || (!pose.bend && !pose.swing)) return deform(part, ...rest)
    const base = part.basePositions
    part.basePositions = bendArm(base, rig.arms[hand], pose)
    try {
      return deform(part, ...rest)
    } finally {
      part.basePositions = base
    }
  }
}

function moveArms(dt) {
  arms = actor.moveArms(dt, solveArm)
  const key = JSON.stringify(arms)
  if (key === armsKey) return
  armsKey = key
  player.renderer.markHead9AxisDirty() // the player would skip a frame whose parameters did not change
  for (const hand of ['L', 'R']) player.setPartState(`arm_${hand}_front`, { opacity: clamp(arms[hand].bend / 0.5, 0, 1) })
}

/** Runs the actor around each physics step, so hair and cloth react to what she does. */
function addActor() {
  const update = player.physics.update.bind(player.physics)
  player.physics.update = (dt, input, config, blink) => {
    actor.perform(input, dt, mouthNow())
    const out = update(dt, input, config, blink, actor.push() ?? undefined)
    actor.finish(out)
    return out
  }
  const render = player.renderer.render.bind(player.renderer)
  player.renderer.render = (params, options) => {
    warped.clear()
    render(params, options, canvasSize(canvas.clientWidth, canvas.clientHeight, devicePixelRatio, PIXELS))
  }
}

/** Moves the view toward the framing this canvas shape calls for. */
function moveView(dt) {
  const w = canvas.clientWidth, h = canvas.clientHeight
  if (!w || !h) return
  const goal = frameRig(w, h, rig, FRAMING)
  frame = frame ? { ...goal, height: approach(frame.height, goal.height, FRAMING.speed, dt) } : goal
  player.setView(viewFor(w, h, rig, frame))
}

let lastFrame = 0
let running = 0
function loop(now) {
  running = requestAnimationFrame(loop)
  if (now - lastFrame < 1000 / (held || actor.status().reaction ? PIXELS.maxFps : PIXELS.calmFps) - 2) return
  const dt = Math.min(0.1, (now - lastFrame) / 1000)
  lastFrame = now
  const event = gestures.tick(now)
  if (event) onGesture(event, held.x, held.y)
  moveView(dt)
  moveArms(dt)
  player.step(dt, now / 1000)
}
function run() {
  cancelAnimationFrame(running)
  running = 0
  if (!player || document.hidden) return
  lastFrame = performance.now()
  running = requestAnimationFrame(loop)
}
document.addEventListener('visibilitychange', run)

// The player drops the character with the WebGL context and does not load it again. Its own listener runs
// after this one, but before the first file of the load has arrived.
canvas.addEventListener('webglcontextrestored', () => {
  loads = loads.then(() => shown && loadCharacter(shown)).catch(report)
})

async function loadPack(base) {
  const res = await fetch(new URL('pack.json', base))
  if (!res.ok) throw new Error(`pack.json: HTTP ${res.status}`)
  return res.json()
}

async function loadCharacter(baseUrl) {
  const base = new URL(baseUrl.replace(/\/*$/, '/'), location.href)
  const [pack, manifest] = await Promise.all([loadPack(base), loadRigFromUrl(new URL('rig.json', base).href)])
  // The signature mood is her own face. GPT's pack calls hers "poise"; it comes first in every pack.
  if (pack.expressions?.length && !pack.expressions.some((e) => e.id === 'signature')) pack.expressions[0].id = 'signature'
  // The player reads expressions only from the manifest, and a rig may bring none of its own.
  const all = [...EXPRESSION_PRESETS, ...OWN_PRESETS, ...(manifest.expressions ?? []), ...(pack.expressions ?? [])]
  manifest.expressions = [...new Map(all.map((e) => [e.id, e])).values()]
  const next = prepareRig(manifest, pack)
  if (player) await player.loadManifest(manifest, pack.render)
  else {
    player = await createPlayer(canvas, { manifest, renderConfig: pack.render, onError: report, loadImage, cursorFollow: false, autoPlay: false })
    patchDeform(player.renderer)
    addActor()
    calm()
  }
  rig = next
  shown = baseUrl
  for (const src of alphas.keys()) if (!rig.touch.some((p) => p.src === src)) alphas.delete(src)
  if (!applyFace()) {
    expression = null
    applyFace()
  }
  // The player keeps the last character's textures (60 to 80 MB); a phone needs that memory more.
  for (const old of player.renderer.rigCache.splice(1)) player.renderer.releaseParts(old.parts)
  actor.setPack(PACKS[pack.id], pack.nodUp)
  frame = null
  run()
  document.getElementById('error').textContent = ''
  if (debug) Object.assign(window, { player, actor, probe: { rig: () => rig, frame: () => frame, arms: () => arms, hit } })
  console.log(`Loaded ${pack.id}: ${manifest.expressions.map((e) => e.id).join(', ')}`)
}

window.stage = {
  /** Loads the character whose folder (rig.json, pack.json, parts/) is at baseUrl. */
  load(baseUrl) {
    pending++
    const done = loads.then(() => loadCharacter(baseUrl)).finally(() => pending--)
    loads = done.catch(() => {})
    return done
  },

  /** Returns false when the character has no such expression. During a load it is kept and tried afterwards. */
  setExpression(id) {
    if (!pending && !player?.setExpression(id)) return false
    expression = id
    actor.faceChanged()
    return true
  },

  gesture: actor.gesture,

  /** Repeating the current state changes nothing, so a reply's expression survives it. */
  setState(name) {
    if (name === state || !Object.hasOwn(STATE_FACES, name)) return
    state = name
    expression = null
    actor.faceChanged()
    actor.setState(name)
    applyFace()
  },

  /** envelope: loudness 0..1, one value per stepMs, starting now. */
  speak(text, durationMs, envelope, stepMs) {
    if (!(durationMs > 0 && stepMs > 0)) return endSpeech()
    const mine = (speech = { start: performance.now(), durationMs, envelope, stepMs, timeline: null })
    buildVisemeTimeline(String(text)).then((tl) => {
      if (tl.totalMs > 0) mine.timeline = scaleTimeline(tl, durationMs / tl.totalMs)
    }, report)
  },

  stopSpeaking: endSpeech,

  /** Plays what a touch on this region would, and tells the app. */
  touch(region, gesture = 'tap') {
    if (REGIONS.includes(region) && ['tap', 'double', 'long'].includes(gesture)) touched({ region }, gesture)
    if (gesture === 'long') setTimeout(actor.release, 1500)
  },

  /** For debugging: idle wandering, glances and rare actions on or off. */
  setIdleLife: actor.setAlive,
}

// ---- Touch ----

/** The rest point of a part's visible paint under a rig point, or null. */
function paintAt(part, x, y) {
  const mesh = part && player.renderer.getPartPositions(part.id)
  const at = mesh && restPoint(x, y, mesh.base, mesh.deformed, player.renderer.getPartTriangles(part.id))
  if (!at) return null
  const { bounds: b } = part
  const alpha = alphas.get(part.src)
  const u = clamp(Math.floor(((at[0] - b.x) / b.w) * alpha.w), 0, alpha.w - 1)
  const v = clamp(Math.floor(((at[1] - b.y) / b.h) * alpha.h), 0, alpha.h - 1)
  return alpha.a[v * alpha.w + u] < 100 ? null : at
}

/** The region under a point of the canvas, with the touched rest point; a finger covers its near misses. */
function hit(x, y) {
  const near = Array.from({ length: 8 }, (_, i) => [x + GESTURE.fingerPx * Math.cos((i * Math.PI) / 4), y + GESTURE.fingerPx * Math.sin((i * Math.PI) / 4)])
  for (const [cx, cy] of [[x, y], ...near]) {
    const [rx, ry] = toRig(canvas.clientWidth, frame, canvas.clientHeight, cx, cy)
    for (const part of rig.touch) {
      if (!(player.renderer.getPartLiveOpacity(part.id) > 0.3)) continue
      const at = paintAt(part, rx, ry)
      if (!at) continue
      // Some layers only repaint what lies under them, and show only there.
      if (part.clip && !paintAt(rig.touch.find((p) => p.id === part.clip), rx, ry) !== !!part.outside) continue
      return { region: regionOf(part, at[0], at[1], rig), part: part.id, point: at }
    }
  }
  return { region: 'miss' }
}

function touched({ region, part, point }, gesture, x) {
  const side = x === undefined ? (Math.random() < 0.5 ? -1 : 1) : clamp((x - canvas.clientWidth / 2) / (0.3 * canvas.clientWidth), -1, 1)
  const event = actor.touch(region, gesture, { side, point })
  if (debug) showTouch({ region, part, point, gesture, reaction: event?.reaction })
  // Only there in the app: StageView.kt adds it for this page's origin.
  if (event) window.stageEvents?.postMessage(JSON.stringify(event))
}

/** Looks at a point of the canvas; null looks ahead again. */
function lookAt(x, y) {
  if (!player || !frame) return
  const w = canvas.clientWidth, h = canvas.clientHeight
  if (x === null || reducedMotion.matches) {
    actor.setFinger(null)
    return player.setCursor(0, 0)
  }
  const [fx, fy] = toCanvas(w, frame, h, rig.centerX, (rig.eyes[0][1] + rig.eyes[1][1]) / 2)
  const reach = 0.6 * Math.max(w, h)
  const at = [clamp((x - fx) / reach, -1, 1), clamp((fy - y) / reach, -1, 1)]
  actor.setFinger(at)
  player.setCursor(...at)
}

const gestures = createGestures(GESTURE)
let held = null // the finger that counts: { id, x, y }

function onGesture(event, x, y) {
  if (!event || !rig || !frame) return
  if (event === 'drag') return lookAt(x, y)
  if (event === 'end') {
    actor.release()
    return lookAt(null)
  }
  if (event === 'long') lookAt(x, y)
  touched(hit(x, y), event, x)
}

canvas.addEventListener('pointerdown', (e) => {
  if (held) return
  held = { id: e.pointerId, x: e.offsetX, y: e.offsetY }
  canvas.setPointerCapture(e.pointerId)
  gestures.down(performance.now(), held.x, held.y)
})
canvas.addEventListener('pointermove', (e) => {
  if (e.pointerId !== held?.id) return
  Object.assign(held, { x: e.offsetX, y: e.offsetY })
  onGesture(gestures.move(performance.now(), held.x, held.y), held.x, held.y)
})
canvas.addEventListener('pointerup', (e) => {
  if (e.pointerId !== held?.id) return
  held = null
  onGesture(gestures.up(performance.now(), e.offsetX, e.offsetY), e.offsetX, e.offsetY)
})
canvas.addEventListener('pointercancel', (e) => {
  if (e.pointerId !== held?.id) return
  held = null
  onGesture(gestures.cancel())
})

/** With reduced motion the hair and cloth hang still too; blinking, breathing and lip sync stay. */
const calm = () => player?.setPhysicsConfig({ enabled: !reducedMotion.matches })
reducedMotion.addEventListener('change', calm)

loadPinyin() // warm up, so the first Chinese sentence does not wait for the dictionary

const debug = new URLSearchParams(location.search).get('debug') === '1'
if (debug) debugPanel()

/** Shows the last hit test in the panel. */
function showTouch({ region, part, point, gesture, reaction }) {
  const at = point ? ` at ${point.map(Math.round).join(', ')}` : ''
  document.getElementById('touch').textContent = `${gesture}: ${region} (${part ?? 'no part'}${at}) → ${reaction ?? 'busy'}`
}

function debugPanel() {
  const panel = document.body.appendChild(document.createElement('div'))
  panel.style.cssText = 'position:absolute;inset:0 0 auto;display:flex;flex-wrap:wrap;gap:4px;padding:4px;max-height:45%;overflow:auto;pointer-events:none'
  const button = (label, onclick) => {
    const b = panel.appendChild(document.createElement('button'))
    b.style.pointerEvents = 'auto'
    Object.assign(b, { textContent: label, onclick })
  }
  Object.assign(panel.appendChild(document.createElement('output')), { id: 'touch', textContent: 'no touch yet' }).style.flexBasis = '100%'
  button('load', () => stage.load('/assets/characters/deepseek/live2d/'))
  for (const id of ['default', 'happy', 'focused', 'amused', 'sleepy', 'shy', 'surprised', 'smug', 'signature', 'listen']) {
    button(id, () => stage.setExpression(id))
  }
  for (const name of Object.keys(GESTURES)) button(name, () => stage.gesture(name))
  for (const name of Object.keys(STATE_FACES)) button(`state:${name}`, () => stage.setState(name))
  for (const region of REGIONS) {
    button(`tap:${region}`, () => stage.touch(region))
    button(`double:${region}`, () => stage.touch(region, 'double'))
    button(`long:${region}`, () => stage.touch(region, 'long'))
  }
  for (const name of Object.keys(IDLE_ACTIONS)) button(`idle:${name}`, () => actor.idle(name))
  button('idle life on', () => stage.setIdleLife(true))
  button('idle life off', () => stage.setIdleLife(false))
  // 2 s of syllable-like pulses with a silent stretch from 800 to 1200 ms.
  const envelope = Array.from({ length: 40 }, (_, i) => (i >= 16 && i < 24 ? 0 : 0.35 + 0.65 * Math.abs(Math.sin(i))))
  button('speak', () => stage.speak('你好，我是深度求索。Nice to meet you!', 2000, envelope, 50))
  button('stopSpeaking', () => stage.stopSpeaking())
}
