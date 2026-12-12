import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'

export default defineConfig({
  plugins: [vue()],
  worker: { format: 'es' },
  server: {
    port: 3001,
    proxy: {
      '/api': {
        target: process.env.SAP_DEV_API_TARGET || 'http://localhost:8081',
        changeOrigin: true
      },
      '/mcp': {
        target: 'http://localhost:8081',
        changeOrigin: true
      }
    }
  },
  resolve: {
    alias: {
      '@': '/src'
    }
  }
})
