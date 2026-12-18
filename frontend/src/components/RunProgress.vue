<script setup lang="ts">
/**
 * VS-5 非终态运行反馈（诚实进度）。
 *
 * 数据全部来自 GET /api/runs/{code} 的真实轮询：
 * - 阶段「完成」只由 stageTrack 中已落库的点驱动；
 * - 阶段「进行中」只由顶层 status / currentStage 驱动；
 * - 不计算/展示任何百分比，不预测剩余时间；
 * - 秒表仅表达「本页面观察到的流逝时间」，文案明确其来源是浏览器轮询观测。
 */
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import Icon from './Icon.vue'
import StatusPill from './StatusPill.vue'
import type { RunViewResponse, StageTrackItem } from '../types'

const props = withDefaults(
  defineProps<{ data: RunViewResponse; pollError?: string | null; pollIntervalMs?: number }>(),
  { pollError: null, pollIntervalMs: 1000 },
)
const pollIntervalS = computed(() => props.pollIntervalMs / 1000)
defineEmits<{ (e: 'refresh'): void }>()

interface PhaseDef {
  code: string
  label: string
  hint: string
  /** 对应的真实 stageTrack.code；PREFLIGHT 无独立落库点，单独由 status 驱动。 */
  match: string[]
}

// 与后端 RehearsalOrchestrator 的真实阶段码一一对应（顺序即已知执行顺序）。
const PHASES: PhaseDef[] = [
  { code: 'PREFLIGHT', label: '预检与基线抓取', hint: '连接源实例、读取 sql_mode、计算对象级基线 hash', match: [] },
  { code: 'START_CONTAINER', label: '起一次性临时实例', hint: 'docker run 一个一次性 MySQL 克隆目标容器（版本以环境指纹为准）', match: ['START_CONTAINER'] },
  { code: 'CLONE', label: '克隆源库', hint: '物理 CLONE（失败可降级逻辑克隆）+ datadir 准备', match: ['PHYSICAL_CLONE', 'LOGICAL_CLONE', 'DATADIR_PREPARE'] },
  { code: 'VERIFY', label: '克隆校验', hint: 'ANALYZE 后对关键表做 COUNT / CHECKSUM 一致性比对', match: ['VERIFY'] },
  { code: 'EXECUTE', label: '顺序执行变更', hint: '在克隆实例上按提交顺序真跑 SQL，首败即停', match: ['EXECUTE'] },
  { code: 'AGGREGATE', label: '汇总证据并生成报告', hint: '装配语句记录、阶段轨迹与报告 JSON', match: ['AGGREGATE'] },
]

const TERMINAL = new Set(['SUCCEEDED', 'FAILED', 'TIMEOUT'])

const pointsByCode = computed(() => {
  const map = new Map<string, StageTrackItem>()
  for (const p of props.data.stageTrack ?? []) map.set(p.code, p)
  return map
})

type PhaseState = 'done' | 'active' | 'pending'

function phaseState(def: PhaseDef): PhaseState {
  const status = props.data.status
  if (def.match.some((c) => pointsByCode.value.has(c))) return 'done'
  if (TERMINAL.has(status)) return 'pending'

  if (status === 'PREFLIGHT' && def.code === 'PREFLIGHT') return 'active'
  if (status === 'CLONING') {
    const hasStart = pointsByCode.value.has('START_CONTAINER')
    const hasClone = ['PHYSICAL_CLONE', 'LOGICAL_CLONE'].some((c) => pointsByCode.value.has(c))
    if (!hasStart && def.code === 'START_CONTAINER') return 'active'
    if (hasStart && !hasClone && def.code === 'CLONE') return 'active'
    if (hasClone && !pointsByCode.value.has('VERIFY') && def.code === 'VERIFY') return 'active'
    // 后端 stageTrack 在克隆+校验整体返回后才补点；无法细分时保持上一判定，
    // 具体服务端文案以 currentStage 为准（模板中原样展示）。
  }
  if (status === 'RUNNING' && def.code === 'EXECUTE') return 'active'
  if (status === 'AGGREGATING' && def.code === 'AGGREGATE') return 'active'
  if (status === 'QUEUED') return 'pending'
  return 'pending'
}

function phaseDuration(def: PhaseDef): number | null {
  let sum = 0
  let found = false
  for (const code of def.match) {
    const p = pointsByCode.value.get(code)
    if (p && typeof p.durationMs === 'number') {
      sum += p.durationMs
      found = true
    }
  }
  return found ? sum : null
}

const headline = computed(() => {
  switch (props.data.status) {
    case 'QUEUED':
      return '排队等待执行'
    case 'PREFLIGHT':
      return '正在预检源实例并抓取基线'
    case 'CLONING':
      return '正在准备一次性克隆实例'
    case 'RUNNING':
      return '正在克隆实例上顺序执行变更'
    case 'AGGREGATING':
      return '正在汇总证据并生成报告'
    default:
      return props.data.currentStage ?? '预演进行中'
  }
})

const statusTone = computed<'unknown' | 'accent' | 'fail' | 'ok'>(() => {
  switch (props.data.status) {
    case 'SUCCEEDED':
      return 'ok'
    case 'FAILED':
    case 'TIMEOUT':
      return 'fail'
    case 'QUEUED':
      return 'unknown'
    default:
      return 'accent'
  }
})

const statusIcon = computed(() => {
  switch (props.data.status) {
    case 'SUCCEEDED':
      return 'check'
    case 'FAILED':
    case 'TIMEOUT':
      return 'warning'
    case 'QUEUED':
      return 'info'
    default:
      return 'pulse'
  }
})

// 浏览器侧秒表：只陈述可观测事实（本页已等待多久 / 当前状态已持续多久）。
const mountedAt = Date.now()
const stageSince = ref(Date.now())
const now = ref(Date.now())
let timer: number | undefined

const statusKey = computed(() => `${props.data.status}|${props.data.currentStage ?? ''}`)
watch(statusKey, () => {
  stageSince.value = Date.now()
})

onMounted(() => {
  timer = window.setInterval(() => {
    now.value = Date.now()
  }, 1000)
})
onBeforeUnmount(() => {
  if (timer !== undefined) window.clearInterval(timer)
})

function clock(ms: number): string {
  const total = Math.max(0, Math.floor(ms / 1000))
  const m = Math.floor(total / 60)
  const s = total % 60
  return `${String(m).padStart(2, '0')}:${String(s).padStart(2, '0')}`
}

const pageElapsed = computed(() => clock(now.value - mountedAt))
const stageElapsed = computed(() => clock(now.value - stageSince.value))
const showServerStage = computed(() => {
  const s = props.data.currentStage
  return !!s && s !== headline.value
})

const rawPoints = computed(() => props.data.stageTrack ?? [])
</script>

<template>
  <main id="main" tabindex="-1" class="rp" aria-labelledby="rp-title">
    <header class="rp__head">
      <p class="rp__eyebrow">LIVE RUN · <span class="num">{{ data.runCode }}</span></p>
      <h1 id="rp-title" class="rp__title">{{ headline }}<span class="rp__dots" aria-hidden="true">…</span></h1>
      <div class="rp__badges">
        <StatusPill :tone="statusTone" :icon="statusIcon">{{ data.status }}</StatusPill>
        <span v-if="showServerStage" class="rp__server-stage">{{ data.currentStage }}</span>
      </div>
      <p class="rp__elapsed">
        <Icon name="pulse" :size="14" />
        本页已等待
        <span class="num rp__elapsed-clock">{{ pageElapsed }}</span>
        <span class="rp__elapsed-note">（浏览器按 {{ pollIntervalS }} 秒轮询观测，非服务端进度）</span>
      </p>
    </header>

    <div v-if="data.queuedReason" class="callout callout--note rp__queued" role="status">
      <Icon name="info" :size="15" />
      <div>
        <p class="callout__title">当前在排队</p>
        <p class="callout__body">{{ data.queuedReason }}</p>
      </div>
    </div>

    <ol class="ladder" aria-label="预演阶段（完成状态仅来自服务端 stageTrack）">
      <li
        v-for="(phase, i) in PHASES"
        :key="phase.code"
        class="ladder__item"
        :class="`ladder__item--${phaseState(phase)}`"
      >
        <span class="ladder__marker" aria-hidden="true">
          <svg v-if="phaseState(phase) === 'done'" viewBox="0 0 16 16" width="15" height="15">
            <path d="M3 8.5 6.5 12 13 4.5" fill="none" stroke="currentColor" stroke-width="1.8"
                  stroke-linecap="round" stroke-linejoin="round" />
          </svg>
          <span v-else-if="phaseState(phase) === 'active'" class="ladder__pulse" />
          <span v-else class="ladder__hollow" />
        </span>
        <div class="ladder__body">
          <div class="ladder__row">
            <span class="ladder__index num">{{ String(i + 1).padStart(2, '0') }}</span>
            <span class="ladder__label">{{ phase.label }}</span>
            <span class="ladder__dur num">
              <template v-if="phaseState(phase) === 'done' && phaseDuration(phase) !== null">
                {{ (phaseDuration(phase) as number / 1000).toFixed(1) }} s
              </template>
              <template v-else-if="phaseState(phase) === 'active'">
                本状态已观察 {{ stageElapsed }}
              </template>
              <template v-else>未开始</template>
            </span>
          </div>
          <p class="ladder__hint">{{ phase.hint }}</p>
        </div>
      </li>
    </ol>

    <p class="rp__honest">
      <Icon name="shield" :size="14" />
      页面只展示服务端真实返回的阶段与耗时；在阶段点落库前，不会把任何阶段标记为完成，也不提供百分比或预计剩余时间。
    </p>

    <details v-if="rawPoints.length" class="rp__raw">
      <summary>原始 stageTrack（{{ rawPoints.length }} 个已落库阶段点）</summary>
      <table class="rp__raw-table">
        <thead>
          <tr><th scope="col">code</th><th scope="col">label</th><th scope="col">status</th><th scope="col">durationMs</th></tr>
        </thead>
        <tbody>
          <tr v-for="p in rawPoints" :key="p.code">
            <td class="num">{{ p.code }}</td>
            <td>{{ p.label }}</td>
            <td class="num">{{ p.status }}</td>
            <td class="num">{{ p.durationMs ?? '—' }}</td>
          </tr>
        </tbody>
      </table>
    </details>

    <p v-if="pollError" class="rp__pollerr" role="status">
      <Icon name="warning" :size="14" />
      最近一次状态轮询失败：{{ pollError }}；页面将继续按 {{ pollIntervalS }} 秒间隔重试。
    </p>

    <div class="rp__actions">
      <button type="button" class="btn btn--primary" @click="$emit('refresh')">
        <Icon name="pulse" :size="15" />
        立即刷新状态
      </button>
      <RouterLink class="btn" to="/">
        <Icon name="plus" :size="15" />
        再提交一条
      </RouterLink>
    </div>
  </main>
</template>

<style scoped>
.rp {
  max-width: 860px;
  margin: 0 auto;
  padding: var(--sp-10) var(--sp-6) var(--sp-18);
}

.rp__eyebrow {
  font-family: var(--font-mono);
  font-size: var(--fs-eyebrow);
  letter-spacing: 0.14em;
  text-transform: uppercase;
  color: var(--ink-3);
  margin: 0 0 var(--sp-3);
}

.rp__title {
  font-family: var(--font-serif);
  font-weight: 500;
  font-size: var(--fs-h1);
  line-height: 1.25;
  color: var(--ink);
  margin: 0 0 var(--sp-4);
  text-wrap: balance;
}

.rp__dots {
  color: var(--accent);
}

.rp__badges {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: var(--sp-3);
  margin-bottom: var(--sp-4);
}

.rp__server-stage {
  font-size: var(--fs-caption);
  color: var(--ink-2);
  border-left: 1px solid var(--rule-strong);
  padding-left: var(--sp-3);
}

.rp__elapsed {
  display: flex;
  align-items: baseline;
  flex-wrap: wrap;
  gap: var(--sp-2);
  font-size: var(--fs-body);
  color: var(--ink-2);
  margin: 0 0 var(--sp-6);
}

.rp__elapsed svg {
  align-self: center;
  color: var(--accent);
}

.rp__elapsed-clock {
  font-family: var(--font-mono);
  font-size: 22px;
  font-weight: 600;
  color: var(--accent);
  letter-spacing: 0.04em;
}

.rp__elapsed-note {
  font-size: var(--fs-caption);
  color: var(--ink-4);
}

.rp__queued {
  margin-bottom: var(--sp-6);
}

/* ---- 阶段阶梯 ---- */
.ladder {
  list-style: none;
  margin: 0 0 var(--sp-6);
  padding: var(--sp-2) 0;
  border-top: 1px solid var(--rule);
}

.ladder__item {
  display: grid;
  grid-template-columns: 28px 1fr;
  gap: var(--sp-3);
  padding: var(--sp-4) 0;
  border-bottom: 1px solid var(--rule);
  position: relative;
}

.ladder__marker {
  display: flex;
  align-items: flex-start;
  justify-content: center;
  padding-top: 2px;
  color: var(--ok);
}

.ladder__hollow {
  width: 14px;
  height: 14px;
  border-radius: 50%;
  border: 1.5px dashed var(--rule-strong);
  background: transparent;
}

.ladder__pulse {
  width: 14px;
  height: 14px;
  border-radius: 50%;
  background: var(--accent);
  position: relative;
}

.ladder__pulse::after {
  content: '';
  position: absolute;
  inset: -5px;
  border-radius: 50%;
  border: 1px solid var(--accent-line);
  animation: rp-ring 1.8s var(--ease-out) infinite;
}

@keyframes rp-ring {
  0% {
    transform: scale(0.6);
    opacity: 0.9;
  }
  100% {
    transform: scale(1.5);
    opacity: 0;
  }
}

.ladder__body {
  min-width: 0;
}

.ladder__row {
  display: flex;
  align-items: baseline;
  gap: var(--sp-3);
  flex-wrap: wrap;
}

.ladder__index {
  font-family: var(--font-mono);
  font-size: var(--fs-eyebrow);
  color: var(--ink-index);
  letter-spacing: 0.1em;
}

.ladder__label {
  font-size: var(--fs-body-l);
  font-weight: 500;
  color: var(--ink);
}

.ladder__dur {
  margin-left: auto;
  font-family: var(--font-mono);
  font-size: var(--fs-caption);
  color: var(--ink-3);
}

.ladder__hint {
  margin: var(--sp-1) 0 0;
  font-size: var(--fs-caption);
  line-height: 1.6;
  color: var(--ink-3);
}

.ladder__item--pending .ladder__label {
  color: var(--ink-3);
}

.ladder__item--active .ladder__label {
  color: var(--accent);
}

.ladder__item--active .ladder__dur {
  color: var(--accent);
}

.rp__honest {
  display: flex;
  gap: var(--sp-2);
  align-items: flex-start;
  font-size: var(--fs-caption);
  line-height: 1.7;
  color: var(--ink-3);
  background: var(--paper-sunken);
  border-left: 2px solid var(--rule-strong);
  padding: var(--sp-3) var(--sp-4);
  margin: 0 0 var(--sp-5);
}

.rp__honest svg {
  flex: none;
  margin-top: 2px;
}

.rp__raw {
  margin-bottom: var(--sp-5);
  border: 1px solid var(--rule);
  border-radius: var(--r-sm);
  background: var(--paper-raised);
}

.rp__raw summary {
  cursor: pointer;
  padding: var(--sp-3) var(--sp-4);
  font-size: var(--fs-caption);
  color: var(--ink-2);
  user-select: none;
}

.rp__raw summary:hover {
  color: var(--accent);
}

.rp__raw-table {
  width: 100%;
  border-collapse: collapse;
  font-size: var(--fs-code);
  font-family: var(--font-mono);
  border-top: 1px solid var(--rule);
}

.rp__raw-table th,
.rp__raw-table td {
  text-align: left;
  padding: 6px var(--sp-4);
  border-bottom: 1px solid var(--rule);
  vertical-align: top;
}

.rp__raw-table th {
  font-weight: 500;
  color: var(--ink-3);
  background: var(--paper-sunken);
}

.rp__pollerr {
  display: flex;
  gap: var(--sp-2);
  align-items: center;
  color: var(--fail);
  font-size: var(--fs-caption);
  margin: 0 0 var(--sp-4);
}

.rp__actions {
  display: flex;
  gap: var(--sp-3);
  flex-wrap: wrap;
}

@media (max-width: 720px) {
  .rp {
    padding: var(--sp-6) var(--sp-4) var(--sp-12);
  }
  .ladder__dur {
    margin-left: 0;
    flex-basis: 100%;
  }
}

@media (prefers-reduced-motion: reduce) {
  .ladder__pulse::after {
    animation: none;
    opacity: 0;
  }
}
</style>
