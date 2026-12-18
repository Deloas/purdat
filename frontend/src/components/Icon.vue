<script setup lang="ts">
import { computed } from 'vue'

// 统一 1.5px 线性图标，currentColor 继承；禁止 emoji 充当图标。
const props = withDefaults(defineProps<{ name: string; size?: number | string }>(), { size: 16 })

const paths: Record<string, string> = {
  check: 'M4 8.5l2.6 2.6L12 5.5M4 12.5l2.6 2.6L12 9.5',
  copy: 'M5 4h7a1 1 0 0 1 1 1v7M4 8h7a1 1 0 0 1 1 1v7a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1V9a1 1 0 0 1 1-1z',
  download: 'M8 3v8m0 0L4.8 7.8M8 11l3.2-3.2M3.5 13.5v1A1.5 1.5 0 0 0 5 16h6a1.5 1.5 0 0 0 1.5-1.5v-1',
  external: 'M9 4h3v3M12 4L6.5 9.5M10 6.5H4.5A1.5 1.5 0 0 0 3 8v6.5A1.5 1.5 0 0 0 4.5 16h6A1.5 1.5 0 0 0 12 14.5V9',
  warning: 'M8 3.2 14.6 14H1.4L8 3.2zM8 7.4v3.1m0 2.3v.2',
  info: 'M8 3.5a4.5 4.5 0 1 0 0 9 4.5 4.5 0 0 0 0-9zm0 3.6v.1M8 9.2v3.3',
  chevron: 'M6 4l4 4-4 4',
  arrowLeft: 'M10 4 4 8l6 4M4 8h8.5',
  plus: 'M8 3.5v9M3.5 8h9',
  database:
    'M8 3c3 0 5 1 5 2.2v5.6C13 12 11 13 8 13s-5-1-5-2.2V5.2C3 4 5 3 8 3zm0 0c3 0 5 1 5 2.2S11 7.4 8 7.4 3 6.4 3 5.2 5 3 8 3zm-5 5c0 1.2 2 2.2 5 2.2s5-1 5-2.2',
  pulse: 'M2 8h3l1.6-4 2.8 8L11 8h3',
  lock: 'M5 7h6v7H5zM6.5 7V5.6a1.5 1.5 0 0 1 3 0V7M8 10v1.4',
  flask: 'M6 3h4M7 3v4L3.8 13a1.4 1.4 0 0 0 1.2 2h6a1.4 1.4 0 0 0 1.2-2L9 7V3M5.4 11h5.2',
  doc: 'M5 3h4l4 4v8a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1V4a1 1 0 0 1 1-1zm4 0v4h4M7 11h4M7 13.5h4',
  shield: 'M8 2.5 12.5 4v3.6c0 2.9-1.9 4.9-4.5 5.9C5.4 12.5 3.5 10.5 3.5 7.6V4L8 2.5zM5.8 8l1.5 1.5 2.9-3',
  refresh: 'M12.5 8a4.5 4.5 0 1 1-1.32-3.18M12.5 2.8v2.6H9.9',
}

const d = computed(() => paths[props.name] ?? paths.info)
</script>

<template>
  <svg
    class="icon"
    :width="size"
    :height="size"
    viewBox="0 0 16 16"
    fill="none"
    stroke="currentColor"
    stroke-width="1.5"
    stroke-linecap="round"
    stroke-linejoin="round"
    aria-hidden="true"
    focusable="false"
  >
    <path :d="d" />
  </svg>
</template>
