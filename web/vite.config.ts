import vue from '@vitejs/plugin-vue'
import { defineConfig } from 'vitest/config'
import vuetify from 'vite-plugin-vuetify'

// In development the authorization server runs on :9000 and the web app sees it on /auth of the same origin,
// as in production (where the reverse proxy takes care of it): no CORS, no cookies across different domains.
export default defineConfig({
  plugins: [vue(), vuetify({ autoImport: true })],
  server: {
    host: '127.0.0.1',
    port: 5173,
    strictPort: true,
    proxy: { '/auth': { target: 'http://127.0.0.1:9000', changeOrigin: false } },
  },
  test: {
    environment: 'node',
  },
})
