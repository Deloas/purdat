<script setup lang="ts">
/**
 * 朴数 Purdat · 卡尺量柱主标识（Vue 内联版，currentColor 取色）。
 *
 * 几何唯一权威来源：frontend/public/brand/purdat-mark-current.svg（32 网格 / 单线 1.9 / 圆头），
 * 两者必须逐 path 保持一致；任何几何修改先改权威 SVG 与 docs/design-system.md §15，再同步本文件。
 * 禁止在页面里另画近似圆柱/卡尺替代本组件（品牌一致性契约）。
 *
 * 尺寸契约：
 * - 页头/页脚等 ≥20px 的品牌位使用本组件（建议 24–34px，按排版高度对齐）；
 * - 16px favicon 不要缩放本组件（细节会糊），使用 public/favicon.svg 的 16 网格简化变体 G；
 * - 32/48px favicon 使用 public/brand/purdat-favicon-full.svg 的精缩变体 C。
 */
withDefaults(defineProps<{ size?: number }>(), { size: 28 })
</script>

<template>
  <svg
    class="brand-mark"
    :width="size"
    :height="size"
    viewBox="0 0 32 32"
    fill="none"
    stroke="currentColor"
    stroke-width="1.9"
    stroke-linecap="round"
    stroke-linejoin="round"
    aria-hidden="true"
    focusable="false"
  >
    <!-- 卡尺横梁 -->
    <path d="M4 8.4H28" />
    <!-- 固定爪（左端梁爪一体转弯）+ 内勾脚尖 -->
    <path d="M4 8.4V24" />
    <path d="M4 24H7.7" />
    <!-- 滑动爪 + 内勾脚尖 -->
    <path d="M23.6 8.4V24" />
    <path d="M23.6 24H19.9" />
    <!-- 梁与柱顶之间负空间里悬浮的一道刻度 -->
    <path d="M13.8 10.4V12.4" />
    <!-- 被夹持的数据库柱体：顶椭圆 + 柱身 + 中腰弧 + 底弧（底弧与脚尖同基线 y24） -->
    <ellipse cx="13.8" cy="15.6" rx="4.3" ry="1.6" />
    <path d="M9.5 15.6V22.4" />
    <path d="M18.1 15.6V22.4" />
    <path d="M9.5 19.2a4.3 1.6 0 0 0 8.6 0" />
    <path d="M9.5 22.4a4.3 1.6 0 0 0 8.6 0" />
  </svg>
</template>
