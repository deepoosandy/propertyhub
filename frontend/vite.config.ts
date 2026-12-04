/// <reference types="vitest/config" />
import tailwindcss from '@tailwindcss/vite'
import react from '@vitejs/plugin-react'
import { rmSync } from 'node:fs'
import { join, resolve } from 'node:path'
import { fileURLToPath, URL } from 'node:url'
import { defineConfig, type Plugin } from 'vite'

/** The MSW service worker lives in public/ for dev and tests; it must never be deployed. */
const dropMockWorker = (): Plugin => {
  let outDir = ''
  return {
    name: 'drop-mock-service-worker',
    apply: 'build',
    // resolve against the project root so relative, absolute and --outDir paths all work
    configResolved: (c) => { outDir = resolve(c.root, c.build.outDir) },
    closeBundle: () => rmSync(join(outDir, 'mockServiceWorker.js'), { force: true }),
  }
}

export default defineConfig({
  plugins: [react(), tailwindcss(), dropMockWorker()],
  resolve: { alias: { '@': fileURLToPath(new URL('./src', import.meta.url)) } },
  // /media: image URLs are relative in the backend's local profile.
  server: { proxy: { '/api': 'http://localhost:8080', '/media': 'http://localhost:8080' } },
  test: {
    globals: true,
    environment: 'jsdom',
    environmentOptions: { jsdom: { url: 'http://localhost:3000/' } },
    env: { VITE_API_BASE_URL: 'http://localhost:3000/api/v1', VITE_USE_MOCKS: 'true', VITE_MOCK_UNBUILT: 'false' },
    setupFiles: ['./src/test/setup.ts'],
  },
})
