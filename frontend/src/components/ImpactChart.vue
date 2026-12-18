<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import type { WorkloadImpact } from '../types'
import { linearScale, niceTicks, linePath } from '../lib/scale'
import { fmt1, fmt2, fmtInt } from '../lib/format'

const props = defineProps<{ w: WorkloadImpact }>()

type Tab = 'server' | 'client' | 'p99'
const tab = ref<Tab>('server')

interface Point {
  x: number
  y: number | null
  tps: number | null
  mdl: number | null
  running: number | null
  errors: number | null
}

const W = 1000
const H = 372
const M = { top: 24, right: 22, bottom: 40, left: 58 }
const PW = W - M.left - M.right
const PH = H - M.top - M.bottom

const MW_H = 92
const MW_M = { top: 12, right: 22, bottom: 22, left: 58 }
const MW_PH = MW_H - MW_M.top - MW_M.bottom

const serverPoints = computed<Point[]>(() =>
  (props.w.series ?? []).map((p) => ({
    x: p.offsetMs,
    y: p.qps,
    tps: p.tps,
    mdl: p.mdlPending,
    running: p.threadsRunning,
    errors: null,
  })),
)

const clientPoints = computed<Point[]>(() =>
  (props.w.sysbenchIntervals ?? []).map((i) => ({
    x: (props.w.sysbenchStartOffsetMs ?? 0) + i.second * 1000,
    y: tab.value === 'p99' ? i.latencyP99Ms : i.qps,
    tps: i.tps,
    mdl: null,
    running: i.threads,
    errors: i.errorsPerSec,
  })),
)

const points = computed<Point[]>(() => (tab.value === 'server' ? serverPoints.value : clientPoints.value))

const ddlStart = computed(() => props.w.ddlStartOffsetMs ?? 0)
const ddlEnd = computed(() => props.w.ddlEndOffsetMs ?? 0)
const ddlWidthS = computed(() => (ddlEnd.value - ddlStart.value) / 1000)

const xMax = computed(() => {
  const lastServer = serverPoints.value.at(-1)?.x ?? 0
  const lastClient = clientPoints.value.at(-1)?.x ?? 0
  return Math.max(lastServer, lastClient, ddlEnd.value) * 1.02 || 1
})

const yMaxRaw = computed(() => {
  const dataMax = Math.max(0, ...points.value.map((p) => p.y ?? 0))
  // 恢复线必然低于基线，纵轴只额外纳入基线即可，阈值本身不写死。
  const refs = tab.value === 'server' ? [props.w.baselineQps ?? 0] : []
  return Math.max(dataMax, ...refs)
})

// 恢复判据（百分比阈值/连续采样点数）从后端下发的 recoveryCriterion 文本解析，
// 它是报告里的唯一事实源；解析不到时不画恢复线、不做前端恢复点推断（避免前端另造规则）。
const criterionThresholdPct = computed<number | null>(() => {
  const m = props.w.recoveryCriterion?.match(/基线\s*(\d+(?:\.\d+)?)\s*%/)
  if (!m) return null
  const v = Number(m[1])
  return Number.isFinite(v) ? v : null
})
const thresholdRatio = computed<number | null>(() => {
  const pct = criterionThresholdPct.value
  return pct == null ? null : pct / 100
})
const criterionConsecutive = computed<number | null>(() => {
  const m = props.w.recoveryCriterion?.match(/连续\s*(\d+)/)
  if (!m) return null
  const v = Number(m[1])
  return Number.isInteger(v) && v >= 1 ? v : null
})

const yTicks = computed(() => niceTicks(yMaxRaw.value * 1.06, 4))
const yTop = computed(() => yTicks.value[yTicks.value.length - 1] || 1)

const xTicks = computed(() => {
  const arr: number[] = []
  for (let s = 0; s * 1000 <= xMax.value; s += 10) arr.push(s)
  return arr
})

const xScale = computed(() => linearScale([0, xMax.value], [M.left, M.left + PW]))
const yScale = computed(() => linearScale([0, yTop.value], [M.top + PH, M.top]))
const mdlMax = computed(() => Math.max(1, props.w.peakMdlPending ?? 0, ...serverPoints.value.map((p) => p.mdl ?? 0)))
const mdlScale = computed(() => linearScale([0, mdlMax.value * 1.25], [MW_M.top + MW_PH, MW_M.top]))

const sx = (v: number) => xScale.value(v)
const sy = (v: number) => yScale.value(v)
const my = (v: number) => mdlScale.value(v)

const lineD = computed(() => linePath(points.value, (p) => sx(p.x), (p) => sy(p.y ?? 0), (p) => p.y !== null))

const baselineY = computed(() =>
  tab.value === 'server' && props.w.baselineQps != null ? sy(props.w.baselineQps) : null,
)
const recoveryY = computed(() =>
  tab.value === 'server' && props.w.baselineQps != null && thresholdRatio.value != null
    ? sy(props.w.baselineQps * thresholdRatio.value)
    : null,
)

const troughPoint = computed<Point | null>(() => {
  if (tab.value !== 'server') return null
  let best: Point | null = null
  for (const p of serverPoints.value) {
    if (p.y == null) continue
    if (!best || p.y < (best.y ?? Infinity)) best = p
  }
  return best
})

const recoveryPoint = computed<Point | null>(() => {
  // 仅做标注定位：阈值与连续点数全部来自 recoveryCriterion；缺字段时不推断。
  const ratio = thresholdRatio.value
  const need = criterionConsecutive.value
  if (tab.value !== 'server' || props.w.baselineQps == null || ratio == null || need == null) return null
  const threshold = props.w.baselineQps * ratio
  const after = serverPoints.value.filter((p) => p.x >= ddlEnd.value && p.y != null)
  for (let i = 0; i + need - 1 < after.length; i++) {
    const win = after.slice(i, i + need)
    if (win.every((p) => (p.y ?? 0) >= threshold)) return after[i]
  }
  return null
})

const peakMdlPoint = computed<Point | null>(() => {
  let best: Point | null = null
  for (const p of serverPoints.value) {
    if (p.mdl == null) continue
    if (!best || p.mdl > (best.mdl ?? -1)) best = p
  }
  return best
})

const mdlBandWidth = computed(() => Math.max(2, (PW / Math.max(1, serverPoints.value.length)) * 0.56))

/* ---------- 十字线 / 键盘 scrub ---------- */
const svgEl = ref<SVGSVGElement | null>(null)
const activeIndex = ref<number | null>(null)

const activePoint = computed<Point | null>(() =>
  activeIndex.value == null ? null : (points.value[activeIndex.value] ?? null),
)

/* 切换口径后采样点数不同（服务端秒级序列 / sysbench 区间），
   钳制已选 scrub 下标，避免 range 值越过新序列长度、tooltip 取空。 */
watch(tab, () => {
  if (activeIndex.value == null) return
  if (activeIndex.value >= points.value.length) {
    activeIndex.value = points.value.length ? points.value.length - 1 : null
  }
})

function onPointerMove(e: PointerEvent) {
  const svg = svgEl.value
  if (!svg || points.value.length === 0) return
  const rect = svg.getBoundingClientRect()
  const viewBoxX = ((e.clientX - rect.left) / rect.width) * W
  const domainX = xScale.value.invert(viewBoxX)
  let best = 0
  let dist = Infinity
  points.value.forEach((p, i) => {
    const d = Math.abs(p.x - domainX)
    if (d < dist) {
      dist = d
      best = i
    }
  })
  activeIndex.value = best
}

function clearActive() {
  activeIndex.value = null
}

/** 键盘聚焦 scrubber 时若尚未选点，落到谷底点（服务端视图）或第一个点。 */
function focusScrub() {
  if (activeIndex.value !== null) return
  if (tab.value === 'server' && troughPoint.value) {
    activeIndex.value = serverPoints.value.indexOf(troughPoint.value)
  } else {
    activeIndex.value = 0
  }
}

const scrubText = computed(() => {
  const p = activePoint.value
  if (!p) return '使用左右方向键逐点浏览'
  const sec = (p.x / 1000).toFixed(1)
  if (tab.value === 'p99') return `${sec} 秒，P99 ${fmt1(p.y)} ms`
  return `${sec} 秒，QPS ${fmt1(p.y)}`
})

const tooltipStyle = computed(() => {
  const p = activePoint.value
  if (!p || p.y == null) return {}
  return {
    left: `${(sx(p.x) / W) * 100}%`,
    top: `${(sy(p.y) / H) * 100}%`,
  }
})

/* 点靠近画布上沿时，tooltip 翻到点下方，避免被卡片/吸顶导航裁切 */
const tooltipBelow = computed(() => {
  const p = activePoint.value
  return !!p && p.y != null && sy(p.y) < 150
})

/* ---------- 描绘动画（进入视口一次） ---------- */
const rootEl = ref<HTMLElement | null>(null)
const drawn = ref(false)
let io: IntersectionObserver | null = null
const reduceMotion =
  typeof window !== 'undefined' && window.matchMedia('(prefers-reduced-motion: reduce)').matches

onMounted(() => {
  if (reduceMotion || typeof IntersectionObserver === 'undefined') {
    drawn.value = true
    return
  }
  io = new IntersectionObserver(
    (entries) => {
      if (entries.some((en) => en.isIntersecting)) {
        drawn.value = true
        io?.disconnect()
      }
    },
    { threshold: 0.25 },
  )
  if (rootEl.value) io.observe(rootEl.value)
})

onBeforeUnmount(() => io?.disconnect())

/* ---------- 文案 / 无障碍 ---------- */
const caliberNote = computed(() => {
  const w = props.w
  if (tab.value === 'server')
    return `服务端口径：SHOW GLOBAL STATUS 差分 QPS=Δ(Com_select+Com_insert+Com_update+Com_delete+Com_replace)，TPS=Δ(Com_commit+Com_rollback)，采样间隔 ${w.reportIntervalS ?? '—'} s；与 sysbench 客户端 QPS 统计口径不同，二者不可互换。`
  if (tab.value === 'client')
    return `客户端口径：sysbench ${w.sysbenchVersion ?? '版本未采集'} 每秒上报的语句数（${w.script ?? '脚本未记录'}，${w.threads ?? '—'} 线程）；通常高于服务端差分 QPS。`
  return `延迟口径：sysbench 每秒桶的 P99（ms）；整轮 P99 ${
    w.p99WholeRunMs == null ? '未采集' : `${fmt1(w.p99WholeRunMs)} ms`
  } 来自 sysbench 末段显式统计行（非直方图近似；P95 才是直方图近似）。`
})

const chartAriaLabel = computed(() => {
  const w = props.w
  return `QPS 影响曲线：基线 ${fmt2(w.baselineQps)}，谷底 ${fmt2(w.troughQps)}（下降 ${fmt1(w.dropPct)}%），DDL 窗口 ${fmt1(ddlWidthS.value)} 秒，${fmt1(w.recoverySeconds)} 秒恢复（恢复判据：${w.recoveryCriterion ?? '未记录'}）；MDL 排队峰值 ${fmtInt(w.peakMdlPending)}。`
})

const tableRows = computed(() => serverPoints.value)
</script>

<template>
  <div ref="rootEl" class="chart-card">
    <div class="chart-card__head">
      <div>
        <h3 class="chart-title">QPS 掉点与恢复曲线</h3>
        <p class="chart-subtitle">{{ caliberNote }}</p>
      </div>
      <div class="segmented" role="tablist" aria-label="选择图表口径">
        <button
          type="button"
          class="segmented__btn"
          role="tab"
          :aria-selected="tab === 'server'"
          @click="tab = 'server'"
        >
          服务端 QPS
        </button>
        <button
          type="button"
          class="segmented__btn"
          role="tab"
          :aria-selected="tab === 'client'"
          @click="tab = 'client'"
        >
          客户端 QPS
        </button>
        <button
          type="button"
          class="segmented__btn"
          role="tab"
          :aria-selected="tab === 'p99'"
          @click="tab = 'p99'"
        >
          P99 延迟
        </button>
      </div>
    </div>

    <div class="chart-wrap">
      <svg
        ref="svgEl"
        class="chart-svg"
        :viewBox="`0 0 ${W} ${H}`"
        role="img"
        :aria-label="chartAriaLabel"
        @pointermove="onPointerMove"
        @pointerleave="clearActive"
      >
        <!-- 网格与 y 刻度 -->
        <g>
          <line
            v-for="t in yTicks"
            :key="`g-${t}`"
            class="chart-grid"
            :x1="M.left"
            :x2="M.left + PW"
            :y1="sy(t)"
            :y2="sy(t)"
          />
          <text
            v-for="t in yTicks"
            :key="`yt-${t}`"
            class="chart-tick"
            :x="M.left - 9"
            :y="sy(t) + 4"
            text-anchor="end"
          >
            {{ fmtInt(t) }}
          </text>
          <text class="chart-axis-label" :x="M.left - 9" :y="M.top - 9" text-anchor="end">
            {{ tab === 'p99' ? 'ms' : 'QPS' }}
          </text>
        </g>

        <!-- x 轴与秒刻度（每 10 s） -->
        <line class="chart-axis" :x1="M.left" :x2="M.left + PW" :y1="M.top + PH" :y2="M.top + PH" />
        <g>
          <template v-for="sec in xTicks" :key="`x-${sec}`">
            <line
              class="chart-grid"
              :x1="sx(sec * 1000)"
              :x2="sx(sec * 1000)"
              :y1="M.top + PH"
              :y2="M.top + PH + 5"
            />
            <text
              class="chart-tick"
              :x="sx(sec * 1000)"
              :y="M.top + PH + 20"
              text-anchor="middle"
            >
              {{ sec }}s
            </text>
          </template>
        </g>

        <!-- DDL 窗口 -->
        <rect
          class="chart-ddl-band"
          :x="sx(ddlStart)"
          :y="M.top"
          :width="Math.max(0, sx(ddlEnd) - sx(ddlStart))"
          :height="PH"
        />
        <line class="chart-ddl-edge" :x1="sx(ddlStart)" :x2="sx(ddlStart)" :y1="M.top" :y2="M.top + PH" />
        <line class="chart-ddl-edge" :x1="sx(ddlEnd)" :x2="sx(ddlEnd)" :y1="M.top" :y2="M.top + PH" />
        <text class="chart-ddl-label" :x="sx(ddlStart) + 8" :y="M.top + 17">
          DDL 窗口 {{ fmt1(ddlWidthS) }} s
        </text>

        <!-- 基线 / 恢复阈值线（阈值来自 recoveryCriterion，仅服务端 QPS） -->
        <line
          v-if="baselineY !== null"
          class="chart-baseline"
          :x1="M.left"
          :x2="M.left + PW"
          :y1="baselineY"
          :y2="baselineY"
        />
        <line
          v-if="recoveryY !== null"
          class="chart-recovery-line"
          :x1="M.left"
          :x2="M.left + PW"
          :y1="recoveryY"
          :y2="recoveryY"
        />

        <!-- 主序列 -->
        <g :key="tab" class="chart-series-fade">
          <path
            :d="lineD"
            class="chart-line"
            :class="[tab === 'p99' ? 'chart-line--info' : '', 'chart-line--draw', { 'is-drawn': drawn }]"
            pathLength="1"
          />
        </g>

        <!-- 基线/恢复线数值放在图下图例（HTML 层），避免 SVG 文字压折线、
             也避免窄视口 viewBox 缩放后不可读 -->

        <!-- 谷底 / 恢复标注（仅服务端视图） -->
        <g v-if="troughPoint && troughPoint.y != null">
          <circle class="chart-marker-trough" :cx="sx(troughPoint.x)" :cy="sy(troughPoint.y)" r="4.5" />
          <text
            class="chart-anno chart-anno--accent"
            :x="Math.min(sx(troughPoint.x) + 10, M.left + PW - 150)"
            :y="sy(troughPoint.y) + 18"
          >
            谷底 {{ fmt2(w.troughQps) }} · −{{ fmt1(w.dropPct) }}%
          </text>
        </g>
        <g v-if="recoveryPoint && recoveryPoint.y != null">
          <circle
            class="chart-marker-recover"
            :cx="sx(recoveryPoint.x)"
            :cy="sy(recoveryPoint.y)"
            r="4.5"
          />
          <text
            class="chart-anno chart-anno--ok"
            :x="Math.min(sx(recoveryPoint.x) + 10, M.left + PW - 120)"
            :y="sy(recoveryPoint.y) - 10"
          >
            {{ fmt1(w.recoverySeconds) }} s 恢复
          </text>
        </g>

        <!-- 十字线与悬停点 -->
        <g v-if="activePoint && activePoint.y != null">
          <line
            class="chart-crosshair"
            :x1="sx(activePoint.x)"
            :x2="sx(activePoint.x)"
            :y1="M.top"
            :y2="M.top + PH"
          />
          <circle class="chart-hover-dot" :cx="sx(activePoint.x)" :cy="sy(activePoint.y)" r="4" />
        </g>

        <!-- 指针捕获层 -->
        <rect
          class="chart-overlay"
          :x="M.left"
          :y="M.top"
          :width="PW"
          :height="PH"
          @pointermove="onPointerMove"
        />
      </svg>

      <div
        v-if="activePoint && activePoint.y != null"
        class="chart-tooltip"
        :class="{ 'is-below': tooltipBelow }"
        :style="tooltipStyle"
        aria-hidden="true"
      >
        <div class="chart-tooltip__time">{{ fmt1(activePoint.x / 1000) }} s · 采样点</div>
        <template v-if="tab === 'server'">
          <div class="chart-tooltip__row">
            <dt>服务端 QPS</dt>
            <dd class="is-accent">{{ fmt1(activePoint.y) }}</dd>
          </div>
          <div class="chart-tooltip__row">
            <dt>TPS</dt>
            <dd>{{ fmt1(activePoint.tps) }}</dd>
          </div>
          <div class="chart-tooltip__row">
            <dt>MDL 排队</dt>
            <dd>{{ fmtInt(activePoint.mdl) }}</dd>
          </div>
          <div class="chart-tooltip__row">
            <dt>运行线程</dt>
            <dd>{{ fmtInt(activePoint.running) }}</dd>
          </div>
        </template>
        <template v-else-if="tab === 'client'">
          <div class="chart-tooltip__row">
            <dt>客户端 QPS</dt>
            <dd class="is-accent">{{ fmt1(activePoint.y) }}</dd>
          </div>
          <div class="chart-tooltip__row">
            <dt>TPS</dt>
            <dd>{{ fmt1(activePoint.tps) }}</dd>
          </div>
          <div class="chart-tooltip__row">
            <dt>线程</dt>
            <dd>{{ fmtInt(activePoint.running) }}</dd>
          </div>
          <div class="chart-tooltip__row">
            <dt>错误/s</dt>
            <dd>{{ fmt1(activePoint.errors) }}</dd>
          </div>
        </template>
        <template v-else>
          <div class="chart-tooltip__row">
            <dt>P99</dt>
            <dd class="is-accent">{{ fmt1(activePoint.y) }} ms</dd>
          </div>
          <div class="chart-tooltip__row">
            <dt>该秒 QPS</dt>
            <dd>{{ fmt1(w.sysbenchIntervals?.[activeIndex ?? 0]?.qps ?? null) }}</dd>
          </div>
        </template>
      </div>
    </div>

    <label class="visually-hidden" for="chart-scrub">图表采样点键盘浏览</label>
    <input
      id="chart-scrub"
      v-model.number="activeIndex"
      class="chart-scrub"
      type="range"
      min="0"
      :max="Math.max(0, points.length - 1)"
      step="1"
      :aria-valuetext="scrubText"
      @focus="focusScrub"
    />
    <div class="chart-scrub-meta" aria-hidden="true">
      <span>← 键盘方向键逐点浏览</span>
      <span>{{ scrubText }}</span>
    </div>

    <div class="chart-legend" aria-hidden="true">
      <span class="chart-legend__item"><span class="chart-legend__line"></span>{{ tab === 'p99' ? 'P99 延迟' : '测量序列' }}</span>
      <span v-if="tab === 'server'" class="chart-legend__item">
        <span class="chart-legend__line chart-legend__line--dash"></span>基线
        <span class="chart-legend__num num">{{ fmt1(w.baselineQps) }}</span>
        <span class="chart-legend__sep">/</span>{{ criterionThresholdPct == null ? '恢复线（阈值未声明）' : `${fmt1(criterionThresholdPct)}% 恢复线` }}
        <span class="chart-legend__num num">{{
          thresholdRatio == null || w.baselineQps == null ? '—' : fmt1(w.baselineQps * thresholdRatio)
        }}</span>
      </span>
      <span class="chart-legend__item"><span class="chart-legend__band"></span>DDL 窗口</span>
    </div>

    <!-- MDL 副轨：与主图共享 x 比例尺 -->
    <div class="mdl-block">
      <div class="mdl-block__title">
        <h4>MDL 排队（Threads_waiting_for_metadata_lock）</h4>
        <span>峰值 {{ fmtInt(w.peakMdlPending) }} · 锁等待峰值 {{ fmtInt(w.peakLockWaits) }}</span>
      </div>
      <svg class="chart-svg" :viewBox="`0 0 ${W} ${MW_H}`" role="img" :aria-label="`MDL 排队柱状图，全序列峰值 ${fmtInt(w.peakMdlPending)}；柱条与主图共享时间轴，DDL 窗口以衬底标出`">
        <line class="chart-axis" :x1="MW_M.left" :x2="MW_M.left + PW" :y1="MW_M.top + MW_PH" :y2="MW_M.top + MW_PH" />
        <!-- DDL 窗口衬底放在柱层之下，避免盖住孤峰 -->
        <rect
          :x="sx(ddlStart)"
          :y="MW_M.top"
          :width="Math.max(0, sx(ddlEnd) - sx(ddlStart))"
          :height="MW_PH"
          fill="var(--accent-soft)"
          opacity="0.28"
        />
        <rect
          v-for="(p, i) in serverPoints"
          :key="`mdl-${i}`"
          :x="sx(p.x) - mdlBandWidth / 2"
          :y="my(p.mdl ?? 0)"
          :width="mdlBandWidth"
          :height="Math.max(0, MW_M.top + MW_PH - my(p.mdl ?? 0))"
          :fill="(p.mdl ?? 0) > 0 ? 'var(--ochre)' : 'var(--rule)'"
          :opacity="(p.mdl ?? 0) > 0 ? 0.95 : 0.5"
        >
          <title>{{ fmt1(p.x / 1000) }}s：MDL 排队 {{ fmtInt(p.mdl) }}</title>
        </rect>
        <text
          v-if="peakMdlPoint && (peakMdlPoint.mdl ?? 0) > 0"
          class="chart-anno"
          :x="Math.min(sx(peakMdlPoint.x) + 8, MW_M.left + PW - 90)"
          :y="my(peakMdlPoint.mdl ?? 0) - 6"
          style="fill: var(--ochre)"
        >
          峰值 {{ fmtInt(peakMdlPoint.mdl) }}
        </text>
        <text class="chart-tick" :x="MW_M.left - 9" :y="MW_M.top + MW_PH + 4" text-anchor="end">0</text>
      </svg>
    </div>

    <!-- 屏幕阅读器数据表（服务端秒级采样） -->
    <details class="log-details">
      <summary>
        <svg class="chev" viewBox="0 0 16 16" fill="none" stroke="currentColor" stroke-width="1.5" aria-hidden="true">
          <path d="M6 4l4 4-4 4" stroke-linecap="round" stroke-linejoin="round" />
        </svg>
        查看 {{ tableRows.length }} 个秒级采样点（无障碍数据表）
      </summary>
      <div class="table-scroll" style="border: 0; border-radius: 0">
        <table class="data-table">
          <thead>
            <tr>
              <th scope="col">偏移 (s)</th>
              <th scope="col" class="is-num">QPS</th>
              <th scope="col" class="is-num">TPS</th>
              <th scope="col" class="is-num">MDL 排队</th>
              <th scope="col" class="is-num">运行线程</th>
              <th scope="col">完整</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="(p, i) in tableRows" :key="`a11y-${i}`">
              <td class="mono">{{ fmt2(p.x / 1000) }}</td>
              <td class="is-num">{{ p.y == null ? '未采集' : fmt2(p.y) }}</td>
              <td class="is-num">{{ p.tps == null ? '—' : fmt2(p.tps) }}</td>
              <td class="is-num">{{ fmtInt(p.mdl) }}</td>
              <td class="is-num">{{ fmtInt(p.running) }}</td>
              <td>{{ p.y == null ? '否' : '是' }}</td>
            </tr>
          </tbody>
        </table>
      </div>
    </details>
  </div>
</template>

<style scoped>
.chart-series-fade {
  animation: series-fade 240ms var(--ease-out);
}

@keyframes series-fade {
  from {
    opacity: 0.35;
  }
  to {
    opacity: 1;
  }
}

@media (prefers-reduced-motion: reduce) {
  .chart-series-fade {
    animation: none;
  }
}
</style>
