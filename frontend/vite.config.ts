import vue from '@vitejs/plugin-vue'
import { defineConfig } from 'vite'

const rawBase = process.env.VITE_BASE_PATH?.trim() || '/'
const base = rawBase.endsWith('/') ? rawBase : `${rawBase}/`

// 开发和生产环境都由浏览器输入 API Key；代理不再覆盖 Authorization 请求头。
export default defineConfig({
  base,
  plugins: [vue()],
  server: {
    proxy: {
      '^/api/': {
        target: process.env.VITE_BACKEND_TARGET || 'http://127.0.0.1:8080',
        changeOrigin: true,
      },
    },
  },
})