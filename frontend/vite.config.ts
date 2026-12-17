import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'
import { fileURLToPath, URL } from 'node:url'

// 报告页 MPA 工程：
// - dev: 5173，/api 代理到 Spring Boot :18080；/runs/* 与 / 内部重写到 report.html（保留浏览器 URL）
// - build: 产物直接写入 ../src/main/resources/static/report.html + report-assets/，
//   emptyOutDir=false，保留 VS-1 原生首页 index.html/app.js/styles.css
export default defineConfig({
  plugins: [
    vue(),
    {
      name: 'report-dev-history-rewrite',
      configureServer(server) {
        server.middlewares.use((req, _res, next) => {
          if (req.url === '/' || (req.url?.startsWith('/runs/') ?? false)) {
            req.url = '/report.html'
          }
          next()
        })
      },
    },
  ],
  resolve: {
    alias: {
      '@': fileURLToPath(new URL('./src', import.meta.url)),
    },
  },
  base: '/',
  build: {
    outDir: fileURLToPath(new URL('../src/main/resources/static', import.meta.url)),
    emptyOutDir: false,
    assetsDir: 'report-assets',
    rollupOptions: {
      input: {
        report: fileURLToPath(new URL('./report.html', import.meta.url)),
      },
      output: {
        entryFileNames: 'report-assets/[name]-[hash].js',
        chunkFileNames: 'report-assets/[name]-[hash].js',
        assetFileNames: 'report-assets/[name]-[hash][extname]',
      },
    },
  },
  server: {
    port: 5173,
    strictPort: false,
    proxy: {
      '/api': {
        target: 'http://localhost:18080',
        changeOrigin: true,
      },
    },
  },
})
