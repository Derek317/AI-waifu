# Live2D: touch, idle life, framing

She reacts to taps, double taps and long presses on eleven regions, follows a dragging finger with her eyes, and moves by herself when idle, listening, thinking and speaking. What the rigs can do is in [CAPABILITIES.md](CAPABILITIES.md).


## Where it is

| File | Job |
|---|---|
| `web/src/tuning.js` | every number and reaction |
| `web/src/actor.js` | turns touches, state and speech into parameters |
| `web/src/math.js` | hit regions, gestures, framing, elbow; tested by `web/test/` |
| `web/src/stage.js` | the page: player, loading, pointer input, debug panel |
| `StageEvent.kt` | checks a message from the page |

After a change run `npm run build` and `npm test` in `web/`. Open the page with `?debug=1` for buttons for every reaction, the last hit, and idle life on or off. `StageDebugScreen` has the same in the app.

## Tuning

- **Reactions:** `REACTIONS[region]` has `tiers` (first touches, then the 2nd, then the 4th within 7 s), `double` and `long`. A reaction is picked at random from its pool, avoiding the last one. `face` is held, `hold` is a pose, `away` turns from the finger, `wobble` swings at `hz`, `jolt` is a short start, `arms` names a place in `HANDS`.
- **Too many touches:** `ESCALATION`. Six in 3 s make her dizzy or annoyed until that reaction ends.
- **Idle and speech:** `LIFE` has all amplitudes, `STATES` the pose of each state, `IDLE_ACTIONS` the yawn, stretch and so on.
- **One character:** `PACKS[id] = { hands, reactions }`. Empty now, as no rig needs it. A pack.json may set `nodUp` above 1 to make small looks up go further (Claude 娘: 3).
- **Framing:** `FRAMING.width` is how much of the rig a tall stage shows across, `minHeight` how little a short one may show.
- **Cost:** `PIXELS` (at most 1 megapixel, 30 fps when calm, 60 during touch) and `MESH`.

`prefers-reduced-motion` keeps blinking, breathing and lip sync. Touches then change only her face.

## Event

The page sends one message as each touch reaction starts, not for drags or idle actions:

```json
{"type":"touch","region":"chest","gesture":"tap","reaction":"chest_cover","intensity":0.7}
```

- `region`: head, hair, face, eyes, ears, chest, arms, skirt, tail, accessory, miss
- `gesture`: tap, double, long
- `reaction`: `[a-z][a-z0-9_]{0,31}`, an id from `tuning.js`
- `intensity`: 0..1, rises with repeated touches

`StageView` receives it with `WebViewCompat.addWebMessageListener`, only from the main frame of `https://appassets.androidplatform.net`. There is no JavaScript interface. `StageEvent.parse` drops anything else: other keys, types, values, or more than 256 characters. The result is `StageController.events`, a `SharedFlow<StageEvent>` without replay.

A quick second tap sends `tap`, then `double`: she answers the first at once.

## To use the events

This is now built: `chat/TouchLines.kt` picks a line from `assets/touch/<id>.json` and `Conversation.onTouch` shows and speaks it. The sketch below is the original proposal, kept for context.

In `chat/Conversation.kt`:

```kotlin
/** A short line for a touch, shown by the pet and the widget. Not part of the chat history. */
fun onTouch(line: String) {
    if (!state.value.replying) publish(null, line)
}
```

In the `init` of `ui/ChatViewModel.kt`:

```kotlin
viewModelScope.launch {
    stage.events.collect { event -> touchLine(event)?.let(conversation::onTouch) }
}
```

`touchLine(event: StageEvent): String?` has to be written: a small table of lines per character, keyed by `event.region` and `event.intensity`, giving null most of the time so she does not chatter. Speaking the line aloud needs more than this, because `Conversation` owns the voice queue.

## When the player is upgraded

`patchDeform()` wraps `deformPart` and `loadCharacter()` trims `rigCache`. Both are private in `banana-live2d-player` 0.18.0, so the version must stay pinned. After an upgrade check that arms still cover the chest and that faces look right when turned.

## Measured, and not

Desktop Chrome 390 px wide at 3x density, DeepSeek:

| Stage height | Canvas before | after |
|---|---|---|
| 780 | 1326 x 2652 | 707 x 1414 |
| 420 | 1326 x 1428 | 780 x 840 |
| 200 | 1326 x 680 | 780 x 400 |

- Drawing one frame took about 12 ms before (standing still) and 12 ms after (moving), at 30 frames a second instead of 80. With the CPU slowed four times: 50 ms before (19 fps), 57 ms after (17 fps), so a slow phone may not reach 30.
- Nothing is drawn while the page is hidden.
- Not measured: anything on a phone, including frame rate, memory, battery, and whether the events arrive there.
- To make her cheaper, lower `MESH.keep` first. At 0.35 a turned head costs roughly 10 to 25% less, but edges start to differ visibly. Then lower `calmFps`.
