// Downloads the bundled third-party art at pinned commits into app/src/main/assets/. Run: node tools/fetch-assets.mjs
// Every file is checked against the git blob hash recorded in the pinned commit's tree.
import { createHash } from 'node:crypto'
import { mkdir, writeFile } from 'node:fs/promises'
import { dirname, join } from 'node:path'
import { fileURLToPath } from 'node:url'

const assets = join(dirname(fileURLToPath(import.meta.url)), '../app/src/main/assets/characters')

const packs = [
  {
    repo: 'Sonata1015/aigirls-live2d-cnmodels',
    commit: '56cfa05797a4a439d534031e1a4fbc7a56d37493',
    folder: 'characters/deepseek/',
    wanted: /^(rig\.json|pack\.json|avatar\.png|LICENSE\.md|parts\/[\w-]+\.png)$/,
    extra: { 'LICENSE.md': 'LICENSE-REPOSITORY.md' },
    to: 'deepseek/live2d',
  },
  {
    repo: 'lokicorvus/crosspet',
    commit: '397864f8b1d9b20f15181ad26bc5e738cddf3fe6',
    folder: 'characters/deepseek/',
    wanted: /^(character\.json|[\w-]+\.webp)$/,
    extra: { 'characters/LICENSE.md': 'LICENSE.md' },
    to: 'deepseek/chibi',
  },
]

async function get(url) {
  const res = await fetch(url)
  if (!res.ok) throw new Error(`HTTP ${res.status} for ${url}`)
  return res
}

for (const { repo, commit, folder, wanted, extra, to } of packs) {
  const tree = await (await get(`https://api.github.com/repos/${repo}/git/trees/${commit}?recursive=1`)).json()
  if (tree.truncated) throw new Error(`Tree listing for ${repo} is incomplete`)

  const files = tree.tree.flatMap(({ path, sha, type }) => {
    if (type !== 'blob') return []
    if (Object.hasOwn(extra, path)) return [{ path, sha, name: extra[path] }]
    const name = path.startsWith(folder) ? path.slice(folder.length) : ''
    return wanted.test(name) ? [{ path, sha, name }] : []
  })

  await Promise.all(files.map(async ({ path, sha, name }) => {
    const data = Buffer.from(await (await get(`https://raw.githubusercontent.com/${repo}/${commit}/${path}`)).arrayBuffer())
    const actual = createHash('sha1').update(`blob ${data.length}\0`).update(data).digest('hex')
    if (actual !== sha) throw new Error(`Hash mismatch for ${repo}/${path}`)
    const target = join(assets, to, name)
    await mkdir(dirname(target), { recursive: true })
    await writeFile(target, data)
  }))
  console.log(`${to}: ${files.length} files from ${repo}@${commit.slice(0, 7)}`)
}
