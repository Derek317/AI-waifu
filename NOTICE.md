# Third-party notices

The code of this app is licensed under AGPL-3.0-only (see `LICENSE`).
Art and character text are **not** covered by that licence. They keep the licences below, are for non-commercial use only, and any adaptation must be shared under the same licence.

This is an unofficial fan work. DeepSeek and other product names are trademarks of their owners, who are not connected with this project.

## Bundled art

### DeepSeek 娘, full character (Live2D-style pack)

- Files: `app/src/main/assets/characters/deepseek/live2d/`
- Source: https://github.com/Sonata1015/aigirls-live2d-cnmodels, folder `characters/deepseek/`
- Commit: `56cfa05797a4a439d534031e1a4fbc7a56d37493`
- Licence: [CC BY-NC-SA 4.0](https://creativecommons.org/licenses/by-nc-sa/4.0/)
- Credits: original character 「溟月」 by [上善无形](https://space.bilibili.com/4456176); maid design by [ZipZipPipe](https://space.bilibili.com/4168597); model made and published by [@Sonata1015](https://github.com/Sonata1015)
- Licence files beside the art: `LICENSE.md` (character) and `LICENSE-REPOSITORY.md` (the repository's root `LICENSE.md`, renamed)
- Changes: none

### DeepSeek 娘, cute version (pose stills and character lines)

- Files: `app/src/main/assets/characters/deepseek/chibi/`
- Source: https://github.com/lokicorvus/crosspet, folder `characters/deepseek/`
- Commit: `397864f8b1d9b20f15181ad26bc5e738cddf3fe6`
- Licence: [CC BY-NC-SA 4.0](https://creativecommons.org/licenses/by-nc-sa/4.0/)
- Credits: CrossPet (lokicorvus and contributors); original character 「溟月」 by 上善无形; whale maid design by Bilibili's ZipZipPipe
- Licence file beside the art: `LICENSE.md`
- Changes: none

### The other eight characters, cute version (one picture each, for the home page)

- Files: `app/src/main/assets/characters/<id>/chibi/idle.webp` for GLM, Kimi, MiniMax, Qwen, GPT, Claude, Gemini and Grok
- Source: https://github.com/lokicorvus/crosspet, folders `characters/<id>/`
- Commit: `397864f8b1d9b20f15181ad26bc5e738cddf3fe6`
- Licence: [CC BY-NC-SA 4.0](https://creativecommons.org/licenses/by-nc-sa/4.0/); the text is in `app/src/main/assets/characters/deepseek/chibi/LICENSE.md`, which covers all of them
- Credits: CrossPet (lokicorvus and contributors). Designs of GPT, GLM, Qwen, Kimi, MiniMax and Grok by Bilibili's [ZipZipPipe](https://space.bilibili.com/4168597); Claude and Gemini after the community's popular designs
- Changes: none

### Claude 娘, full character, changed copy (Live2D-style pack)

- Files: `app/src/main/assets/characters/claude/live2d/`; shown instead of the downloaded pack once she has been downloaded
- Source: https://github.com/Sonata1015/aigirls-live2d-usmodels, folder `characters/claude/`
- Commit: `13845c2d0b8988f794b0979861f77ff05f44cff9`
- Licence: personal, non-commercial use with credit; the designer [states](https://www.bilibili.com/video/BV1bARXBYEZz/) that the images are open for sharing and re-creation. Any other use needs the artists' permission
- Credits: character design by [ZipZipPipe](https://space.bilibili.com/4168597); model made and published by [@Sonata1015](https://github.com/Sonata1015)
- Licence files beside the art: `LICENSE.md` (character, with the changes) and `LICENSE-REPOSITORY.md` (the repository's root `LICENSE.md`, renamed)
- Changes: head motion rebuilt by `tools/rig_claude_turns.py`, soft shadows and a strip of hair added, the neck and a few drawings adjusted

## Character personas

- Files: `app/src/main/assets/personas/`, `app/src/main/assets/touch/`, what she says when touched, and `app/src/main/assets/deflect/`, what she says instead of naming the model behind her (nine characters each)
- Adapted from https://github.com/lokicorvus/crosspet, `characters/<id>/character.json` and `docs/prompts/台词/`
- Commit: `397864f8b1d9b20f15181ad26bc5e738cddf3fe6`
- Licence: [CC BY-NC-SA 4.0](https://creativecommons.org/licenses/by-nc-sa/4.0/); our versions are shared under the same licence
- Credits: CrossPet (lokicorvus and contributors); the designers are named at the top of each file
- Also adapted from Moegirlpedia, CC BY-NC-SA 4.0, read 29 December 2026: [DeepSeek娘](https://zh.moegirl.org.cn/DeepSeek%E5%A8%98), [Claude娘](https://zh.moegirl.org.cn/Claude%E5%A8%98), [ChatGPT娘](https://zh.moegirl.org.cn/ChatGPT%E5%A8%98), [Gemini娘](https://zh.moegirl.org.cn/Gemini%E5%A8%98), [GLM娘](https://zh.moegirl.org.cn/GLM%E5%A8%98), [Grok娘](https://zh.moegirl.org.cn/Grok%E5%A8%98), [Kimi娘](https://zh.moegirl.org.cn/Kimi%E5%A8%98), [MiniMax娘](https://zh.moegirl.org.cn/MiniMax%E5%A8%98), [千问娘](https://zh.moegirl.org.cn/%E5%8D%83%E9%97%AE%E5%A8%98)
- Facts and community impressions, paraphrased and not copied:
  - persona texts by 一只摸鱼的可莉 on Bilibili (no licence to copy): [BV16qWM6WEfe](https://www.bilibili.com/video/BV16qWM6WEfe/), [BV1E7WT67Eod](https://www.bilibili.com/video/BV1E7WT67Eod/), [BV1CvWg6aEEp](https://www.bilibili.com/video/BV1CvWg6aEEp/), [BV1GEWY6kEFt](https://www.bilibili.com/video/BV1GEWY6kEFt/), [BV134Wq6XEUi](https://www.bilibili.com/video/BV134Wq6XEUi/), [BV1XeWX6AEja](https://www.bilibili.com/video/BV1XeWX6AEja/), [BV1LGWy6jE6e](https://www.bilibili.com/video/BV1LGWy6jE6e/), [BV1kK1aztE2u](https://www.bilibili.com/video/BV1kK1aztE2u/), [BV14iWU6jEfM](https://www.bilibili.com/video/BV14iWU6jEfM/)
  - https://github.com/HABAI182/ai-girls-atlas at `35143856781e90b1bc8e2d29b52741cd92ba0e2e` (research text CC BY 4.0)
  - https://xn--pssy23gqgbz2d718b.com/ (no licence for its text)
- Which source supports which trait: `docs/persona-research/`
- Changes: rewritten as chat personas with example exchanges, shortened and tested on Gemma 4 E2B; the Simplified Chinese examples were converted from our Traditional ones. Of the touch lines, a few come from `docs/persona-research/`, some of those adapted from CrossPet; the rest were written for this app

## Downloaded by the user inside the app, not bundled

### Eight more characters

- Listed file by file, with size and SHA-256, in `app/src/main/assets/catalog/character-packs.json`; fetched directly from the artists' repositories after the licence is shown
- Full characters: https://github.com/Sonata1015/aigirls-live2d-cnmodels at `56cfa05797a4a439d534031e1a4fbc7a56d37493` (GLM, Kimi, MiniMax, Qwen) and https://github.com/Sonata1015/aigirls-live2d-usmodels at `13845c2d0b8988f794b0979861f77ff05f44cff9` (GPT, Claude, Gemini, Grok). Character designs by ZipZipPipe, models by @Sonata1015. Personal, non-commercial use only; any other use needs the artists' permission
- Cute versions: https://github.com/lokicorvus/crosspet at `397864f8b1d9b20f15181ad26bc5e738cddf3fe6`, CC BY-NC-SA 4.0
- Each character's licence files are downloaded with her and shown on the credits screen

### Kokoro v1.1-zh voice model

- Converted for sherpa-onnx by k2-fsa; address and SHA-256 in `app/src/main/assets/catalog/voice-models.json`
- Licence: Apache-2.0

### Irodori-TTS v5-Small, PDD 4-step, voice model

- https://huggingface.co/sakasegawa/Irodori-TTS-v5-Small-PDD-4step-GGUF at commit `555e378bc9b97d75ea17888bfc2c03dcd256d479`; address, size and SHA-256 in `app/src/main/assets/catalog/voice-models.json`
- Made from Aratako's Irodori-TTS v5-Small and Semantic-DACVAE-Japanese-32dim, and DeNA's 4-step model and distilled decoders; converted by Sakasegawa
- Licence: MIT, Copyright (c) 2026 Aratako; licence files are in that repository
- The codec's base model, facebook/dacvae-watermarked, is Apache-2.0
- Its makers ask that nobody uses it to clone or impersonate a person's voice without explicit consent

### Gemma 4 chat models

- Addresses, revisions and SHA-256 in `app/src/main/assets/catalog/chat-models.json`
- Licence: Apache-2.0

## Bundled in the stage page (`app/src/main/assets/web/stage.js`)

### banana-live2d-player 0.18.0

- Source: https://www.npmjs.com/package/banana-live2d-player/v/0.18.0, https://github.com/banana-live2d/banana-live2d-player
- Licence: AGPL-3.0-only, copied to `app/src/main/assets/web/LICENSE-banana-live2d-player.md`
- Changes: none; bundled and minified by `web/build.mjs`

### pinyin-pro 3.29.5

- Source: https://www.npmjs.com/package/pinyin-pro/v/3.29.5
- Licence: MIT, copied to `app/src/main/assets/web/LICENSE-pinyin-pro.txt`
- Changes: none; bundled and minified by `web/build.mjs`

## Bundled: `app/src/main/jniLibs/arm64-v8a/libirodori.so`

Built by `native/irodori/build.ps1`, unchanged source. Licence texts: `app/src/main/assets/licenses/irodori-engine.txt` and `Apache-2.0.txt`.

| Part | Version | Source | Licence |
| --- | --- | --- | --- |
| irodori-cpu, Copyright 2026 Sakasegawa | 0.2.1, commit `a267361ba28a1818af61fbda2ac97ae3b61b7707` | https://github.com/nyosegawa/irodori-cpu | Apache-2.0 |
| LLVM libc++ (Android NDK) | NDK 27.2.12479018 | https://github.com/llvm/llvm-project | Apache-2.0 with LLVM exception |

## Bundled: nine voices, `app/src/main/assets/irodori/`

One `.voice.gguf` for each character. Each was measured from a clip of an invented voice, made for this project from a written description with Qwen3-TTS VoiceDesign (Apache-2.0). No recording of a real person and no existing character's voice was used.

## Libraries packaged in the app

Versions are pinned in `gradle/libs.versions.toml`.

| Library | Version | Source | Licence |
| --- | --- | --- | --- |
| LiteRT-LM Android (with LiteRT 2.5.0) | 0.21.0 | https://github.com/google-ai-edge/LiteRT-LM | Apache-2.0; its own third-party notices are in `THIRD_PARTY_NOTICE.txt` inside the AAR |
| sherpa-onnx | 2.0.4 | https://github.com/k2-fsa/sherpa-onnx | Apache-2.0 |
| ONNX Runtime (inside sherpa-onnx) | as shipped in sherpa-onnx 2.0.4 | https://github.com/microsoft/onnxruntime | MIT |
| AndroidX: Compose, Activity, Core, Lifecycle, Navigation, WebKit | see catalogue | https://github.com/androidx/androidx | Apache-2.0 |
| Kotlin standard library and reflection | 2.5.0 | https://github.com/JetBrains/kotlin | Apache-2.0 |
| kotlinx.coroutines | 1.11.0 | https://github.com/Kotlin/kotlinx.coroutines | Apache-2.0 |
| kotlinx.serialization | 1.13.0 | https://github.com/Kotlin/kotlinx.serialization | Apache-2.0 |
| OkHttp | 5.4.0 | https://github.com/square/okhttp | Apache-2.0 |
| Okio (through OkHttp) | 3.17.0 | https://github.com/square/okio | Apache-2.0 |
| Apache Commons Compress | 1.28.0 | https://github.com/apache/commons-compress | Apache-2.0 |
| Apache Commons Codec, IO, Lang (through Compress) | 1.19.0, 2.20.0, 3.18.0 | https://github.com/apache/commons-codec, https://github.com/apache/commons-io, https://github.com/apache/commons-lang | Apache-2.0 |
| Guava (through LiteRT-LM) | 33.5.0-android | https://github.com/google/guava | Apache-2.0 |
| JSpecify, Error Prone annotations, J2ObjC annotations (through the above) | 1.0.0, 2.48.0, 3.1 | https://github.com/jspecify/jspecify, https://github.com/google/error-prone, https://github.com/google/j2objc | Apache-2.0 |
| Gson (through LiteRT-LM) | 2.14.0 | https://github.com/google/gson | Apache-2.0 |

The Apache-2.0 text and ONNX Runtime's MIT licence are in `app/src/main/assets/licenses/`, copied from https://www.apache.org/licenses/LICENSE-2.0.txt and from https://github.com/microsoft/onnxruntime at commit `a1dc7edf71bd4bf80c0d8f04b23cb3085ad7568d`.

The Gradle wrapper (`gradlew`, `gradlew.bat`, `gradle/wrapper/`) is Apache-2.0, https://github.com/gradle/gradle.
