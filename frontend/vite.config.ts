import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'
import { VitePWA } from 'vite-plugin-pwa'

// In development the SPA runs on Vite and calls the Spring Boot backend on :8080 for /api.
// In the jar, the build output is served by Spring Boot from the same origin (AD-1).
// PWA: an installable manifest and a custom service worker (src/sw.ts -> dist/sw.js) for Web Push. The inbox is
// online only, so nothing is precached (no injection point) and there is no offline cache.
export default defineConfig(({ command }) => ({
  // Relative asset URLs in the build: the backend's <base href> places them under "/" or a sub-path (SEHATI_BASE_PATH).
  base: command === 'build' ? './' : '/',
  plugins: [
    react(),
    VitePWA({
      strategies: 'injectManifest',
      srcDir: 'src',
      filename: 'sw.ts',
      injectRegister: false,
      injectManifest: { injectionPoint: undefined },
      includeAssets: ['favicon.svg', 'icons/apple-touch-icon.png'],
      manifest: {
        name: 'Sehati',
        short_name: 'Sehati',
        description: 'Your care notices: referrals, results, medicines and reminders',
        lang: 'en',
        // Relative to the manifest, so the installed app opens under the base path.
        start_url: '.',
        scope: '.',
        display: 'standalone',
        orientation: 'portrait',
        background_color: '#f4f6f5',
        theme_color: '#0d6e5a',
        icons: [
          { src: 'icons/icon-192.png', sizes: '192x192', type: 'image/png' },
          { src: 'icons/icon-512.png', sizes: '512x512', type: 'image/png' },
          { src: 'icons/icon-maskable-512.png', sizes: '512x512', type: 'image/png', purpose: 'maskable' },
        ],
      },
      devOptions: { enabled: true, type: 'module' },
    }),
  ],
  server: {
    port: 5174,
    proxy: { '/api': 'http://localhost:8080' },
  },
}))
