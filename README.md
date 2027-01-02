# AI 娘 companion

A free Android app that lets you talk with the AI 娘: fan-made characters of well-known AI models. She moves, shows her feelings, answers in character and speaks Japanese aloud while you read her words in your own language. Chat and voice can run entirely on your phone.

**Version 0.1, an early release.** Download the APK from [Releases](https://github.com/Derek317/AI-waifu/releases).

![DeepSeek 娘. Character design: ZipZipPipe and 上善无形, model: @Sonata1015, CC BY-NC-SA 4.0](docs/screenshots/deepseek.png)

This is an unofficial, non-commercial fan work. DeepSeek, GPT, Claude and the other product names belong to their owners, who have nothing to do with this project.

## Characters

Nine, each with her own personality, voice, lines and artwork.

| Character | Look | How you get her |
|---|---|---|
| DeepSeek 娘 | Blue whale maid | In the app |
| GPT 娘 | Silver-white dragon | Download in the app |
| Claude 娘 | Saint of the morning light | Download in the app |
| Gemini 娘 | Twin-star cat girl | Download in the app |
| Grok 娘 | Blonde little devil | Download in the app |
| GLM 娘 | Wolf girl with silver bells | Download in the app |
| Kimi 娘 | Moonlight maid | Download in the app |
| MiniMax 娘 | Coral-coloured nurse | Download in the app |
| Qwen 娘 | Bookish young lady | Download in the app |

The eight downloads come straight from the artists' own repositories, after you have seen their licence. Claude 娘's full character is then shown from a changed copy inside the app, whose head turns, looks up and looks down more naturally ([what was changed](NOTICE.md)).

## What it does

- **Choose your companion** on the home page: swipe through all nine and double-tap one to call her.
- **Chat in character** in English, 繁體中文 or 简体中文. She can also read Japanese.
- **Chat on your phone**, free, private and offline after one download: Gemma 4 E2B (2.5 GB) or E4B (3.5 GB).
- **Or chat through the cloud** with your own DeepSeek key, ChatGPT plan or Claude API key.
- **A Japanese voice with feeling** for each character, on the phone (Irodori-TTS, a 1.8 GB download). Her words appear together with her voice. Android's system voice and a cloud voice can be chosen instead.
- **A moving character** (Live2D style): she blinks, breathes, looks at your finger, moves her lips and changes her face with her mood. Pat, poke or hold her and she reacts.
- **She remembers you.** She keeps a short note about you that you can read, correct or delete.
- **Corner pet:** a small version of her floats over your other apps.
- **Home-screen widget** with what she last said.

## What you need

- Android 10 or newer, 64-bit.
- Chat on the phone: at least 8 GB of memory for E4B, 6 GB for E2B. With E4B and the voice the app used about 5 GB on a Galaxy S26 (12 GB), and the phone gets warm in a long talk. **No phone with 6 or 8 GB has been tested.** With less memory, cloud chat is the lighter choice.
- Storage: about 5.5 GB for E4B and the voice.

## Install

1. Download `AI-waifu-v0.1.2.apk` from [Releases](https://github.com/Derek317/AI-waifu/releases) and open it on your phone.
2. Allow your browser or file app to install unknown apps when Android asks. Play Protect may warn you, because the app is not from the Play Store.
3. Open the settings (top right), then **Chat model**, and download a model or choose a cloud service. For her Japanese voice, open **Voice**.

## Known limits of 0.1

- A spoken reply starts about 5 to 7 seconds after you send a message (Galaxy S26, Gemma E4B, warm phone).
- Tested on one phone only, a Galaxy S26. Cloud chat has been tried only with a real Claude API key. Chat through ChatGPT and DeepSeek has not been tested with a real account. The widget and the cloud voice have not been tested on a phone.
- The Japanese is made by the chat model and has small mistakes, most often in how your name is said.
- She is a fictional character run by an AI and can be wrong. Do not use her for medical, legal or other serious advice.
- Messages about self-harm get a fixed, caring answer instead of one from the model. The app misses many indirect hints, and no professional has reviewed these lines. **If you are in danger, call your local emergency number or someone you trust.**

## Privacy

The app has no server and no tracking. Chats are saved on your phone and left out of Android's cloud backup. With cloud chat or a cloud voice, what you write and her replies go to the service you chose, under its terms and at your cost.

## Credits

- **Character designs:** [ZipZipPipe](https://space.bilibili.com/4168597). DeepSeek 娘 is based on 「溟月」 by [上善无形](https://space.bilibili.com/4456176).
- **Live2D-style models:** [@Sonata1015](https://github.com/Sonata1015) ([Chinese models](https://github.com/Sonata1015/aigirls-live2d-cnmodels), [US models](https://github.com/Sonata1015/aigirls-live2d-usmodels)).
- **Cute versions, and the base of the personalities:** [CrossPet](https://github.com/lokicorvus/crosspet) by lokicorvus and contributors. The personalities also draw on Moegirlpedia (萌娘百科).
- **Character player:** [banana-live2d-player](https://github.com/banana-live2d/banana-live2d-player).
- **Chat on the phone:** Google's Gemma 4 and [LiteRT-LM](https://github.com/google-ai-edge/LiteRT-LM).
- **Voice:** [Irodori-TTS](https://github.com/Aratako/Irodori-TTS) by Aratako, the 4-step model by DeNA, [irodori-cpu](https://github.com/nyosegawa/irodori-cpu) by Sakasegawa, and [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx). The nine voices are invented; no real person was copied.
- **App:** Derek317, written with Claude Code.

Every source, version and licence is in [NOTICE.md](NOTICE.md), and in the app under Credits.

## Licence

The code is [AGPL-3.0-only](LICENSE). **The art and the character texts are not:** they keep their own licences, for non-commercial use only (CC BY-NC-SA 4.0 for DeepSeek 娘, the cute pictures and the texts; personal, non-commercial use for the eight downloaded characters).

## Build it yourself

You need the Android SDK (platform 36, build-tools 36.0.0, NDK 27.2.12479018) and JDK 17 or newer.

```
.\gradlew.bat assembleRelease testDebugUnitTest
```

The app is then at `app/build/outputs/apk/release/app-release.apk`. It is signed with your PC's own debug key, so it cannot update a copy from Releases; uninstall that one first, which deletes its chats and downloads.

- `connectedDebugAndroidTest` uninstalls the app when it finishes, with everything downloaded in it. Do not run it on a phone you use.
- If Gradle reports "Unable to establish loopback connection", run this first in PowerShell: `$env:JAVA_TOOL_OPTIONS = '"-Djdk.net.unixdomain.tmpdir=' + $env:USERPROFILE + '\.gradle"'`
- The art and the built stage page are already in `app/src/main/assets/`. To make them again (Node 20+): `node tools/fetch-assets.mjs`, then `npm ci --ignore-scripts` and `npm run build` in `web/`.
- How she moves: [docs/live2d](docs/live2d/README.md). Phone checklist: [docs/PHONE-TEST.md](docs/PHONE-TEST.md). Plan: [docs/PLAN.md](docs/PLAN.md).
