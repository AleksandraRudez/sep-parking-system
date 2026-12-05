import react from '@vitejs/plugin-react'
import { defineConfig } from 'vite'
import { VitePWA } from 'vite-plugin-pwa'

const bankApiTarget = process.env.BANK_API_TARGET ?? 'http://localhost:8090'

export default defineConfig({
  plugins: [
    react(),
    VitePWA({
      registerType: 'autoUpdate',
      includeAssets: ['icon.svg'],
      manifest: {
        name: 'Acquirer mobilno bankarstvo',
        short_name: 'Acquirer Banka',
        description: 'Demo mobilna aplikacija za NBS IPS QR plaćanja.',
        theme_color: '#14354a',
        background_color: '#f2f6f7',
        display: 'standalone',
        start_url: '/',
        icons: [{ src: '/icon.svg', sizes: 'any', type: 'image/svg+xml', purpose: 'any maskable' }],
      },
    }),
  ],
  server: {
    port: 5174,
    proxy: {
      '/api': { target: bankApiTarget, changeOrigin: true },
    },
  },
})
