/// <reference types="vitest/config" />
import tailwindcss from '@tailwindcss/vite'
import react from '@vitejs/plugin-react'
import { existsSync, readFileSync, rmSync, writeFileSync } from 'node:fs'
import { join, resolve } from 'node:path'
import { fileURLToPath, URL } from 'node:url'
import { defineConfig, loadEnv, type Plugin } from 'vite'
import { mediaOriginFor, renderPagesHeaders } from './build/pagesHeaders.ts'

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

/** Cloudflare Pages `_headers`: fill in the API and photo origins (CSP) from VITE_API_BASE_URL and VITE_MEDIA_ORIGIN. */
const pagesHeaders = (): Plugin => {
  let file = ''
  let apiBaseUrl: string | undefined
  let mediaOrigin: string | undefined
  return {
    name: 'pages-headers',
    apply: 'build',
    configResolved: (c) => {
      file = join(resolve(c.root, c.build.outDir), '_headers')
      const env = loadEnv(c.mode, c.envDir || c.root, 'VITE_')
      apiBaseUrl = env.VITE_API_BASE_URL
      // Fails the production build early when the photo origin is missing or malformed.
      mediaOrigin = mediaOriginFor(c.mode, apiBaseUrl, env.VITE_MEDIA_ORIGIN)
    },
    closeBundle: () => {
      if (existsSync(file)) writeFileSync(file, renderPagesHeaders(readFileSync(file, 'utf8'), apiBaseUrl, mediaOrigin))
    },
  }
}

export default defineConfig({
  plugins: [react(), tailwindcss(), dropMockWorker(), pagesHeaders()],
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
