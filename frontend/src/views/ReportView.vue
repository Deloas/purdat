<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import type { RunViewResponse, DataSource } from '../types'
import { fetchRun } from '../api'
import {
  fmtInt,
  fmt1,
  fmt2,
  fmtMs,
  fmtBytes,
  fmtDateTime,
  fmtMeasuredAt,
  fmtRatioPct,
} from '../lib/format'

import SectionNav, { type NavItem } from '../components/SectionNav.vue'
import StageTrack from '../components/StageTrack.vue'
import ImpactChart from '../components/ImpactChart.vue'
import StatementCard from '../components/StatementCard.vue'
import RepeatSummary from '../components/RepeatSummary.vue'
import ComparabilityNote from '../components/ComparabilityNote.vue'
import StatusPill from '../components/StatusPill.vue'
import EvidenceBlock from '../components/EvidenceBlock.vue'
import CopyButton from '../components/CopyButton.vue'
import RunProgress from '../components/RunProgress.vue'
import BrandMark from '../components/BrandMark.vue'
import Icon from '../components/Icon.vue'

const props = defineProps<{ runCode: string }>()
const route = useRoute()

const data = ref<RunViewResponse | null>(null)
const source = ref<DataSource>('api')
const loading = ref(true)
const error = ref<string | null>(null)
/** 后台轮询失败时保留旧数据并在运行面板内提示；首屏失败才进整页错误态。 */
const pollError = ref<string | null>(null)

const TERMINAL_STATUSES = new Set(['SUCCEEDED', 'FAILED', 'TIMEOUT'])
/** 运行态轮询间隔（ms）；RunProgress 的「按 N 秒轮询」文案由同一常量下发，避免写死。 */
const POLL_INTERVAL_MS = 1000
let pollTimer: number | undefined
let pollInFlight = false

const report = computed(() => data.value?.report ?? null)
const w = computed(() => report.value?.workloadImpact ?? null)
const batch = computed(() => report.value?.batch ?? null)
const precheck = computed(() => report.value?.longTransactionPrecheck ?? null)
const env = computed(() => report.value?.environment ?? null)
const clone = computed(() => report.value?.clone ?? null)
const changeSet = computed(() => report.value?.changeSet ?? null)
const statements = computed(() => report.value?.statements ?? [])
const stageItems = computed(() => report.value?.stageTrack ?? data.value?.stageTrack ?? [])
const repeatMeasurement = computed(() => report.value?.repeatMeasurement ?? null)

/**
 * 小节编号是派生值，只用于节标题左侧页边的无框 mono 编号（VS-12 起不进导航）：
 * 存在重复测量节时插入 03，后续节顺延；旧快照（无 repeatMeasurement）保持历史编号，
 * 避免锚点与文案错位。
 */
type NumberedSection = NavItem & { index: string }

const sections = computed<NumberedSection[]>(() => {
  const items: NumberedSection[] = [
    { id: 'sec-conclusion', index: '01', label: '批次结论' },
    { id: 'sec-track', index: '02', label: '阶段轨道' },
  ]
  if (repeatMeasurement.value) items.push({ id: 'sec-repeat', index: '03', label: '重复测量' })
  const offset = repeatMeasurement.value ? 1 : 0
  items.push(
    { id: 'sec-impact', index: String(3 + offset).padStart(2, '0'), label: 'QPS 影响' },
    { id: 'sec-statements', index: String(4 + offset).padStart(2, '0'), label: '语句与证据' },
    { id: 'sec-environment', index: String(5 + offset).padStart(2, '0'), label: '环境指纹' },
  )
  return items
})

/** 导航只保留标签文字 + 当前节指示线，编号不进导航（用户明确要求去步骤条/徽章感）。 */
const navItems = computed<NavItem[]>(() =>
  sections.value.map(({ id, label }) => ({ id, label })),
)

/** 节标题 eyebrow/页边编号统一从 sections 派生，禁止模板写死 03/04/05。 */
function sectionIndex(id: string): string {
  return sections.value.find((s) => s.id === id)?.index ?? ''
}

/**
 * 「两个时间口径」提示仅在 QPS_IMPACT 负载报告中出现，数字全部绑定真实报告字段；
 * 无负载的普通 DDL 运行不渲染。禁止在此注释或模板中写入任何历史 run 的特征数值：
 * 历史值只允许存在于 e2e-evidence/ 冻结证据与 fixtures 响应快照中。
 */
const timeScope = computed(() => {
  const wi = w.value
  if (!wi) return null
  const exec = stageItems.value.find((s) => s.code === 'EXECUTE')
  const waited = statements.value[0]?.execution?.elapsedClientMs ?? wi.ddlWaitedClientMs ?? null
  if (exec?.durationMs == null && waited == null) return null
  return {
    execS: exec?.durationMs != null ? exec.durationMs / 1000 : null,
    loadS: wi.durationS ?? null,
    warmupS: wi.warmupS ?? null,
    waitedMs: waited,
  }
})

const heroTitle = computed(() => {
  const first = statements.value[0]
  const name = first?.object?.name
  const table = name ? `「${name}」表` : '目标对象'
  const sql = first?.rawSql ?? ''
  if (/FORCE/i.test(sql)) return `${table} FORCE 重建`
  if (/ADD\s+(FULLTEXT\s+)?(INDEX|KEY)|CREATE\s+(FULLTEXT\s+)?(INDEX|KEY)/i.test(sql)) return `${table}新增索引`
  if (/DROP\s+(INDEX|KEY)/i.test(sql)) return `${table}删除索引`
  if (/TRUNCATE/i.test(sql)) return `${table}清空`
  if (/DROP\s+TABLE/i.test(sql)) return `${table}删除`
  if (/RENAME/i.test(sql)) return `${table}重命名`
  if (first) return `${table}结构变更`
  return props.runCode
})

const conclusionLevelText = computed(() => {
  switch (report.value?.conclusionLevel) {
    case 'MEASURED':
      return '实测结论'
    case 'STATIC':
      return '静态推断'
    case 'UNAVAILABLE':
      return '证据不足'
    default:
      return report.value?.conclusionLevel ?? '未评级'
  }
})

/**
 * 结论级别胶囊：MEASURED=赭橙实线；STATIC=蓝灰实线（确定的方法学标注，
 * 不是「未知」）；UNAVAILABLE/缺失才是 unknown 虚线。
 */
const conclusionPill = computed<{ tone: 'accent' | 'info' | 'unknown'; dashed: boolean }>(() => {
  if (report.value?.conclusionLevel === 'MEASURED') return { tone: 'accent', dashed: false }
  if (report.value?.conclusionLevel === 'STATIC') return { tone: 'info', dashed: false }
  return { tone: 'unknown', dashed: true }
})

/** 漂移比对 callout：漂移=warn；一致=ok quiet；未比对/缺失=unknown。 */
const driftCalloutClass = computed(() => {
  const d = report.value?.drift
  if (!d || d.detected == null) return 'callout--unknown'
  return d.detected ? 'callout--warn' : 'callout--ok callout--quiet'
})

function isTerminal(status: string | null | undefined): boolean {
  return !!status && TERMINAL_STATUSES.has(status)
}

/** 终态但没有报告体（如编排 FAILED）：展示致命错误卡，而不是永久转圈。 */
const terminalWithoutReport = computed(() => !!data.value && !data.value.report && isTerminal(data.value.status))

/** 报告主体分支也可能承载 FAILED（批次失败但报告已生成），状态胶囊必须按真实状态着色。 */
function pillFor(status: string | null | undefined): { tone: 'solid-ok' | 'solid-fail' | 'accent' | 'unknown'; icon: string } {
  switch (status) {
    case 'SUCCEEDED':
      return { tone: 'solid-ok', icon: 'check' }
    case 'FAILED':
    case 'TIMEOUT':
      return { tone: 'solid-fail', icon: 'warning' }
    case 'QUEUED':
      return { tone: 'unknown', icon: 'info' }
    default:
      return { tone: 'accent', icon: 'pulse' }
  }
}

const heroPill = computed(() => pillFor(data.value?.status ?? report.value?.status))

function logMeta(text: string | null | undefined): string {
  if (!text) return '空'
  const lines = text.split('\n').length
  return `${lines} 行 · ${text.length} 字符`
}

async function load(opts: { silent?: boolean } = {}): Promise<RunViewResponse | null> {
  const silent = opts.silent ?? false
  if (!silent) {
    loading.value = true
    error.value = null
  }
  try {
    const force = route.query.fixture === '1'
    const res = await fetchRun(props.runCode, force)
    data.value = res.data
    source.value = res.source
    pollError.value = null
    return res.data
  } catch (e) {
    const message = e instanceof Error ? e.message : String(e)
    // 已有数据时的后台轮询失败不抢屏，只在运行面板内留痕并继续重试。
    if (silent && data.value) pollError.value = message
    else error.value = message
    return data.value
  } finally {
    if (!silent) loading.value = false
  }
}

function stopPolling() {
  if (pollTimer !== undefined) {
    window.clearInterval(pollTimer)
    pollTimer = undefined
  }
}

async function pollTick() {
  if (pollInFlight) return
  pollInFlight = true
  try {
    await load({ silent: true })
  } finally {
    pollInFlight = false
  }
  // fixture 快照与终态 run 都不再轮询。
  if (source.value === 'fixture' || isTerminal(data.value?.status)) stopPolling()
}

async function start() {
  stopPolling()
  data.value = null
  error.value = null
  pollError.value = null
  loading.value = true
  // 用 load 的返回值启动轮询，避免 data.value = null 后的控制流窄化跨 await 保留。
  const current = await load()
  if (source.value === 'api' && current && !isTerminal(current.status)) {
    pollTimer = window.setInterval(() => void pollTick(), POLL_INTERVAL_MS)
  }
}

function manualRefresh() {
  void pollTick()
}

function downloadMarkdown() {
  const md = report.value?.markdown ?? ''
  const blob = new Blob([md], { type: 'text/markdown;charset=utf-8' })
  const url = URL.createObjectURL(blob)
  const a = document.createElement('a')
  a.href = url
  a.download = `${props.runCode}-report.md`
  document.body.appendChild(a)
  a.click()
  a.remove()
  URL.revokeObjectURL(url)
}

watch(() => props.runCode, () => void start(), { immediate: true })

onBeforeUnmount(stopPolling)
</script>

<template>
  <!-- 加载态 -->
  <main id="main" tabindex="-1" v-if="loading" class="main state-page" aria-busy="true" aria-live="polite">
    <div class="state-card">
      <p class="state-card__code">LOADING RUN</p>
      <h1>正在读取预演报告…</h1>
      <p>GET /api/runs/{{ runCode }}，并装配阶段轨道、性能曲线与证据链。</p>
      <div class="loading-rule" aria-hidden="true"><div class="loading-rule__bar"></div></div>
    </div>
  </main>

  <!-- 错误态 -->
  <main id="main" tabindex="-1" v-else-if="error || !data" class="main state-page">
    <div class="state-card">
      <p class="state-card__code">FETCH FAILED</p>
      <h1>报告加载失败</h1>
      <p>{{ error ?? '未知错误' }}</p>
      <p class="small muted">
        请确认后端 rehearsal 应用运行在 <code class="mono">http://localhost:18080</code>；API
        契约未变，仍为 <code class="mono">GET /api/runs/{runCode}</code>。
      </p>
      <div class="btn-row">
        <button type="button" class="btn btn--primary" @click="start">
          <Icon name="pulse" :size="14" />重试
        </button>
        <RouterLink class="btn" to="/runs/RH-20261217-0020?fixture=1">查看真实快照 RH-20261217-0020</RouterLink>
      </div>
    </div>
  </main>

  <!-- 非终态：排队/预检/克隆/执行/汇总 —— 真实轮询 + 诚实秒表（无伪造百分比） -->
  <RunProgress
    v-else-if="data && !report && !terminalWithoutReport"
    :data="data"
    :poll-error="pollError"
    :poll-interval-ms="POLL_INTERVAL_MS"
    @refresh="manualRefresh"
  />

  <!-- 终态但无报告体：编排级失败（如容器/克隆异常），展示错误码与下一步 -->
  <main id="main" tabindex="-1" v-else-if="!report" class="main state-page">
    <div class="state-card">
      <p class="state-card__code">{{ data?.status ?? 'FAILED' }}</p>
      <h1>预演未生成报告</h1>
      <p v-if="data?.currentStage" class="muted">最后阶段：{{ data.currentStage }}</p>
      <p v-if="data?.errorCode" class="break-anywhere">
        <code class="mono">[{{ data.errorCode }}]</code> {{ data.errorMessage ?? '' }}
      </p>
      <p v-else>{{ data?.errorMessage ?? '后端返回终态但报告体为空。' }}</p>
      <p class="small muted">
        可返回新建页修正 SQL / 确认 slice-src:13306 与 Docker 后重新提交；临时容器由后端在 finally 中清理。
      </p>
      <div class="btn-row">
        <RouterLink class="btn btn--primary" to="/">
          <Icon name="plus" :size="14" />返回新建预演
        </RouterLink>
        <button type="button" class="btn" @click="start">
          <Icon name="refresh" :size="14" />重新加载
        </button>
      </div>
    </div>
  </main>

  <!-- 报告主体 -->
  <template v-else>
    <!-- 离线快照条带 -->
    <div v-if="source === 'fixture'" class="fixture-banner" role="note">
      <div class="shell fixture-banner__inner">
        <strong>离线快照模式</strong>
        <span>
          当前页面使用 e2e 真实响应副本 <code translate="no">public/fixtures/RH-20261217-0020-view.json</code
          >（run-j-view.json），不是实时 API 数据；启动后端后访问 <code translate="no">/runs/{{ runCode }}</code> 即恢复实时视图。
        </span>
      </div>
    </div>

    <!-- 报告头 -->
    <section class="report-hero">
      <div class="shell hero-grid">
        <div>
          <p class="hero-kicker">
            <span class="hero-kicker__run" translate="no">PURDAT REPORT · {{ report.runCode ?? runCode }}</span>
            <StatusPill :tone="heroPill.tone" :icon="heroPill.icon">{{ data.status }}</StatusPill>
          </p>
          <h1 class="hero-title">{{ heroTitle }}</h1>
          <p class="hero-conclusion">
            {{ w?.conclusion ?? '本 run 未包含 QPS_IMPACT 负载结论；以下展示批次、阶段与语句级证据。' }}
          </p>
        </div>

        <aside class="hero-aside" aria-label="报告元信息与判决状态">
          <dl>
            <div class="hero-meta-line">
              <dt>测量时刻</dt>
              <dd class="num">
                <template v-if="report.measurementContext?.measuredAt">
                  {{ fmtMeasuredAt(report.measurementContext.measuredAt, report.measurementContext.zoneId) }}
                </template>
                <template v-else>{{ fmtDateTime(report.createdAt) }}（旧版未记录时区）</template>
              </dd>
            </div>
            <div class="hero-meta-line">
              <dt>目标实例</dt>
              <dd class="mono break-anywhere">{{ changeSet?.targetRef ?? '—' }}</dd>
            </div>
            <div class="hero-meta-line">
              <dt>变更来源</dt>
              <dd>{{ changeSet?.sourceType ?? '—' }}<span v-if="changeSet?.statementCount != null"> · {{ changeSet.statementCount }} 条</span></dd>
            </div>
            <div class="hero-meta-line">
              <dt>基线 Schema</dt>
              <dd class="mono break-anywhere hero-meta-hash">{{ changeSet?.baselineSchemaHash ?? '未提供' }}</dd>
            </div>
          </dl>
          <div class="status-stack">
            <div class="status-row">
              <span class="status-row__label">编排状态</span>
              <StatusPill :tone="pillFor(report.status ?? data.status).tone" :icon="pillFor(report.status ?? data.status).icon">
                {{ report.status ?? data.status }}
              </StatusPill>
            </div>
            <div class="status-row">
              <span class="status-row__label">结论级别</span>
              <StatusPill :tone="conclusionPill.tone" :dashed="conclusionPill.dashed">
                {{ conclusionLevelText }}
              </StatusPill>
            </div>
            <div class="status-row">
              <span class="status-row__label">判决状态</span>
              <StatusPill :tone="report.verdictStatus === 'AVAILABLE' ? 'ok' : 'unknown'" :dashed="report.verdictStatus !== 'AVAILABLE'">
                {{ report.verdictStatus ?? '—' }}
              </StatusPill>
            </div>
          </div>
        </aside>
      </div>
    </section>

    <!-- VS-9 测量时刻与可比性：新报告与历史单次 run 都必须呈现 -->
    <ComparabilityNote :report="report" />

    <!-- 英雄指标行 -->
    <div class="shell" v-if="w">
      <div class="metric-row" v-reveal>
        <div class="metric metric--drop">
          <p class="metric__label">QPS 跌幅 · 服务端差分</p>
          <p class="metric__value">
            {{ fmt1(w.dropPct) }}<span class="metric__unit metric__unit--tight">%</span>
          </p>
          <p class="metric__sub">基线 {{ fmt2(w.baselineQps) }} → 谷底 {{ fmt2(w.troughQps) }} QPS</p>
        </div>
        <div class="metric metric--recovery">
          <p class="metric__label">恢复用时</p>
          <p class="metric__value">
            {{ fmt1(w.recoverySeconds) }}<span class="metric__unit">s</span>
          </p>
          <p class="metric__sub">{{ w.recoveryCriterion ?? '恢复判据未记录' }}</p>
        </div>
        <div class="metric metric--support">
          <p class="metric__label">QPS 谷底</p>
          <p class="metric__value">{{ fmt2(w.troughQps) }}</p>
          <p class="metric__sub">
            约为基线的 {{ w.baselineQps && w.baselineQps > 0 && w.troughQps != null ? fmt1((w.troughQps / w.baselineQps) * 100) : '—' }}%
          </p>
        </div>
        <div class="metric metric--support">
          <p class="metric__label">DDL 客户端等待</p>
          <p class="metric__value">{{ fmtMs(w.ddlWaitedClientMs) }}</p>
          <p class="metric__sub">
            锁等待上限 {{ w.ddlLockWaitTimeoutCapS == null ? '—' : `${w.ddlLockWaitTimeoutCapS} s` }} ·
            {{ w.lockAcquired === false ? '未获得 MDL' : w.lockAcquired ? '锁已获得' : '锁获取状态未记录' }}
          </p>
        </div>
      </div>
    </div>

    <SectionNav :items="navItems" />

    <main id="main" tabindex="-1" class="main">
      <div class="shell">
        <!-- 01 批次结论 -->
        <section id="sec-conclusion" class="section" aria-labelledby="h-conclusion">
          <div class="section-head" v-reveal>
            <div>
              <p class="eyebrow">
                <span class="section-num" aria-hidden="true">{{ sectionIndex('sec-conclusion') }}</span><span
                  class="eyebrow__sep"
                  aria-hidden="true"
                >/</span>Batch & Precheck
              </p>
              <h2 id="h-conclusion">批次结论与执行前预检</h2>
            </div>
            <p class="section-aside">stopOnFailure={{ batch?.stopOnFailure === false ? 'false' : 'true' }}；任一条失败即停止后续语句。</p>
          </div>

          <dl class="dgrid dgrid--4 dgrid--quiet" v-reveal>
            <div class="ditem">
              <dt>语句总数</dt>
              <dd class="dstat num">{{ fmtInt(batch?.total) }}</dd>
            </div>
            <div class="ditem">
              <dt>已生效</dt>
              <dd class="dstat dstat--ok num">{{ fmtInt(batch?.applied) }}</dd>
            </div>
            <div class="ditem">
              <dt>失败序号</dt>
              <dd class="dstat num">{{ batch?.failedSeq == null ? '—' : `#${batch.failedSeq}` }}</dd>
            </div>
            <div class="ditem">
              <dt>跳过 / 半应用</dt>
              <dd class="dstat num">
                {{ fmtInt(batch?.skipped) }}
                <span class="dstat__unit">/ {{ batch?.halfApplied ? '是' : '否' }}</span>
              </dd>
            </div>
          </dl>

          <div class="block-grid" style="margin-top: 24px">
            <div v-if="batch?.warning" class="callout callout--warn">
              <Icon name="warning" />
              <div>
                <p class="callout__title">批次警告</p>
                <p>{{ batch.warning }}</p>
              </div>
            </div>
            <div v-if="batch?.halfApplied" class="callout callout--fail">
              <Icon name="warning" />
              <div>
                <p class="callout__title">存在半应用批次</p>
                <p>批次记录标记 halfApplied=true：可能已有部分语句生效，禁止把整批描述为“完全未执行”。</p>
              </div>
            </div>

            <div v-if="precheck" class="callout" :class="precheck.hit ? 'callout--warn' : 'callout--ok callout--quiet'">
              <Icon :name="precheck.hit ? 'warning' : 'check'" />
              <div>
                <p class="callout__title">
                  长事务预检：{{ precheck.status }}
                  <span class="small muted" style="font-weight: 400">（阈值 ≥ {{ precheck.thresholdSeconds }} s）</span>
                </p>
                <p>{{ precheck.warning }}</p>
                <p v-if="precheck.ddlBlocked">预检命中且 block-ddl=true：本次 DDL 未被直接执行。</p>
              </div>
            </div>

            <div v-if="report.drift" class="callout" :class="driftCalloutClass">
              <Icon :name="report.drift.detected ? 'warning' : 'info'" />
              <div>
                <p class="callout__title">Schema 漂移检测：{{ report.drift.detected ? '检测到漂移' : '未检测' }}</p>
                <p>{{ report.drift.note }}</p>
              </div>
            </div>
          </div>
        </section>

        <!-- 02 阶段轨道 -->
        <section id="sec-track" class="section" aria-labelledby="h-track">
          <div class="section-head" v-reveal>
            <div>
              <p class="eyebrow">
                <span class="section-num" aria-hidden="true">{{ sectionIndex('sec-track') }}</span><span
                  class="eyebrow__sep"
                  aria-hidden="true"
                >/</span>Stage Track
              </p>
              <h2 id="h-track">{{ stageItems.length ? `${stageItems.length} 阶段耗时轨道` : '阶段耗时轨道' }}</h2>
            </div>
            <p class="section-aside">阶段耗时来自编排器 stageTrack；条长按各段相对最大值编码，顶部堆叠条按总耗时占比。</p>
          </div>

          <StageTrack :items="stageItems" :load-seconds="timeScope?.loadS ?? null">
            <div v-if="timeScope" class="callout callout--note" style="margin-top: 26px">
              <Icon name="info" />
              <div>
                <p class="callout__title">两个时间口径不要混读</p>
                <p>
                  <template v-if="timeScope.execS !== null">
                    <code class="mono">EXECUTE {{ fmt2(timeScope.execS) }} s</code>
                    覆盖整个执行窗口<template v-if="timeScope.loadS !== null">（含
                    {{ timeScope.loadS }} s sysbench 负载<template v-if="timeScope.warmupS !== null">：
                    {{ timeScope.warmupS }} s 预热 + DDL 窗口 + 恢复观察</template>）</template>；
                  </template>
                  <template v-if="timeScope.waitedMs !== null">
                    语句 #1 的
                    <code class="mono">elapsedClientMs = {{ fmtInt(timeScope.waitedMs) }} ms</code>
                    是客户端等待 DDL 返回的墙钟时间，包含锁/MDL 排队与 DDL 执行本身<template v-if="w?.peakMdlPending != null">；本次 MDL 排队峰值为 {{ fmtInt(w.peakMdlPending) }}（见「QPS 影响」节），峰值为 0 时该等待来自 DDL 执行而非锁排队，不得写成「主要为 MDL 排队」</template>。二者是包含关系，不是同一条语句的两个耗时。
                  </template>
                </p>
              </div>
            </div>
          </StageTrack>
        </section>

        <!-- 重复测量（仅 repeatMeasurement 存在时出现；编号由 sections 派生） -->
        <section v-if="repeatMeasurement" id="sec-repeat" class="section" aria-labelledby="h-repeat">
          <div class="section-head" v-reveal>
            <div>
              <p class="eyebrow">
                <span class="section-num" aria-hidden="true">{{ sectionIndex('sec-repeat') }}</span><span
                  class="eyebrow__sep"
                  aria-hidden="true"
                >/</span>Repeated Runs
              </p>
              <h2 id="h-repeat">重复测量：各轮原始观测与汇总统计</h2>
            </div>
            <p class="section-aside">每轮使用全新一次性克隆串行测量；汇总值是计算结果，不是任何一次实测。</p>
          </div>
          <RepeatSummary :rm="repeatMeasurement" />
        </section>

        <!-- QPS 影响 -->
        <section id="sec-impact" class="section" aria-labelledby="h-impact">
          <div class="section-head" v-reveal>
            <div>
              <p class="eyebrow">
                <span class="section-num" aria-hidden="true">{{ sectionIndex('sec-impact') }}</span><span
                  class="eyebrow__sep"
                  aria-hidden="true"
                >/</span>Workload Impact
              </p>
              <h2 id="h-impact">QPS 掉点、恢复曲线与 MDL 排队峰值</h2>
            </div>
            <p class="section-aside">
              负载源 {{ w?.source ?? 'NONE' }}<template v-if="w?.sysbenchVersion"> · sysbench {{ w.sysbenchVersion }}</template>
            </p>
          </div>

          <template v-if="w">
            <dl class="dgrid dgrid--quiet" v-reveal style="margin-bottom: 28px">
              <div class="ditem">
                <dt>负载镜像 / 脚本</dt>
                <dd class="break-anywhere">{{ w.sourceImage }}<br /><span class="dcell-code">{{ w.script }}</span></dd>
              </div>
              <div class="ditem">
                <dt>线程 / 时长 / 预热</dt>
                <dd class="num t-note" style="color: var(--ink-1); font-size: 13.5px">{{ w.threads }} 线程 · {{ w.durationS }} s · 预热 {{ w.warmupS }} s · 间隔 {{ w.reportIntervalS }} s</dd>
              </div>
              <div class="ditem">
                <dt>目标表 / 规模</dt>
                <dd class="dcell-code break-anywhere">{{ w.targetSchema }}.{{ w.targetTable }} · {{ fmtInt(w.tableSize) }} 行 · seed {{ w.seed }}</dd>
              </div>
              <div class="ditem">
                <dt>DDL 偏移（相对负载起点）</dt>
                <dd class="num">start {{ fmtMs(w.ddlStartOffsetMs) }} / end {{ fmtMs(w.ddlEndOffsetMs) }}</dd>
              </div>
              <div class="ditem">
                <dt>锁获取</dt>
                <dd>
                  <StatusPill :tone="w.lockAcquired === false ? 'fail' : w.lockAcquired ? 'ok' : 'unknown'">
                    {{ w.lockAcquired === false ? '未获得 MDL' : w.lockAcquired ? '已获得 MDL' : '锁获取状态未记录' }}
                  </StatusPill>
                  <span class="small muted" style="margin-left: 8px">
                    <template v-if="w.ddlLockWaitTimeoutCapS != null">上限 {{ w.ddlLockWaitTimeoutCapS }} s</template>
                    <template v-else>上限未记录</template>
                  </span>
                </dd>
              </div>
              <div class="ditem">
                <dt>恢复判据</dt>
                <dd class="small t-note">{{ w.recoveryCriterion }}</dd>
              </div>
            </dl>

            <ImpactChart :w="w" />

            <div class="peak-row" v-reveal>
              <div class="peak-item">
                <p class="peak-item__value num">{{ fmtInt(w.peakConnections) }}</p>
                <p class="peak-item__label">峰值连接</p>
              </div>
              <div class="peak-item">
                <p class="peak-item__value num">{{ fmtInt(w.peakThreadsRunning) }}</p>
                <p class="peak-item__label">运行线程峰值</p>
              </div>
              <div class="peak-item">
                <p class="peak-item__value peak-item__value--ochre num">{{ fmtInt(w.peakMdlPending) }}</p>
                <p class="peak-item__label">MDL 排队峰值</p>
              </div>
              <div class="peak-item">
                <p class="peak-item__value num">{{ fmtInt(w.peakLockWaits) }}</p>
                <p class="peak-item__label">锁等待峰值</p>
              </div>
            </div>

            <ul v-if="w.caveats?.length" class="caveat-list" v-reveal aria-label="测量口径与注意事项">
              <li v-for="(c, i) in w.caveats" :key="i">{{ c }}</li>
            </ul>

            <!-- VS-5 / REVIEW 遗留 #1：三个深色原始日志块默认收进 <details>，
                 展开后深色 <pre> 仍受 420px 最大高内滚约束（design-system §10.7）。 -->
            <div class="log-stack" style="margin-top: 24px">
              <details v-if="w.runCommand" class="log-collapse">
                <summary>
                  <span class="log-collapse__name">
                    <Icon name="flask" :size="14" />
                    sysbench 运行命令 · runCommand
                  </span>
                  <span class="log-collapse__meta num">{{ logMeta(w.runCommand) }}</span>
                </summary>
                <EvidenceBlock title="sysbench 运行命令 · runCommand" :text="w.runCommand" icon="flask" />
              </details>

              <details v-if="w.sysbenchRawLog" class="log-collapse">
                <summary>
                  <span class="log-collapse__name">
                    <Icon name="doc" :size="14" />
                    sysbench 原始输出 · sysbenchRawLog
                  </span>
                  <span class="log-collapse__meta num">{{ logMeta(w.sysbenchRawLog) }}</span>
                </summary>
                <EvidenceBlock title="sysbench 原始输出 · sysbenchRawLog" :text="w.sysbenchRawLog" icon="doc" />
              </details>

              <details v-if="w.prepareLog" class="log-collapse">
                <summary>
                  <span class="log-collapse__name">
                    <Icon name="doc" :size="14" />
                    prepare 阶段说明 · prepareLog
                  </span>
                  <span class="log-collapse__meta num">{{ logMeta(w.prepareLog) }}</span>
                </summary>
                <EvidenceBlock title="prepare 阶段说明 · prepareLog" :text="w.prepareLog" icon="doc" />
              </details>
            </div>
          </template>

          <div v-else class="empty-state" v-reveal>
            本 run 未启用 QPS_IMPACT 工作负载（workloadImpact 为空，load.source={{ report.load?.source ?? 'NONE' }}）。
            <span class="empty-state__code">WORKLOAD_IMPACT_ABSENT</span>
          </div>
        </section>

        <!-- 04 语句与证据链 -->
        <section id="sec-statements" class="section" aria-labelledby="h-statements">
          <div class="section-head" v-reveal>
            <div>
              <p class="eyebrow">
                <span class="section-num" aria-hidden="true">{{ sectionIndex('sec-statements') }}</span><span
                  class="eyebrow__sep"
                  aria-hidden="true"
                >/</span>Statement Verdict
              </p>
              <h2 id="h-statements">语句级判决与证据链</h2>
            </div>
            <p class="section-aside">每条语句独立呈现：执行事实、重建/算法双判决、探针阶梯、binlog 与可逆性；不可判定项显示原因码而非确定结论。</p>
          </div>

          <StatementCard
            v-for="stmt in statements"
            :key="stmt.seq"
            :stmt="stmt"
            :sql-mode="changeSet?.sqlMode"
          />

          <div v-if="!statements.length" class="empty-state">
            报告中没有语句记录。
            <span class="empty-state__code">STATEMENTS_EMPTY</span>
          </div>
        </section>
      </div>
    </main>

    <!-- 05 环境 / 指纹 / 产物：L3 附录通栏，视觉明显退后，不与 L1/L2 同重量 -->
    <section id="sec-environment" class="appendix" aria-labelledby="h-environment">
      <div class="shell">
        <div class="section-head" v-reveal>
          <div>
            <p class="eyebrow">附录 / Environment & Integrity</p>
            <h2 id="h-environment">环境指纹、克隆校验与报告产物</h2>
          </div>
          <p class="section-aside">性能数字必须与六要素环境指纹同屏（AGENTS 规则 2）；缺字段时显式列出，不得声称“实测完整”。</p>
        </div>

          <dl class="dgrid dgrid--4 dgrid--quiet" v-reveal>
            <div class="ditem">
              <dt>MySQL 版本</dt>
              <dd class="break-anywhere">{{ env?.mysqlVersion ?? '—' }}<span class="t-foot" v-if="env?.versionComment"> · {{ env.versionComment }}</span></dd>
            </div>
            <div class="ditem">
              <dt>innodb_buffer_pool_size</dt>
              <dd class="num">{{ fmtBytes(env?.bufferPoolBytes) }}</dd>
            </div>
            <div class="ditem">
              <dt>innodb_flush_method</dt>
              <dd class="mono">{{ env?.flushMethod ?? '—' }}</dd>
            </div>
            <div class="ditem">
              <dt>innodb_io_capacity</dt>
              <dd class="num">{{ fmtInt(env?.ioCapacity) }}</dd>
            </div>
            <div class="ditem" style="grid-column: span 2">
              <dt>磁盘类型 / 取证</dt>
              <dd class="break-anywhere">{{ env?.disk ?? '—' }}</dd>
            </div>
            <div class="ditem">
              <dt>change_buffering</dt>
              <dd class="mono">{{ env?.changeBuffering ?? '—' }}</dd>
            </div>
            <div class="ditem">
              <dt>克隆方式</dt>
              <dd>{{ env?.cloneMethod ?? clone?.actualMethod ?? '—' }}</dd>
            </div>
          </dl>

          <div v-if="env?.missingFields?.length" class="callout callout--warn" style="margin-top: 18px" v-reveal>
            <Icon name="warning" />
            <div>
              <p class="callout__title">环境指纹缺字段（{{ env.missingFields.length }}）</p>
              <p class="mono" style="font-size: 12px">{{ env.missingFields.join('、') }}</p>
            </div>
          </div>
          <div v-else-if="w?.fingerprint?.complete" class="callout callout--ok callout--quiet" style="margin-top: 18px" v-reveal>
            <Icon name="check" />
            <div>
              <p class="callout__title">六要素指纹完整（负载并发度 {{ w.fingerprint.concurrency ?? w.threads ?? '—' }}）</p>
              <p>
                版本、buffer pool、flush method、io capacity、磁盘来自实例环境；并发度来自「QPS 影响」节的 QPS_IMPACT 负载指纹
                （threads={{ w.fingerprint.concurrency ?? w.threads ?? '—' }}）。
              </p>
            </div>
          </div>
          <div v-else-if="env" class="callout callout--unknown callout--quiet" style="margin-top: 18px" v-reveal>
            <Icon name="info" />
            <div>
              <p class="callout__title">实例指纹字段已记录；六要素尚缺负载并发度</p>
              <p>
                版本、buffer pool、flush method、io capacity、磁盘已采集；本次 workloadImpact 为空或负载指纹不完整，
                并发度未采集——不声称「六要素完整」，也不给出带指纹前提的 QPS 性能结论。
              </p>
            </div>
          </div>

          <dl v-if="clone" class="dgrid dgrid--quiet" style="margin-top: 28px" v-reveal>
            <div class="ditem">
              <dt>克隆模式 / 行数</dt>
              <dd>{{ clone.mode }} · {{ fmtInt(clone.rowsCloned) }} 行</dd>
            </div>
            <div class="ditem">
              <dt>数据 / 索引</dt>
              <dd class="num">{{ fmtBytes(clone.dataBytes) }} / {{ fmtBytes(clone.indexBytes) }}</dd>
            </div>
            <div class="ditem">
              <dt>表 / buffer pool</dt>
              <dd class="num">{{ fmtRatioPct(clone.tableToPoolRatio) }}</dd>
            </div>
            <div class="ditem">
              <dt>克隆耗时（总 / 物理 / 准备 / 校验）</dt>
              <dd class="num">
                {{ fmtMs(clone.durationMs) }} / {{ fmtMs(clone.physicalCloneMs) }} / {{ fmtMs(clone.datadirPrepareMs) }} / {{ fmtMs(clone.verifyMs) }}
              </dd>
            </div>
            <div class="ditem">
              <dt>物理克隆字节</dt>
              <dd class="num">{{ fmtBytes(clone.physicalCloneBytes) }}</dd>
            </div>
            <div class="ditem">
              <dt>请求 / 实际方式</dt>
              <dd>{{ clone.requestedMethod }} → {{ clone.actualMethod }}<span v-if="clone.fallbackReason">（{{ clone.fallbackReason }}）</span></dd>
            </div>
          </dl>

          <div
            v-if="clone?.verify"
            class="callout"
            :class="clone.verify.countMatch && clone.verify.checksumMatch ? 'callout--ok callout--quiet' : 'callout--fail'"
            style="margin-top: 18px"
            v-reveal
          >
            <Icon :name="clone.verify.countMatch && clone.verify.checksumMatch ? 'check' : 'warning'" />
            <div>
              <p class="callout__title">克隆校验</p>
              <p>
                COUNT {{ clone.verify.countMatch ? '一致' : '不一致' }} · CHECKSUM
                {{ clone.verify.checksumMatch ? '一致' : '不一致' }}；校验耗时 {{ fmtMs(clone.verifyMs) }}。
              </p>
            </div>
          </div>

          <div class="block-grid" style="margin-top: 24px" v-reveal>
            <EvidenceBlock
              v-if="report.fingerprint?.sha256"
              title="报告指纹 · sha256"
              :text="report.fingerprint.sha256"
              icon="lock"
              tight
            />
            <EvidenceBlock
              v-if="report.fingerprint?.reproduceCommand"
              title="复现命令 · fingerprint.reproduceCommand"
              :text="report.fingerprint.reproduceCommand"
              icon="flask"
              tight
            />
            <div class="btn-row">
              <CopyButton :text="report.markdown ?? ''" label="复制完整 Markdown 报告" />
              <button type="button" class="btn" @click="downloadMarkdown">
                <Icon name="download" :size="14" />下载 {{ runCode }}-report.md
              </button>
            </div>
          </div>
      </div>
    </section>

    <footer class="site-footer">
      <div class="shell site-footer__grid">
        <div>
          <p class="site-footer__brand">
            <BrandMark :size="20" class="site-footer__mark" />
            <span class="site-footer__zh">朴数</span>
            <span class="site-footer__en" translate="no">Purdat</span>
          </p>
          <p>
            一次性 MySQL <span class="num">{{ env?.mysqlVersion ?? '版本未采集' }}</span> 容器 + 本次临时数据卷，CLONE 物理克隆隔离演练；不连接、不操作真实业务库。本页为
            GET /api/runs/{runCode} 的只读渲染，不改变后端 API 契约。
          </p>
        </div>
        <div class="site-footer__meta">
          <span translate="no">{{ report.schemaVersion ?? 'schema 0.1' }}</span>
          <span translate="no">{{ report.runCode ?? runCode }}</span>
          <span>构建：Vue 3 + TypeScript + Vite · 自绘 SVG 图表</span>
        </div>
      </div>
    </footer>
  </template>
</template>
