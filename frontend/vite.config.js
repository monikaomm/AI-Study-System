import { fileURLToPath, URL } from 'node:url'
import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'
import Components from 'unplugin-vue-components/vite'
import { ElementPlusResolver } from 'unplugin-vue-components/resolvers'
import { VantResolver } from '@vant/auto-import-resolver'

// Element Plus（教师端）与 Vant（学生 / 家长端）按需引入：模板里用到哪个组件才打包哪个
export default defineConfig({
  plugins: [
    vue(),
    Components({ resolvers: [ElementPlusResolver(), VantResolver()], dts: false }),
  ],
  resolve: {
    alias: { '@': fileURLToPath(new URL('./src', import.meta.url)) },
  },
  server: {
    port: 5173,
    strictPort: true,
    proxy: {
      // 后端 Spring Boot（backend/run-local.ps1）；用 127.0.0.1 避免 localhost 先解析到 IPv6
      '/api': { target: process.env.LOCAL_API_TARGET || 'http://127.0.0.1:8080' },
    },
  },
})
