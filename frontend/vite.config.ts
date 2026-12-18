import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'
import { fileURLToPath, URL } from 'node:url'

// 双入口 MPA 工程（VS-5）：
// - /            → index.html（Vue 入口页 EntryView）
// - /runs/{code} → Spring forward 到 report.html（Vue 报告页）；dev 下中间件重写到 report.html
// - dev: 5173，/api 代理到 Spring Boot :18080
// - build: 产物直接写入 ../src/main/resources/static/ 下的 index.html / report.html + report-assets/，
//   emptyOutDir=false，不清理 static 下的其他文件
export default defineConfig({
  plugins: [
    vue(),
    {
      name: 'report-dev-history-rewrite',
      configureServer(server) {
        server.middlewares.use((req, _res, next) => {
          // / 交给 Vite 默认的 index.html；仅 /runs/* 需要重写到报告页入口。
          if (req.url?.startsWith('/runs/') ?? false) {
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
        index: fileURLToPath(new URL('./index.html', import.meta.url)),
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
