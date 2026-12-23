import { createHash } from 'node:crypto'
import { readFileSync, readdirSync } from 'node:fs'
import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'

// Writes sw.js with the list of files the website needs offline. A change in any of them gives it a new version.
const serviceWorker = () => ({
  name: 'notati-service-worker',
  apply: 'build',
  enforce: 'post',
  generateBundle(_, bundle) {
    const hash = createHash('sha256')
    const files = ['./']
    for (const [name, out] of Object.entries(bundle).sort(([a], [b]) => a.localeCompare(b))) {
      hash.update(name).update(out.code ?? out.source)
      if (name !== 'index.html' && !name.startsWith('notebooks')) files.push(`./${name}`)
    }
    for (const name of readdirSync('public')) {
      hash.update(name).update(readFileSync(`public/${name}`))
      files.push(`./${name}`)
    }
    const source = readFileSync('src/sw.js', 'utf8')
    hash.update(source)
    this.emitFile({ type: 'asset', fileName: 'sw.js',
      source: `const VERSION = '${hash.digest('hex').slice(0, 12)}'\nconst FILES = ${JSON.stringify(files)}\n${source}` })
  },
})

// Relative base so the build works on GitHub Pages (/Notati/) and inside Capacitor.
export default defineConfig({
  plugins: [react(), serviceWorker()],
  base: './',
  // Older targets rewrite :dir() to a guess from the page language, which breaks the direction of mixed-language lists.
  build: {
    cssTarget: ['chrome120', 'firefox128', 'safari17'],
    rollupOptions: { input: { index: 'index.html', notebooks: 'notebooks/index.html' } }, // the address of the trial (notebooks/move.js)
  },
})
