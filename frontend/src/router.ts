import { createRouter, createWebHistory } from 'vue-router'
import EntryView from './views/EntryView.vue'
import ReportView from './views/ReportView.vue'

// 双 HTML 入口共用本路由：
// - /            → static/index.html（VS-5 Vue 入口页）
// - /runs/{code} → WebConfig forward 到 static/report.html（报告页）
// 两个 HTML 挂载同一个 App；SPA 内 router.push 可在两页间无刷新跳转，
// 浏览器直接打开/刷新 /runs/* 时由 Spring forward 到 report.html 引导。
export const router = createRouter({
  history: createWebHistory('/'),
  routes: [
    { path: '/', name: 'entry', component: EntryView },
    { path: '/runs/:runCode', name: 'report', component: ReportView, props: true },
    { path: '/:pathMatch(.*)*', redirect: '/' },
  ],
  scrollBehavior(to, _from, savedPosition) {
    if (savedPosition) return savedPosition
    if (to.hash) return { el: to.hash, behavior: 'smooth', top: 112 }
    return { top: 0 }
  },
})
