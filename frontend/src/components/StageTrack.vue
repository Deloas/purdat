<script setup lang="ts">
import { computed } from 'vue'
import type { StageTrackItem } from '../types'
import { fmtMs, fmt1 } from '../lib/format'

const props = defineProps<{
  items: StageTrackItem[] | null | undefined
  /** 真实 sysbench 负载总时长（秒，取自 workloadImpact.durationS）；null/缺省时图例不得声称含负载窗口 */
  loadSeconds?: number | null
}>()

const items = computed(() => props.items ?? [])
const executeLegend = computed(() =>
  props.loadSeconds != null && props.loadSeconds > 0
    ? `EXECUTE 执行窗口（含 ${fmt1(props.loadSeconds)} s sysbench 负载）`
    : 'EXECUTE 执行窗口（顺序执行语句）',
)
const total = computed(() => items.value.reduce((s, i) => s + (i.durationMs ?? 0), 0))
const max = computed(() => Math.max(1, ...items.value.map((i) => i.durationMs ?? 0)))

// EXECUTE 是含负载窗口的执行段，用强调色；其余准备/校验段用鼠尾草绿
function dominant(code: string): boolean {
  return code === 'EXECUTE'
}

function widthPct(ms: number | null): string {
  if (!ms) return '0%'
  return `${Math.max(1.5, (ms / max.value) * 100)}%`
}

function totalPct(ms: number | null): string {
  if (!ms || !total.value) return '0%'
  return `${(ms / total.value) * 100}%`
}
</script>

<template>
  <div v-reveal>
    <div class="stage-total" role="img" :aria-label="`${items.length} 个阶段总耗时 ${fmtMs(total)}，执行段占 ${fmt1(((items.find((i) => i.code === 'EXECUTE')?.durationMs ?? 0) / (total || 1)) * 100)}%`">
      <div
        v-for="(item, idx) in items"
        :key="`total-${item.code}-${idx}`"
        class="stage-total__seg"
        :class="dominant(item.code) ? 'stage-total__seg--warm' : 'stage-total__seg--ok'"
        :style="{ width: totalPct(item.durationMs), transitionDelay: `${idx * 70}ms` }"
        :title="`${item.label}：${fmtMs(item.durationMs)}`"
      ></div>
    </div>
    <div class="stage-legend" aria-hidden="true">
      <span class="stage-legend__item">
        <span class="stage-legend__swatch" style="background: #8a9a6b"></span>环境准备 · 克隆 · 校验 · 聚合
      </span>
      <span class="stage-legend__item">
        <span class="stage-legend__swatch" style="background: var(--accent-line)"></span>{{ executeLegend }}
      </span>
    </div>

    <div class="stage-rows">
      <div v-for="(item, idx) in items" :key="`row-${item.code}-${idx}`" class="stage-row">
        <div class="stage-row__name">
          <span class="stage-row__code" translate="no">{{ item.code }}</span>
          <span class="break-anywhere">{{ item.label }}</span>
        </div>
        <div class="stage-row__track" aria-hidden="true">
          <div
            class="stage-row__bar"
            :class="{ 'stage-row__bar--dominant': dominant(item.code) }"
            :style="{ width: widthPct(item.durationMs), transitionDelay: `${120 + idx * 80}ms` }"
          ></div>
        </div>
        <div class="stage-row__dur">
          {{ fmtMs(item.durationMs) }}
          <span class="stage-row__pct num">{{ fmt1(((item.durationMs ?? 0) / (total || 1)) * 100) }}%</span>
        </div>
      </div>
    </div>

    <slot />
  </div>
</template>
