// Builds the stage page into the app's assets.
import { build } from 'esbuild'
import { copyFile, mkdir } from 'node:fs/promises'

const out = '../app/src/main/assets/web'
await mkdir(out, { recursive: true })
await build({
  entryPoints: ['src/stage.js'],
  outfile: `${out}/stage.js`,
  bundle: true,
  minify: true,
  format: 'iife',
  target: 'es2020',
  banner: { js: '/*! Includes banana-live2d-player 0.18.0 (AGPL-3.0-only) and pinyin-pro (MIT), see the LICENSE-* files */' },
})
await copyFile('node_modules/pinyin-pro/LICENSE', `${out}/LICENSE-pinyin-pro.txt`)
await copyFile('src/index.html', `${out}/index.html`)
await copyFile('node_modules/banana-live2d-player/LICENSE.md', `${out}/LICENSE-banana-live2d-player.md`)
