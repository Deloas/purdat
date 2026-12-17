import { createRouter, createWebHistory } from 'vue-router'
import ReportView from './views/ReportView.vue'

// Spring 把 /runs/{runCode} forward 到 /report.html，浏览器 URL 保持 /runs/...，
// 因此 History base 为 '/'；report.html 入口内的 router 直接读 location.pathname。
export const router = createRouter({
  history: createWebHistory('/'),
  routes: [
    { path: '/runs/:runCode', name: 'report', component: ReportView, props: true },
    {
      // 仅 dev 下访问 / 会被 vite 中间件重写到 report.html；给个可用落点。
      path: '/',
      redirect: { name: 'report', params: { runCode: 'RH-20261217-0020' }, query: { fixture: '1' } },
    },
    { path: '/:pathMatch(.*)*', redirect: '/' },
  ],
  scrollBehavior(to, _from, savedPosition) {
    if (savedPosition) return savedPosition
    if (to.hash) return { el: to.hash, behavior: 'smooth', top: 112 }
    return { top: 0 }
  },
})
