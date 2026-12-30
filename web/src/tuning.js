// Every number that shapes how she moves. See docs/live2d/README.md for how to tune it.
// Angles are the rig's degrees, sizes of the rig are rig.json pixels, times are ms unless a name says otherwise.

/** calmFps: while no finger is down and no reaction plays. */
export const PIXELS = { maxDpr: 2, maxPixels: 1_000_000, maxFps: 60, calmFps: 30 }

/** Large meshes keep this share of their rows and columns; the face's own small parts keep all of theirs. */
export const MESH = { keep: 0.5, overCells: 150 }

/** width: how much of the rig a tall stage shows across. minHeight: what a short stage shows, head and shoulders. */
export const FRAMING = { width: 900, minHeight: 680, headroom: 40, speed: 7 }

export const GESTURE = { slop: 12, longMs: 450, doubleMs: 300, doubleSlop: 40, fingerPx: 12 }

/** tierAt: the 2nd and 4th touch of one region within memoryMs move on to its next tier. */
export const ESCALATION = { memoryMs: 7000, tierAt: [2, 4], rapidCount: 6, rapidMs: 3000 }

/** Each touch adds to a blush that fades by itself, so repeated pats show. */
export const FLUSH = { perTouch: 0.16, max: 0.7, fadePerSec: 0.12 }

export const ARM_LIMITS = { maxSwing: 0.3, maxOut: 0.5, maxBend: 2.75 }
export const ARM_SPEED = 9
/** Where hands go: x in face widths out from her middle (negative crosses it), y from chin (0) to waist (1). */
export const HANDS = {
  chin: { x: 0.28, y: 0.12 },
  chest: { x: -0.08, y: 0.42 },
  waist: { x: 0.1, y: 0.95 },
  lap: { x: 0.12, y: 1.75 },
}

/** Short names for the parameters the tables use; one name can drive a left and right pair. */
export const FACE = {
  open: ['ParamEyeLOpen', 'ParamEyeROpen'],
  openL: ['ParamEyeLOpen'],
  openR: ['ParamEyeROpen'],
  smile: ['ParamEyeLSmile', 'ParamEyeRSmile'],
  star: ['ParamEyeStarry'],
  eyeX: ['ParamEyeBallX'],
  eyeY: ['ParamEyeBallY'],
  brow: ['ParamBrowLY', 'ParamBrowRY'],
  // Positive is worried, negative is cross.
  browTilt: ['ParamBrowLAngle', 'ParamBrowRAngle'],
  browBend: ['ParamBrowLForm', 'ParamBrowRForm'],
  mouth: ['ParamMouthOpenY'],
  form: ['ParamMouthForm'],
  funnel: ['ParamMouthFunnel'],
  pucker: ['ParamMouthPucker'],
  mouthX: ['ParamMouthX'],
  puff: ['ParamCheekPuff'],
  blush: ['ParamCheek'],
  turn: ['ParamAngleX'],
  nod: ['ParamAngleY'],
  tilt: ['ParamAngleZ'],
  bodyTurn: ['ParamBodyAngleX'],
  bodyNod: ['ParamBodyAngleY'],
  bodyTilt: ['ParamBodyAngleZ'],
  slide: ['ParamBodyPosX'],
  rise: ['ParamBodyPosY'],
  lean: ['ParamBodyPosZ'],
  ears: ['ParamCatEarBounce'],
  tail: ['ParamTailSway'],
  skirt: ['ParamSkirtSway'],
  tuft: ['ParamAhoge'],
}

// ---- Faces the reactions share ----
const HAPPY_SHUT = { open: 0, smile: 1, brow: 0.3, browTilt: 0.2, form: 0.9, mouth: 0.1, blush: 0.75 }
const LAUGH = { open: 0, smile: 1, brow: 0.45, form: 1, mouth: 0.75, blush: 0.6 }
const SURPRISED = { open: 1.22, smile: 0, brow: 0.85, browTilt: 0.3, form: -0.2, mouth: 0.45, funnel: 0.6, blush: 0.45 }
const FLUSTERED = { open: 1.05, smile: 0.1, brow: 0.45, browTilt: 0.75, browBend: 0.4, form: -0.6, mouth: 0.22, pucker: 0.3, blush: 1 }
const SHY = { open: 0.72, smile: 0.3, brow: 0.2, browTilt: 0.6, form: 0.15, mouth: 0, blush: 1 }
const POUT = { open: 0.78, smile: 0, brow: -0.25, browTilt: -0.4, form: -0.65, mouth: 0, pucker: 0.8, puff: 1, blush: 0.7 }
const SCOLD = { open: 0.85, smile: 0, brow: -0.35, browTilt: -0.7, browBend: -0.4, form: -0.75, mouth: 0.4, blush: 0.8 }
const WINCE = { open: 0, smile: 0.1, brow: -0.2, browTilt: 0.6, form: -0.55, mouth: 0.12, blush: 0.5 }
const CURIOUS = { open: 1.1, brow: 0.45, browTilt: 0.15, form: 0.35, blush: 0.4 }
const PROUD = { open: 0.7, smile: 0.5, brow: 0.25, browTilt: -0.15, form: 0.85, mouthX: 0.4, blush: 0.4 }

/**
 * What each touched region answers with.
 *
 * tiers: [first touch, repeated, still going]; one of the tier is picked, never the same twice running.
 * double and long answer a double tap and a long press. A long press lasts until the finger lifts.
 *
 * A reaction:
 *   id, ms     name sent to the app; how long it is held
 *   intensity  0..1 for the app: how strongly she minds or enjoys it
 *   face       values the face takes on (blended over whatever face she has)
 *   hold       added while it lasts        away    the same, away from the finger (negative: toward it)
 *   jolt       added as one quick start    wobble  added back and forth, `hz` times a second
 *   look       1 looks at the finger, -1 looks away from it
 *   arms       'chin' | 'chest' | 'waist' | 'lap', or 'cover': the nearest hand goes to the touched place
 *   one        only the nearest arm moves
 *   then       a second face, taken on half way
 *   attack     ms to ease in, when 180 is too quick
 *   shake      push on hair, ribbons and skirt, away from the finger
 */
export const REACTIONS = {
  head: {
    tiers: [
      [
        { id: 'pat_happy', ms: 1500, intensity: 0.3, face: HAPPY_SHUT, hold: { nod: -7 }, away: { tilt: -3 }, jolt: { rise: -0.35 } },
        { id: 'pat_tilt', ms: 1400, intensity: 0.3, face: { ...HAPPY_SHUT, openL: 0.9, mouth: 0 }, hold: { nod: -3 }, away: { tilt: -8 }, jolt: { nod: -5 } },
      ],
      [
        { id: 'pat_melt', ms: 2200, intensity: 0.5, face: { ...HAPPY_SHUT, blush: 1 }, hold: { nod: -8, lean: 0.25 }, wobble: { tilt: 4, slide: 0.15 }, hz: 0.7 },
        { id: 'pat_giggle', ms: 1500, intensity: 0.5, face: LAUGH, hold: { nod: 2 }, wobble: { rise: 0.22, nod: 1.5 }, hz: 3.6, arms: 'chin', one: true },
      ],
      [
        { id: 'pat_bliss', ms: 2600, intensity: 0.7, face: { ...HAPPY_SHUT, blush: 1, mouth: 0.25 }, hold: { nod: -6, lean: 0.45 }, wobble: { tilt: 6, bodyTilt: 2 }, hz: 0.55, arms: 'chin' },
        { id: 'pat_enough', ms: 1900, intensity: 0.6, face: { ...POUT, eyeY: 0.6 }, hold: { nod: 5 }, wobble: { turn: 6 }, hz: 1.8, look: 1 },
      ],
    ],
    double: [{ id: 'head_bonk', ms: 1200, intensity: 0.5, face: WINCE, hold: { nod: -6 }, jolt: { rise: -0.9, nod: -9 }, shake: 0.6 }],
    long: { id: 'pat_lean', intensity: 0.5, face: { ...HAPPY_SHUT, mouth: 0 }, hold: { nod: -5, lean: 0.5 }, away: { tilt: -7 }, wobble: { tilt: 2 }, hz: 0.5 },
  },
  hair: {
    tiers: [
      [
        { id: 'hair_flick', ms: 1300, intensity: 0.2, face: { form: 0.8, smile: 0.4, blush: 0.4 }, away: { turn: 9, tilt: 4 }, shake: 1.2 },
        { id: 'hair_look', ms: 1500, intensity: 0.2, face: CURIOUS, away: { turn: -9, tilt: -5 }, look: 1, shake: 0.8 },
      ],
      [
        { id: 'hair_shy', ms: 1700, intensity: 0.4, face: SHY, away: { turn: 6, tilt: -6 }, look: 1, arms: 'chest', one: true, shake: 0.8 },
        { id: 'hair_tug', ms: 1400, intensity: 0.4, face: { ...WINCE, openL: 0.8 }, away: { tilt: -11, slide: -0.25 }, jolt: { nod: 5 }, shake: 1 },
      ],
      [{ id: 'hair_pout', ms: 2000, intensity: 0.6, face: POUT, away: { turn: 14, bodyTurn: 4 }, look: 1, shake: 1.3 }],
    ],
    double: [{ id: 'hair_toss', ms: 1300, intensity: 0.3, face: PROUD, wobble: { turn: 13 }, hz: 1.3, shake: 1.5 }],
    long: { id: 'hair_twirl', intensity: 0.4, face: SHY, away: { tilt: -8, turn: -4 }, look: 1, wobble: { tilt: 1.5 }, hz: 0.6 },
  },
  face: {
    tiers: [
      [
        { id: 'poke_puff', ms: 1500, intensity: 0.4, face: { ...POUT, brow: 0.1, browTilt: 0.2 }, away: { tilt: 6, turn: 4 }, look: 1, jolt: { slide: 0.1 } },
        { id: 'poke_surprise', ms: 1300, intensity: 0.5, face: SURPRISED, jolt: { rise: 0.5, nod: 5 }, hold: { lean: -0.35 }, look: 1, then: SHY },
      ],
      [
        { id: 'poke_shy', ms: 1900, intensity: 0.6, face: SHY, away: { turn: 11, tilt: -4 }, look: 1, arms: 'chin' },
        { id: 'poke_giggle', ms: 1500, intensity: 0.5, face: LAUGH, away: { tilt: 7 }, wobble: { rise: 0.2 }, hz: 3.6 },
      ],
      [{ id: 'poke_pout', ms: 2200, intensity: 0.8, face: POUT, away: { turn: 17, bodyTurn: 5 }, look: -1, arms: 'chin' }],
    ],
    double: [{ id: 'poke_blink', ms: 1100, intensity: 0.4, face: WINCE, away: { turn: 6 }, wobble: { turn: 5 }, hz: 3 }],
    long: { id: 'cheek_rest', intensity: 0.6, face: { ...HAPPY_SHUT, mouth: 0, blush: 1 }, away: { tilt: -10, turn: -5 }, hold: { lean: 0.4 } },
  },
  eyes: {
    tiers: [
      [
        { id: 'eye_flinch', ms: 1000, intensity: 0.4, face: WINCE, away: { turn: 10, tilt: 5 }, jolt: { lean: -0.9, nod: 4 } },
        { id: 'eye_squint', ms: 1200, intensity: 0.3, face: { ...WINCE, openL: 0.75 }, hold: { nod: -4 }, away: { tilt: 7 } },
      ],
      [{ id: 'eye_guard', ms: 1900, intensity: 0.6, face: { ...WINCE, blush: 0.8 }, hold: { nod: -8, lean: -0.3 }, arms: 'chin' }],
      [{ id: 'eye_scold', ms: 2000, intensity: 0.8, face: SCOLD, hold: { lean: 0.4, nod: -3 }, wobble: { turn: 5 }, hz: 1.8, look: 1 }],
    ],
    double: [{ id: 'eye_wink', ms: 1200, intensity: 0.3, face: { ...LAUGH, openL: 1, mouth: 0.4 }, hold: { tilt: 7 }, jolt: { rise: 0.3 } }],
    long: { id: 'eye_stare', intensity: 0.5, face: { ...CURIOUS, star: 0.9, blush: 0.6 }, hold: { lean: 0.9, nod: -2 }, look: 1 },
  },
  ears: {
    tiers: [
      [
        { id: 'ear_jump', ms: 1300, intensity: 0.6, face: SURPRISED, jolt: { rise: 0.9, ears: 1.1 }, hold: { lean: -0.2 }, wobble: { ears: 0.5 }, hz: 5, then: SHY },
        { id: 'ear_twitch', ms: 1300, intensity: 0.4, face: { ...WINCE, openL: 0.85 }, away: { tilt: 9 }, wobble: { ears: 0.8 }, hz: 6 },
      ],
      [{ id: 'ear_shiver', ms: 1700, intensity: 0.7, face: { ...WINCE, blush: 1 }, hold: { rise: -0.4 }, wobble: { turn: 2.5, ears: 0.7 }, hz: 7, arms: 'chest' }],
      [{ id: 'ear_pout', ms: 2100, intensity: 0.8, face: POUT, away: { turn: 15, tilt: 5 }, look: 1, jolt: { ears: -1 } }],
    ],
    double: [{ id: 'ear_flutter', ms: 1400, intensity: 0.5, face: LAUGH, wobble: { ears: 1, tilt: 3 }, hz: 4 }],
    long: { id: 'ear_soft', intensity: 0.6, face: { ...HAPPY_SHUT, mouth: 0, blush: 1 }, away: { tilt: -8 }, wobble: { ears: 0.35 }, hz: 1.2 },
  },
  chest: {
    tiers: [
      [
        { id: 'chest_cover', ms: 2000, intensity: 0.7, face: FLUSTERED, away: { turn: 14, bodyTurn: 5 }, hold: { lean: -0.5 }, jolt: { rise: 0.5 }, arms: 'cover', look: -1, then: POUT },
        { id: 'chest_startle', ms: 1900, intensity: 0.7, face: { ...SURPRISED, blush: 1 }, away: { turn: 8 }, hold: { lean: -0.7 }, jolt: { rise: 0.7 }, arms: 'chest', then: SHY },
      ],
      [{ id: 'chest_hide', ms: 2400, intensity: 0.9, face: { ...WINCE, blush: 1 }, away: { turn: 19, bodyTurn: 8 }, hold: { nod: -7, lean: -0.6 }, arms: 'chest', then: POUT }],
      [{ id: 'chest_scold', ms: 2600, intensity: 1, face: { ...SCOLD, blush: 1 }, hold: { lean: 0.2 }, wobble: { turn: 6, nod: 1.5 }, hz: 1.8, look: 1, arms: 'chest' }],
    ],
    double: [{ id: 'chest_flail', ms: 1700, intensity: 0.9, face: FLUSTERED, hold: { lean: -0.6 }, wobble: { turn: 9, slide: 0.12 }, hz: 2.6, arms: 'chest' }],
    long: { id: 'chest_glare', intensity: 1, face: { ...POUT, blush: 1 }, away: { turn: 12, bodyTurn: 6 }, hold: { lean: -0.6 }, look: 1, arms: 'cover' },
  },
  arms: {
    tiers: [
      [
        { id: 'hand_happy', ms: 1500, intensity: 0.3, face: { ...SHY, form: 0.7 }, away: { tilt: -5, turn: -5 }, look: 1, arms: 'waist', one: true },
        { id: 'hand_swing', ms: 1400, intensity: 0.2, face: { form: 0.9, smile: 0.6, blush: 0.5 }, wobble: { bodyTilt: 2.5, slide: 0.15 }, hz: 1.2 },
      ],
      [{ id: 'hand_shy', ms: 2000, intensity: 0.5, face: SHY, away: { turn: 9 }, look: 1, arms: 'waist' }],
      [{ id: 'hand_hide', ms: 2100, intensity: 0.6, face: POUT, away: { bodyTurn: 7, turn: 10 }, look: 1, arms: 'chest' }],
    ],
    double: [{ id: 'hand_cheer', ms: 1400, intensity: 0.3, face: { ...LAUGH, star: 0.6 }, jolt: { rise: 0.8 }, wobble: { rise: 0.2 }, hz: 3, arms: 'chin' }],
    long: { id: 'hand_hold', intensity: 0.6, face: { ...SHY, form: 0.6 }, away: { tilt: -6, turn: -6 }, hold: { lean: 0.3 }, look: 1, arms: 'waist', one: true },
  },
  skirt: {
    tiers: [
      [
        { id: 'skirt_press', ms: 2000, intensity: 0.7, face: FLUSTERED, hold: { nod: -5, lean: -0.6 }, jolt: { rise: 0.4, skirt: 0.8 }, arms: 'lap', look: 1, then: POUT },
        { id: 'skirt_hop', ms: 1700, intensity: 0.6, face: { ...SURPRISED, blush: 0.9 }, away: { slide: 0.6, turn: 6 }, jolt: { rise: 0.9, skirt: 1 }, arms: 'lap', then: SHY },
      ],
      [{ id: 'skirt_pout', ms: 2200, intensity: 0.8, face: { ...POUT, blush: 1 }, away: { turn: 13, bodyTurn: 6 }, hold: { lean: -0.5 }, look: 1, arms: 'lap' }],
      [{ id: 'skirt_scold', ms: 2600, intensity: 1, face: { ...SCOLD, blush: 1 }, hold: { lean: 0.35, nod: -4 }, wobble: { turn: 6 }, hz: 1.8, look: 1, arms: 'lap' }],
    ],
    double: [{ id: 'skirt_swish', ms: 1600, intensity: 0.7, face: FLUSTERED, wobble: { bodyTurn: 5, skirt: 0.7 }, hz: 1.5, arms: 'lap' }],
    long: { id: 'skirt_glare', intensity: 1, face: { ...POUT, blush: 1 }, hold: { nod: -4, lean: -0.6 }, look: 1, arms: 'lap' },
  },
  tail: {
    tiers: [
      [
        { id: 'tail_jump', ms: 1500, intensity: 0.7, face: { ...SURPRISED, blush: 0.8 }, away: { slide: 0.5 }, jolt: { rise: 1, tail: 1.2, ears: 0.8 }, wobble: { tail: 0.8 }, hz: 2.2, look: 1, then: SHY },
        { id: 'tail_swish', ms: 1500, intensity: 0.4, face: { ...SHY, form: 0.5 }, wobble: { tail: 1, bodyTilt: 1.5 }, hz: 1.4, look: 1 },
      ],
      [{ id: 'tail_shiver', ms: 1800, intensity: 0.8, face: { ...WINCE, blush: 1 }, hold: { rise: -0.3 }, wobble: { tail: 0.7, turn: 2 }, hz: 6, arms: 'chest' }],
      [{ id: 'tail_scold', ms: 2300, intensity: 0.9, face: SCOLD, away: { turn: -8, bodyTurn: 5 }, jolt: { tail: -1.2 }, wobble: { tail: 0.6 }, hz: 2, look: 1 }],
    ],
    double: [{ id: 'tail_wag', ms: 1700, intensity: 0.4, face: LAUGH, wobble: { tail: 1.2, slide: 0.1 }, hz: 2.6 }],
    long: { id: 'tail_soft', intensity: 0.7, face: { ...SHY, open: 0.4 }, away: { tilt: -5 }, wobble: { tail: 0.4 }, hz: 0.8, look: 1, arms: 'chest', one: true },
  },
  accessory: {
    tiers: [
      [
        { id: 'trinket_proud', ms: 1500, intensity: 0.2, face: PROUD, away: { tilt: -6 }, hold: { nod: 5 }, jolt: { nod: 3 }, shake: 0.5 },
        { id: 'trinket_look', ms: 1400, intensity: 0.2, face: { ...CURIOUS, star: 0.5 }, away: { turn: -6, tilt: 5 }, look: 1, shake: 0.6 },
      ],
      [{ id: 'trinket_shy', ms: 1700, intensity: 0.4, face: { ...SHY, form: 0.6 }, away: { tilt: 6 }, look: 1, shake: 0.6, arms: 'chin', one: true }],
      [{ id: 'trinket_guard', ms: 2000, intensity: 0.6, face: POUT, away: { turn: 14, tilt: 6 }, look: 1, shake: 0.8 }],
    ],
    double: [{ id: 'trinket_jingle', ms: 1300, intensity: 0.3, face: LAUGH, wobble: { tilt: 6 }, hz: 2.4, shake: 1.2 }],
    long: { id: 'trinket_show', intensity: 0.3, face: { ...PROUD, star: 0.5 }, away: { tilt: -8 }, hold: { lean: 0.5 }, look: 1 },
  },
  miss: {
    tiers: [
      [
        { id: 'miss_look', ms: 1200, intensity: 0.1, face: { brow: 0.35, open: 1.08 }, away: { turn: -11, tilt: -3 }, look: 1 },
        { id: 'miss_tilt', ms: 1200, intensity: 0.1, face: CURIOUS, away: { turn: -6, tilt: 7 }, look: 1 },
      ],
      [{ id: 'miss_smile', ms: 1500, intensity: 0.2, face: { form: 0.9, smile: 0.6, blush: 0.4 }, away: { turn: -8 }, hold: { lean: 0.3 }, look: 1 }],
      [{ id: 'miss_sulk', ms: 1900, intensity: 0.4, face: POUT, away: { turn: 10 }, look: 1 }],
    ],
    double: [{ id: 'miss_wave', ms: 1500, intensity: 0.2, face: { ...HAPPY_SHUT, open: 0.9, mouth: 0.4 }, away: { turn: -7 }, look: 1, wobble: { tilt: 4 }, hz: 1.6, arms: 'chin', one: true }],
    long: { id: 'miss_peek', intensity: 0.2, face: CURIOUS, away: { turn: -13, slide: -0.4 }, hold: { lean: 0.6 }, look: 1 },
  },
}

/** A flurry of taps. While one plays, further taps only jolt her. */
export const RAPID = [
  { id: 'rapid_dizzy', ms: 3200, intensity: 0.8, face: { open: 0.45, smile: 0, brow: 0.3, browTilt: 0.8, form: -0.3, mouth: 0.35, funnel: 0.4, blush: 0.6 }, wobble: { tilt: 10, turn: 7, slide: 0.35, eyeX: 0.7 }, hz: 0.85 },
  { id: 'rapid_annoyed', ms: 3000, intensity: 1, face: { ...SCOLD, puff: 0.9, mouth: 0.15 }, hold: { lean: 0.6, nod: -3 }, wobble: { rise: 0.15, turn: 3 }, hz: 3, look: 1, arms: 'waist' },
]

/** Any touch while she sleeps. */
export const SLEEPING = [
  { id: 'sleep_mumble', ms: 1800, intensity: 0.2, face: { open: 0.12, brow: 0.2, browTilt: 0.4, mouth: 0.2, form: -0.1, blush: 0.6 }, hold: { nod: 3 }, wobble: { tilt: 4 }, hz: 0.6 },
  { id: 'sleep_smile', ms: 2000, intensity: 0.2, face: { open: 0, smile: 0.6, form: 0.8, mouth: 0, blush: 0.8 }, hold: { nod: -3 }, away: { tilt: -6 } },
]

/** Small quick answer to extra taps while a RAPID reaction plays. */
export const FLINCH = { rise: 0.3, turn: 3 }

/**
 * How each state holds itself. pose: added all the time, eased in and out. drift: size of the slow
 * wandering (1 is full). glance: seconds between looks aside, [least, most], or null.
 */
export const STATES = {
  idle: { pose: {}, drift: 1, glance: [4, 10], rare: [22, 48] },
  listening: { pose: { lean: 0.35, tilt: 5, nod: 2, brow: 0.12 }, drift: 0.45, glance: null, nods: [3.5, 7] },
  thinking: { pose: { tilt: -5, nod: 4, lean: -0.1 }, drift: 0.8, glance: null, ponder: [2.2, 4] },
  speaking: { pose: { lean: 0.12 }, drift: 0.7, glance: [3.5, 8] },
  happy: { pose: { lean: 0.15, nod: 2 }, drift: 1.2, glance: null },
  oops: { pose: { nod: -5, tilt: 4, lean: -0.15 }, drift: 0.6, glance: [2, 5] },
  sleeping: { pose: { nod: -9, tilt: 6 }, drift: 0.5, glance: null },
}

export const LIFE = {
  poseSpeed: 3.2,
  /** Slow wandering of head and body, on noise. */
  drift: { turn: 2.6, nod: 1.7, tilt: 2.2, bodyTurn: 1.3, bodyTilt: 0.9, slide: 0.07 },
  /** Standing on the other foot now and then. */
  shift: { every: [8, 17], bodyTilt: 1.9, slide: 0.2, tilt: -1.6, speed: 1.6 },
  /** A look aside: eyes first, the head follows part of the way. */
  glance: { eyeX: 0.75, eyeY: 0.35, turn: 6, nod: 3, holdMs: [500, 1500], eyeSpeed: 16, headSpeed: 4 },
  /** Thinking: eyes up and to one side, then the other. */
  ponder: { eyeX: 0.6, eyeY: 0.65, turn: 5 },
  listenNod: { ms: 700, nod: -5 },
  speech: { nod: -4.5, brow: 0.32, bodyNod: -1.1, rise: 0.05, tiltDrift: 3, sentenceNod: -5.5, sentenceMs: 520, gapMs: 160 },
  /** Idle this long (s) and the rare action may be a yawn. */
  yawnAfter: 75,
}

/** Rare idle actions. Same fields as a reaction; none is sent to the app. */
export const IDLE_ACTIONS = {
  smile: { id: 'idle_smile', ms: 2000, face: { form: 0.95, smile: 0.7, blush: 0.5 }, hold: { tilt: 6, lean: 0.3 } },
  hum: { id: 'idle_hum', ms: 3200, face: { open: 0, smile: 0.8, form: 0.7 }, wobble: { tilt: 5, bodyTilt: 1.8, slide: 0.12 }, hz: 0.6 },
  stretch: { id: 'idle_stretch', ms: 2200, face: { open: 0.1, smile: 0.4, form: 0.5, brow: 0.3 }, hold: { rise: 0.2, nod: 9, bodyTilt: 2 }, arms: 'chin', attack: 700 },
  tuck: { id: 'idle_tuck', ms: 1900, face: { open: 0.75, form: 0.5, blush: 0.4, eyeX: 0.4, eyeY: -0.4 }, hold: { tilt: -6, nod: -4 }, arms: 'chest', one: true },
  yawn: { id: 'idle_yawn', ms: 2300, face: { open: 0, smile: 0, brow: 0.4, browTilt: 0.5, mouth: 0.95, funnel: 0.8, form: -0.3, blush: 0.3 }, hold: { nod: 7, rise: 0.3 }, arms: 'chin', one: true, attack: 600 },
}

/** Changes for one character, by the id in its pack.json: { hands, reactions: { region: table } }. */
export const PACKS = {}
