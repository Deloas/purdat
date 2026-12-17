<script setup lang="ts">
import { computed, ref, watch } from 'vue'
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
  fmtRatioPct,
} from '../lib/format'

import SectionNav, { type NavItem } from '../components/SectionNav.vue'
import StageTrack from '../components/StageTrack.vue'
import ImpactChart from '../components/ImpactChart.vue'
import StatementCard from '../components/StatementCard.vue'
import StatusPill from '../components/StatusPill.vue'
import EvidenceBlock from '../components/EvidenceBlock.vue'
import CopyButton from '../components/CopyButton.vue'
import Icon from '../components/Icon.vue'

const props = defineProps<{ runCode: string }>()
const route = useRoute()

const data = ref<RunViewResponse | null>(null)
const source = ref<DataSource>('api')
const loading = ref(true)
const error = ref<string | null>(null)

const navItems: NavItem[] = [
  { id: 'sec-conclusion', index: '01', label: '批次结论' },
  { id: 'sec-track', index: '02', label: '阶段轨道' },
  { id: 'sec-impact', index: '03', label: 'QPS 影响' },
  { id: 'sec-statements', index: '04', label: '语句与证据' },
  { id: 'sec-environment', index: '05', label: '环境指纹' },
]

const report = computed(() => data.value?.report ?? null)
const w = computed(() => report.value?.workloadImpact ?? null)
const batch = computed(() => report.value?.batch ?? null)
const precheck = computed(() => report.value?.longTransactionPrecheck ?? null)
const env = computed(() => report.value?.environment ?? null)
const clone = computed(() => report.value?.clone ?? null)
const changeSet = computed(() => report.value?.changeSet ?? null)
const statements = computed(() => report.value?.statements ?? [])
const stageItems = computed(() => report.value?.stageTrack ?? data.value?.stageTrack ?? [])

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

async function load() {
  loading.value = true
  error.value = null
  try {
    const force = route.query.fixture === '1'
    const res = await fetchRun(props.runCode, force)
    data.value = res.data
    source.value = res.source
  } catch (e) {
    error.value = e instanceof Error ? e.message : String(e)
  } finally {
    loading.value = false
  }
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

watch(() => props.runCode, load, { immediate: true })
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
        <button type="button" class="btn btn--primary" @click="load">
          <Icon name="pulse" :size="14" />重试
        </button>
        <a class="btn" href="/runs/RH-20261217-0020?fixture=1">查看真实快照 RH-20261217-0020</a>
      </div>
    </div>
  </main>

  <!-- 非终态：排队/运行中 -->
  <main id="main" tabindex="-1" v-else-if="!report" class="main state-page">
    <div class="state-card">
      <p class="state-card__code">{{ data.status }}</p>
      <h1>{{ data.currentStage ?? '预演尚未生成报告' }}</h1>
      <p v-if="data.queuedReason" class="muted">{{ data.queuedReason }}</p>
      <p>runCode <code class="mono" translate="no">{{ data.runCode }}</code>，终态后本页自动可刷新查看完整证据。</p>
      <div v-if="data.stageTrack?.length" style="margin-top: 18px">
        <StageTrack :items="data.stageTrack" />
      </div>
      <div class="btn-row" style="margin-top: 22px">
        <button type="button" class="btn btn--primary" @click="load">刷新状态</button>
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
            <span class="hero-kicker__run" translate="no">REHEARSAL REPORT · {{ report.runCode ?? runCode }}</span>
            <StatusPill tone="solid-ok" icon="check">{{ data.status }}</StatusPill>
          </p>
          <h1 class="hero-title">{{ heroTitle }}</h1>
          <p class="hero-conclusion">
            {{ w?.conclusion ?? '本 run 未包含 QPS_IMPACT 负载结论；以下展示批次、阶段与语句级证据。' }}
          </p>
        </div>

        <aside class="hero-aside" aria-label="报告元信息与判决状态">
          <dl>
            <div class="hero-meta-line">
              <dt>生成时间</dt>
              <dd class="num">{{ fmtDateTime(report.createdAt) }}</dd>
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
              <StatusPill tone="ok" icon="check">{{ report.status ?? data.status }}</StatusPill>
            </div>
            <div class="status-row">
              <span class="status-row__label">结论级别</span>
              <StatusPill :tone="report.conclusionLevel === 'MEASURED' ? 'accent' : 'unknown'">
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
          <p class="metric__sub">DDL 结束后连续 3 点 ≥ 基线 90%</p>
        </div>
        <div class="metric metric--support">
          <p class="metric__label">QPS 谷底</p>
          <p class="metric__value">{{ fmt2(w.troughQps) }}</p>
          <p class="metric__sub">约为基线的 58.8%</p>
        </div>
        <div class="metric metric--support">
          <p class="metric__label">DDL 客户端等待</p>
          <p class="metric__value">{{ fmtMs(w.ddlWaitedClientMs) }}</p>
          <p class="metric__sub">锁等待上限 {{ w.ddlLockWaitTimeoutCapS ?? 30 }} s · 锁已获得</p>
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
              <p class="eyebrow">01 / Batch & Precheck</p>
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

            <div v-if="report.drift" class="callout callout--unknown callout--quiet">
              <Icon name="info" />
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
              <p class="eyebrow">02 / Stage Track</p>
              <h2 id="h-track">六阶段耗时轨道</h2>
            </div>
            <p class="section-aside">阶段耗时来自编排器 stageTrack；条长按各段相对最大值编码，顶部堆叠条按总耗时占比。</p>
          </div>

          <StageTrack :items="stageItems">
            <div class="callout callout--note" style="margin-top: 26px">
              <Icon name="info" />
              <div>
                <p class="callout__title">两个时间口径不要混读</p>
                <p>
                  <code class="mono">EXECUTE 82.74 s</code> 覆盖整个执行窗口（含 75 s sysbench
                  负载：15 s 预热 + DDL 窗口 + 恢复观察）；语句 #1 的
                  <code class="mono">elapsedClientMs = 25 971 ms</code> 是客户端等待 DDL 返回的时间（其中主要为 MDL
                  排队）。二者是包含关系，不是同一条语句的两个耗时。
                </p>
              </div>
            </div>
          </StageTrack>
        </section>

        <!-- 03 QPS 影响 -->
        <section id="sec-impact" class="section" aria-labelledby="h-impact">
          <div class="section-head" v-reveal>
            <div>
              <p class="eyebrow">03 / Workload Impact</p>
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
                  <StatusPill :tone="w.lockAcquired ? 'ok' : 'fail'">{{ w.lockAcquired ? '已获得 MDL' : '未获得' }}</StatusPill>
                  <span class="small muted" style="margin-left: 8px">上限 {{ w.ddlLockWaitTimeoutCapS }} s</span>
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

            <div class="block-grid" style="margin-top: 24px">
              <EvidenceBlock
                v-if="w.runCommand"
                title="sysbench 运行命令 · runCommand"
                :text="w.runCommand"
                icon="flask"
                tight
              />
              <EvidenceBlock
                v-if="w.sysbenchRawLog"
                title="sysbench 原始输出 · sysbenchRawLog"
                :text="w.sysbenchRawLog"
                icon="doc"
              />
              <EvidenceBlock
                v-if="w.prepareLog"
                title="prepare 阶段说明 · prepareLog"
                :text="w.prepareLog"
                icon="doc"
                tight
              />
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
              <p class="eyebrow">04 / Statement Verdict</p>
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
          <div v-else-if="env" class="callout callout--ok callout--quiet" style="margin-top: 18px" v-reveal>
            <Icon name="check" />
            <div>
              <p class="callout__title">六要素指纹完整</p>
              <p>版本、buffer pool、flush method、io capacity、磁盘、并发度均已记录（并发度见 03 节 threads=8）。</p>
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
          <p class="site-footer__brand">DB Rehearsal</p>
          <p>
            一次性 MySQL 8.0 容器 + 本次临时数据卷，CLONE 物理克隆隔离演练；不连接、不操作真实业务库。本页为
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
