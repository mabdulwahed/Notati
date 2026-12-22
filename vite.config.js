import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'

// Relative base so the build works on GitHub Pages (/Notati/) and inside Capacitor later.
export default defineConfig({
  plugins: [react()],
  base: './',
  // Older targets rewrite :dir() to a guess from the page language, which breaks the direction of mixed-language lists.
  build: { cssTarget: ['chrome120', 'firefox128', 'safari17'] },
})
