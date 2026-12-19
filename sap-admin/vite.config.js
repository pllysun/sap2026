import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'
import Components from 'unplugin-vue-components/vite'
import { ElementPlusResolver } from 'unplugin-vue-components/resolvers'

export default defineConfig(({ command }) => ({
  base: process.env.VITE_BASE_URL || (command === 'build' ? '/admin/' : '/'),
  plugins: [
    vue(),
    Components({ dirs: [], dts: false, resolvers: [ElementPlusResolver()] })
  ],
  server: {
    port: 3000,
    proxy: {
      '/api': {
        target: process.env.SAP_DEV_API_TARGET || 'http://localhost:8081',
        changeOrigin: true
      }
    }
  },
  resolve: {
    alias: {
      '@': '/src'
    }
  }
}))
