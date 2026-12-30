// Writes app/src/main/assets/catalog/character-packs.json: which files each character is made of, with size and SHA-256.
// Run: node tools/make-character-catalog.mjs <empty scratch folder>
// Reads the GitHub trees API at the pinned commits and downloads every file once to hash it (about 200 MB; the
// scratch folder is reused). Each download is checked against the git blob hash in the pinned tree.
import { createHash } from 'node:crypto'
import { mkdir, readFile, writeFile } from 'node:fs/promises'
import { dirname, join } from 'node:path'
import { fileURLToPath } from 'node:url'

const scratch = process.argv[2]
if (!scratch) throw new Error('Give a scratch folder for the downloads')

const CN = { repo: 'Sonata1015/aigirls-live2d-cnmodels', commit: '56cfa05797a4a439d534031e1a4fbc7a56d37493' }
const US = { repo: 'Sonata1015/aigirls-live2d-usmodels', commit: '13845c2d0b8988f794b0979861f77ff05f44cff9' }
const CROSSPET = { repo: 'lokicorvus/crosspet', commit: '397864f8b1d9b20f15181ad26bc5e738cddf3fe6' }

const LIVE2D = /^(rig\.json|pack\.json|avatar\.png|LICENSE\.md|parts\/[\w-]+\.png)$/
const CHIBI = /^(character\.json|[\w-]+\.webp)$/

// Credits are from the LICENSE.md files these entries download.
const MODEL = 'Live2D model: @Sonata1015'
const DESIGN = 'Character design: ZipZipPipe (Bilibili)'
const characters = [
  { id: 'deepseek', live2d: CN, bundled: true, credits: `Original character 溟月: 上善无形; maid design: ZipZipPipe (Bilibili). ${MODEL}. Cute version: CrossPet.`, license: 'CC BY-NC-SA 4.0' },
  { id: 'glm', live2d: CN },
  { id: 'kimi', live2d: CN },
  { id: 'minimax', live2d: CN },
  { id: 'qwen', live2d: CN },
  { id: 'gpt', live2d: US, folder: 'astra' },
  { id: 'claude', live2d: US, chibi: "the community's popular Claude 娘 design" },
  { id: 'gemini', live2d: US, chibi: "the community's popular Gemini 娘 design" },
  { id: 'grok', live2d: US },
]

async function get(url) {
  const res = await fetch(url)
  if (!res.ok) throw new Error(`HTTP ${res.status} for ${url}`)
  return res
}

const trees = new Map()
for (const { repo, commit } of [CN, US, CROSSPET]) {
  const tree = await (await get(`https://api.github.com/repos/${repo}/git/trees/${commit}?recursive=1`)).json()
  if (tree.truncated) throw new Error(`Tree listing for ${repo} is incomplete`)
  trees.set(repo, tree.tree.filter((e) => e.type === 'blob'))
}

const blobHash = (data) => createHash('sha1').update(`blob ${data.length}\0`).update(data).digest('hex')

async function fetchFile({ repo, commit }, { path, sha }) {
  const local = join(scratch, repo, path)
  const cached = await readFile(local).catch(() => null)
  if (cached && blobHash(cached) === sha) return cached
  const data = Buffer.from(await (await get(`https://raw.githubusercontent.com/${repo}/${commit}/${path}`)).arrayBuffer())
  if (blobHash(data) !== sha) throw new Error(`Hash mismatch for ${repo}/${path}`)
  await mkdir(dirname(local), { recursive: true })
  await writeFile(local, data)
  return data
}

/** Everything in `folder` that matches, plus the repository's own licence file; `prefix` is the place inside the pack. */
async function source(at, folder, wanted, licence, prefix) {
  const picked = trees.get(at.repo).flatMap((entry) => {
    if (entry.path === licence.from) return [{ ...entry, to: licence.to }]
    const name = entry.path.startsWith(folder) ? entry.path.slice(folder.length) : ''
    return wanted.test(name) ? [{ ...entry, to: prefix + name }] : []
  })
  const files = []
  for (let i = 0; i < picked.length; i += 8) {
    files.push(...await Promise.all(picked.slice(i, i + 8).map(async (entry) => {
      const data = await fetchFile(at, entry)
      return { path: entry.path, to: entry.to, size: data.length, sha256: createHash('sha256').update(data).digest('hex') }
    })))
  }
  return { ...at, files }
}

const entries = []
for (const { id, live2d, folder = id, bundled = false, chibi, credits, license } of characters) {
  const sources = [
    await source(live2d, `characters/${folder}/`, LIVE2D, { from: 'LICENSE.md', to: 'LICENSE-REPOSITORY.md' }, ''),
    await source(CROSSPET, `characters/${id}/`, CHIBI, { from: 'characters/LICENSE.md', to: 'chibi/LICENSE.md' }, 'chibi/'),
  ]
  const names = sources.flatMap((s) => s.files.map((f) => f.to))
  for (const needed of ['pack.json', 'rig.json', 'LICENSE.md', 'LICENSE-REPOSITORY.md', 'chibi/idle.webp', 'chibi/character.json', 'chibi/LICENSE.md']) {
    if (!names.includes(needed)) throw new Error(`${id} has no ${needed}`)
  }
  const pack = JSON.parse(await readFile(join(scratch, live2d.repo, `characters/${folder}/pack.json`), 'utf8'))
  entries.push({
    id,
    bundled,
    accent: pack.accent,
    i18n: Object.fromEntries(['en', 'zh-TW', 'zh-CN'].map((l) => [l, { name: pack.i18n[l].name, tagline: pack.i18n[l].tagline }])),
    license: license ?? 'Full character: personal, non-commercial use only; anything else needs the artists\' permission. Cute version: CC BY-NC-SA 4.0.',
    licenseUrls: sources.map((s) => `https://github.com/${s.repo}/blob/${s.commit}/${s.files.find((f) => f.to.endsWith('LICENSE.md')).path}`),
    credits: credits ?? `${DESIGN}. ${MODEL}. Cute version: CrossPet${chibi ? `, after ${chibi}` : ''}.`,
    sources,
  })
  console.log(id, names.length, 'files', sources.flatMap((s) => s.files).reduce((sum, f) => sum + f.size, 0), 'bytes')
}

const out = join(dirname(fileURLToPath(import.meta.url)), '../app/src/main/assets/catalog/character-packs.json')
await writeFile(out, JSON.stringify({
  notes: 'Generated by tools/make-character-catalog.mjs from the pinned commits; do not edit by hand. A file is at https://raw.githubusercontent.com/<repo>/<commit>/<path>.',
  characters: entries,
}, null, 1) + '\n')
