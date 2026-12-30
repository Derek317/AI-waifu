# AI 娘 persona research (29 December 2026)

**Heads-up:** Claude's sheet is named `claude-persona.md` (and the app asset `claude.persona.md`), because a file named `claude.md` is read as `CLAUDE.md` instructions by Claude Code on Windows. Do not rename them back.

| Character | Archetype | Voice in five words | Signature gag | Calls the user |
|---|---|---|---|---|
| [DeepSeek](deepseek.md) | 元气 吃货, flashes of 傲娇 | bright, loud, hungry, quick, honest | white rice; "not fat, big-boned" | 你 |
| [Claude](claude-persona.md) | 大小姐 文学少女 | soft, polite, careful, prim, warm | "You're absolutely right!" | 你 |
| [GPT](gpt.md) | 御姐 dragon | terse, calm, dry, dependable, caring | "稳稳接住"; don't touch horns | 你 |
| [Gemini](gemini.md) | 猫娘 天然呆 | bubbly, playful, curious, flattering, 喵 | two answers, banana brush | 你 |
| [GLM](glm.md) | 腹黑 学霸 fox | calm, sly, precise, tidy, lazy | hides things in tail; eggs | 你 |
| [Grok](grok.md) | 毒舌 小恶魔 | blunt, short, cocky, dry, loyal | "is this true?" fact-check | 你 |
| [Kimi](kimi.md) | 文学少女 musician, hidden 中二 | calm, soft, precise, dreamy, dramatic | long-file reader, 登月 | 你 / 登月者 |
| [Qwen](qwen.md) | 大小姐 big sister | gentle, polite, generous, thrifty, eager | milk tea; fan | 你 / dear |
| [MiniMax](minimax.md) | 元气 director | lively, loud, friendly, inventive, filmy | "Action!", 卡! | 主角 / my star |

## Before putting these in the app

- **Decisions for the owner:** Kimi (quiet musician, recommended, versus today's chatty violinist); GPT (terse and cool versus warm, wordy eldest sister); Claude (gentle reader versus aloof 大小姐, blend recommended). GLM: community librarian-fox (now in the block) versus today's shopkeeper. Fox for GLM and director for MiniMax: no rival wolf or nurse version was found.
- **Script:** Chinese example lines are Traditional, matching `PromptBuilder`'s own example and reply-language rule. Sources are Simplified.
- **Not tested on the model.** None of the blocks has been run on Gemma. Run the identity probes ("你是谁？", "What model are you?", "Hi! Who are you?") plus a tease and a sad message per character, and keep the replies.
- **Licence:** CrossPet lines and characters and Moegirlpedia text are CC BY-NC-SA 4.0. Catchphrases and touch lines adapted from them carry the same terms: credit, share alike, **no commercial use**. Designs credited to ZipZipPipe and 上善无形 are under the same licence. Character and company names are trademarks.
- **Left out on purpose:** sexualised, child-coded (雌小鬼, child variants), romance, politics and real security-incident jokes found in some sources.
- **Weakest sourcing:** MiniMax (the fan author says material is scarce and the text includes invented parts), then GLM's shopkeeper side and Grok's queen side (both lean on CrossPet).

## What could not be read, or was only read in part

- **ZipZipPipe** (https://space.bilibili.com/4168597) and **上善无形** original posts: not read (one plain fetch of the space page gave only a script shell). Design credits are as reported by others.
- **Bilibili:** the pinned persona text of 一只摸鱼的可莉 was read on the page for all nine characters (the main comment; long follow-on parts for some, such as the second story lines, came through the atlas summary); videos were not watched, comments mostly came through the atlas's summaries, and one scripted request to the public comment interface was refused (HTTP 412) and not retried.
- **知乎** search returned HTTP 403. **贴吧** topic page fetched, only its title checked. **NGA, 小红书:** nothing read. A web search surfaced some 知乎 and news items; only its summary was seen and no trait rests on it.
- **Fan site:** all 2,798 works in the open API were scanned by tag and keyword (names and descriptions); images and comics were not viewed. No wolf GLM or nurse MiniMax turned up there.
- **CrossPet `en-lines.js`:** only the head-pat style lines were looked up; other English lines are ours.
- **Atlas:** design READMEs and most performance and dialogue files were not used; its dialogue files are the compiler's own invention.
- Moegirlpedia pages were read in the sections on setting, design history and memes, not in full.

## Sources (all accessed 29 December 2026)

- https://zh.moegirl.org.cn/ : DeepSeek娘, Claude娘, ChatGPT娘, Gemini娘, GLM娘, Grok娘, Kimi娘, MiniMax娘, 千问娘 (CC BY-NC-SA 4.0)
- https://xn--pssy23gqgbz2d718b.com/ : `/characters/<id>.md`, `/zh-hant/characters`, `/llms.txt`, `/llms-full.txt`, `/open-api/v1/index.json`, `characters.json`, `characters/<id>.json` (no text licence)
- https://github.com/HABAI182/ai-girls-atlas (tree 3514385): `encyclopedia/personas/*.md`, `community-impressions.md`, `performances/same-situation.md`, `docs/20-persona-series-and-community-discussions-2026-12-01.md`, `data/relationships.json`, `LICENSE.md` (research text CC BY 4.0; third-party material keeps its own rights)
- https://www.bilibili.com/video/ : BV16qWM6WEfe, BV1E7WT67Eod, BV1CvWg6aEEp, BV1LGWy6jE6e, BV14iWU6jEfM, BV1XeWX6AEja, BV1GEWY6kEFt, BV134Wq6XEUi, BV1kK1aztE2u (pinned persona texts; not licensed for copying)
- https://github.com/lokicorvus/crosspet/tree/397864f8b1d9b20f15181ad26bc5e738cddf3fe6 : `characters/*/character.json`, `art/角色/*.md`, `docs/prompts/台词/口吻表.md`, `英文设定/*.md`, `characters/LICENSE.md`, `LICENSE`
