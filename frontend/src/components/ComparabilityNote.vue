<script setup lang="ts">
/**
 * VS-9 测量时刻与可比性标注（每份报告都必须出现，含历史单次 run）。
 *
 * 数据来源严格绑定 report.measurementContext；VS-9 之前的旧报告该字段为 null，
 * 走诚实兜底：时间按 createdAt 原始字面值展示并标注「未记录时区」，
 * 批次退化为自身 runCode，声明使用与后端 SINGLE_NOTICE 等价的静态文案。
 * 组件不内置任何历史 run 的观测数值。
 */
import { computed } from 'vue'
import type { ReportBody } from '../types'
import { fmtDateTime, fmtMeasuredAt } from '../lib/format'
import Icon from './Icon.vue'

const props = defineProps<{ report: ReportBody }>()

const mc = computed(() => props.report.measurementContext ?? null)
const legacy = computed(() => !mc.value)

const measuredText = computed(() => {
  if (mc.value?.measuredAt) {
    return fmtMeasuredAt(mc.value.measuredAt, mc.value.zoneId)
  }
  return props.report.createdAt ? fmtDateTime(props.report.createdAt) : '—'
})

const batchId = computed(() => mc.value?.batchId ?? props.report.runCode ?? '—')
const isChild = computed(() => !!mc.value?.parentRunCode)
const isBatchParent = computed(
  () => !isChild.value && (mc.value?.repeatCount ?? 1) > 1,
)

const scopeText = computed(() => {
  if (isChild.value) {
    return `批次 ${mc.value?.parentRunCode} 的第 ${mc.value?.repeatIndex ?? '?'} / ${
      mc.value?.repeatCount ?? '?'
    } 轮子 run`
  }
  if (isBatchParent.value) {
    return `重复测量批次父报告 · 共 ${mc.value?.repeatCount} 轮`
  }
  return '单次运行 · 批次即其自身 runCode'
})

/** 旧报告 measurementContext 缺失时的兜底声明，与后端 SINGLE_NOTICE 保持同一口径。 */
const FALLBACK_NOTICE =
  '本结果为单次测量，仅在本次运行所属批次（其自身 runCode）内可比；不与其他时段、其他批次的运行直接比较或合并。'
const notice = computed(() => mc.value?.notice ?? FALLBACK_NOTICE)
</script>

<template>
  <section class="cmp-scope shell" aria-label="测量时刻与可比性">
    <div class="cmp-scope__head">
      <p class="eyebrow">Measurement Scope / 测量时刻与可比性</p>
      <p v-if="legacy" class="cmp-scope__legacy">旧版报告（VS-9 之前）· 时区与批次字段按兜底口径展示</p>
    </div>

    <dl class="cmp-scope__grid">
      <div class="cmp-item">
        <dt>测量时刻</dt>
        <dd class="num">
          {{ measuredText }}
          <span v-if="legacy" class="cmp-item__warn">（原始时间戳未记录 UTC 偏移，按字面值展示）</span>
        </dd>
      </div>
      <div class="cmp-item">
        <dt>批次标识（父 runCode）</dt>
        <dd class="mono break-anywhere">{{ batchId }}</dd>
      </div>
      <div class="cmp-item">
        <dt>批次归属</dt>
        <dd>
          {{ scopeText }}
          <span v-if="isChild" class="mono cmp-item__sub break-anywhere">
            本报告 runCode：{{ report.runCode }}
          </span>
        </dd>
      </div>
    </dl>

    <div class="callout callout--warn cmp-scope__notice">
      <Icon name="info" />
      <div>
        <p class="callout__title">可比性边界 · 本结果仅在本次批次内可比</p>
        <p>{{ notice }}</p>
      </div>
    </div>
  </section>
</template>

<style scoped>
.cmp-scope {
  margin-top: 22px;
  padding: 16px 20px 18px;
  border: 1px solid var(--rule);
  border-left: 3px solid #c9a24b;
  border-radius: var(--r-md);
  background: var(--paper-raised);
}

.cmp-scope__head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 16px;
  flex-wrap: wrap;
}

.cmp-scope__head .eyebrow {
  margin: 0;
}

.cmp-scope__legacy {
  margin: 0;
  font-size: 11.5px;
  color: var(--ochre-ink, var(--ink-3));
}

.cmp-scope__grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 12px 28px;
  margin: 12px 0 14px;
}

.cmp-item dt {
  font-size: 11px;
  letter-spacing: 0.06em;
  color: var(--ink-3);
  margin-bottom: 3px;
}

.cmp-item dd {
  margin: 0;
  font-size: 13.5px;
  line-height: 1.6;
  color: var(--ink-1);
}

.cmp-item__warn,
.cmp-item__sub {
  display: block;
  font-size: 11.5px;
  color: var(--ink-3);
}

.cmp-scope__notice {
  margin: 0;
}

@media (max-width: 900px) {
  .cmp-scope__grid {
    grid-template-columns: 1fr;
    gap: 10px;
  }
}

@media (prefers-reduced-motion: reduce) {
  .cmp-scope * {
    transition: none !important;
    animation: none !important;
  }
}
</style>
