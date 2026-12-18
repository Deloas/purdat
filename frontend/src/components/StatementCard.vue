<script setup lang="ts">
import { computed } from 'vue'
import type { StatementRecord } from '../types'
import { fmtMs, fmtBytes } from '../lib/format'
import { algoPillState, rebuiltPillState, probePillState } from '../lib/statusTone'
import StatusPill from './StatusPill.vue'
import EvidenceBlock from './EvidenceBlock.vue'

const props = defineProps<{ stmt: StatementRecord; sqlMode?: string | null }>()

const objectName = computed(() => {
  const o = props.stmt.object
  return [o?.schema, o?.name].filter(Boolean).join('.') || '（对象未解析）'
})

const ddlLabel = computed(() => {
  const map: Record<string, string> = {
    ALTER_OTHER: 'ALTER · 通用/其他变更',
    ADD_INDEX: 'ADD INDEX · 新增索引',
    ADD_FULLTEXT: 'ADD FULLTEXT · 全文索引',
    DROP_INDEX: 'DROP INDEX · 删除索引',
    RENAME_TABLE: 'RENAME · 重命名',
    CREATE_TABLE: 'CREATE TABLE · 建表',
    DROP_TABLE: 'DROP TABLE · 删表',
    TRUNCATE_TABLE: 'TRUNCATE · 清空',
    UNKNOWN: '类型未分类',
  }
  return map[props.stmt.ddlType ?? ''] ?? props.stmt.ddlType ?? 'DDL'
})

const execTone = computed<'ok' | 'fail' | 'unknown' | 'neutral'>(() => {
  switch (props.stmt.execution?.status) {
    case 'APPLIED':
      return 'ok'
    case 'FAILED':
    case 'ERROR':
      return 'fail'
    case 'SKIPPED':
      return 'unknown'
    default:
      return 'neutral'
  }
})

const execIcon = computed(() => (execTone.value === 'ok' ? 'check' : execTone.value === 'fail' ? 'warning' : 'info'))

const judgeTone = computed<'ok' | 'unknown'>(() =>
  props.stmt.reconstruction?.judgementStatus === 'AVAILABLE' ? 'ok' : 'unknown',
)

// VS-8：胶囊 tone/虚线统一由纯函数按真实状态推导，禁止硬编码 unknown 虚框
const algoPill = computed(() => algoPillState(props.stmt.reconstruction))
const rebuiltPill = computed(() => rebuiltPillState(props.stmt.reconstruction))

const tableIdText = computed(() => {
  const t = props.stmt.reconstruction?.tableId
  if (!t?.before || !t?.after) return null
  return `${t.before} → ${t.after}`
})

const probes = computed(() => {
  const p = props.stmt.reconstruction?.probe
  return [
    { key: 'instant', name: 'ALGORITHM=INSTANT', step: p?.instant, pill: probePillState(p?.instant) },
    { key: 'inplace', name: 'ALGORITHM=INPLACE, LOCK=NONE', step: p?.inplaceLockNone, pill: probePillState(p?.inplaceLockNone) },
    { key: 'copy', name: 'ALGORITHM=COPY', step: p?.copy, pill: probePillState(p?.copy) },
  ]
})

/**
 * DDL 目标线程的 performance_schema stage 证据序列（StageEvidenceWatcher 旁路高频轮询
 * 累积 + history_long 合并去重）。只读收敛为非空字符串；为空时不渲染序列块，
 * 「算法细分」的不可用结论由 unavailableReasons 在重建判决内诚实表达。
 */
const stageEvents = computed<string[]>(() => {
  const raw = props.stmt.reconstruction?.stageEvents
  return Array.isArray(raw) ? raw.filter((e): e is string => typeof e === 'string' && e.length > 0) : []
})

const reversible = computed(() => props.stmt.reversibility)
const binlog = computed(() => props.stmt.binlog)
const perfNull = computed(() => props.stmt.performance?.qpsAvg == null)
</script>

<template>
  <article class="statement" v-reveal>
    <div class="stmt-head">
      <div class="stmt-seq" aria-hidden="true">{{ String(stmt.seq).padStart(2, '0') }}</div>
      <div class="stmt-head__main">
        <h3 class="stmt-title">
          <span class="break-anywhere">{{ objectName }}</span>
          <span class="stmt-type" translate="no">{{ ddlLabel }}</span>
          <StatusPill :tone="execTone" :icon="execIcon">{{ stmt.execution?.status ?? '无执行记录' }}</StatusPill>
        </h3>
      </div>
    </div>

    <EvidenceBlock class="stmt-sql" title="原始 SQL · rawSql" :text="stmt.rawSql" icon="doc" />

    <div class="verdict-grid">
      <!-- 执行事实 -->
      <section class="verdict-block" aria-label="执行事实">
        <div class="verdict-block__head">
          <span class="verdict-block__title">执行事实</span>
          <StatusPill :tone="execTone">{{ stmt.execution?.status ?? '—' }}</StatusPill>
        </div>
        <dl>
          <div class="verdict-line">
            <dt>客户端耗时</dt>
            <dd class="num">{{ fmtMs(stmt.execution?.elapsedClientMs) }}</dd>
          </div>
          <div class="verdict-line">
            <dt>锁等待超时上限</dt>
            <dd class="num">{{ stmt.execution?.lockWaitTimeoutS ?? '—' }} s</dd>
          </div>
          <div class="verdict-line">
            <dt>errno</dt>
            <dd class="is-mono">{{ stmt.execution?.errno ?? '无' }}</dd>
          </div>
          <div class="verdict-line">
            <dt>SQLSTATE</dt>
            <dd class="is-mono">{{ stmt.execution?.sqlstate ?? '无' }}</dd>
          </div>
        </dl>
        <p v-if="stmt.execution?.errorMessageRaw" class="chain__msg" style="margin-top: 12px">
          {{ stmt.execution.errorMessageRaw }}
        </p>
      </section>

      <!-- 重建判决：双行诚实拆分 -->
      <section class="verdict-block" aria-label="重建与算法判决">
        <div class="verdict-block__head">
          <span class="verdict-block__title">重建判决</span>
          <StatusPill :tone="judgeTone" :dashed="judgeTone === 'unknown'">
            {{ stmt.reconstruction?.judgementStatus ?? '判定不可用' }}
          </StatusPill>
        </div>
        <dl>
          <div class="verdict-line">
            <dt>是否重建</dt>
            <dd>
              <StatusPill :tone="rebuiltPill.tone" :dashed="rebuiltPill.dashed">
                {{ rebuiltPill.text }}
              </StatusPill>
            </dd>
          </div>
          <div class="verdict-line">
            <dt>TABLE_ID</dt>
            <dd class="is-mono">{{ tableIdText ?? '未采集' }}</dd>
          </div>
          <div class="verdict-line">
            <dt>算法细分</dt>
            <dd>
              <StatusPill :tone="algoPill.tone" :dashed="algoPill.dashed">
                {{ algoPill.text }}
              </StatusPill>
            </dd>
          </div>
        </dl>

        <div v-if="stmt.reconstruction?.unavailableReasons?.length" class="reason-list">
          <div v-for="(r, i) in stmt.reconstruction.unavailableReasons" :key="i" class="reason-item">
            <span class="reason-item__code" translate="no">{{ r.code }}</span>
            <span class="reason-item__msg">{{ r.message }}</span>
            <span class="reason-item__ref" translate="no">evidence: {{ r.evidenceRef }}</span>
          </div>
        </div>

        <p class="t-foot stmt-discipline">
          判决纪律（H3）：TABLE_ID 变化只能表述为「表被重建了」；在缺少 stage 序列时，不得据此判定 COPY 或
          INPLACE。算法结论只来自 stage 序列与下方探针返回的 errno、服务端 message。
        </p>
      </section>

      <!-- Stage 证据序列：算法细分（COPY / INPLACE_REBUILD）的直接观测证据，默认收起，展开后逐条完整呈现 -->
      <section
        v-if="stageEvents.length"
        class="verdict-block verdict-block--full"
        aria-label="Stage 证据序列"
      >
        <div class="verdict-block__head">
          <span class="verdict-block__title">Stage 证据序列 · performance_schema stages</span>
          <span class="small muted">按 EVENT_ID 累积去重；同名 stage 可能对应不同事件，逐条保留</span>
        </div>
        <details class="log-details stage-seq">
          <summary>
            <svg class="chev" viewBox="0 0 16 16" fill="none" stroke="currentColor" stroke-width="1.5" aria-hidden="true">
              <path d="M6 4l4 4-4 4" stroke-linecap="round" stroke-linejoin="round" />
            </svg>
            展开完整 stage 序列（{{ stageEvents.length }} 条）
          </summary>
          <ol class="stage-seq__list">
            <li v-for="(event, idx) in stageEvents" :key="`stage-event-${idx}`" class="stage-seq__item">
              <span class="stage-seq__idx num">{{ String(idx + 1).padStart(2, '0') }}</span>
              <code class="stage-seq__name" translate="no">{{ event }}</code>
            </li>
          </ol>
          <p class="t-foot stage-seq__note">
            采集口径：DDL 执行期间由独立旁路连接按固定高频间隔轮询目标 THREAD_ID 的
            events_stages_current / events_stages_history，按 EVENT_ID 累积，并在 DDL 返回后立即收口、
            再与 events_stages_history_long 合并去重；轮询间隔以后端配置
            app.execution.stage-poll-interval-ms 为准。
          </p>
        </details>
      </section>

      <!-- 探测阶梯证据链 -->
      <section class="verdict-block verdict-block--full" aria-label="算法探针证据链">
        <div class="verdict-block__head">
          <span class="verdict-block__title">探测阶梯 · ALGORITHM 探针实测</span>
          <span class="small muted">先 INSTANT，再 INPLACE/LOCK=NONE，最后 COPY；errno 1845 解析 message 中的 Try 建议</span>
        </div>
        <div class="chain">
          <div
            v-for="probe in probes"
            :key="probe.key"
            class="chain__item"
            :class="probe.step?.supported === true
              ? 'chain__item--ok'
              : probe.step?.supported === false
                ? 'chain__item--off'
                : 'chain__item--unknown'"
          >
            <div class="chain__head">
              <span class="chain__name" translate="no">{{ probe.name }}</span>
              <StatusPill :tone="probe.pill.tone" :dashed="probe.pill.dashed">
                {{ probe.pill.text
                }}{{ probe.step?.supported === false && probe.step?.errno != null
                  ? ` · errno ${probe.step.errno}`
                  : '' }}
              </StatusPill>
            </div>
            <p v-if="probe.step?.message" class="chain__msg">{{ probe.step.message }}</p>
            <p v-else-if="probe.step?.supported" class="chain__msg">探针执行成功，服务端未返回错误。</p>
            <p v-else class="chain__msg">未采集到探针结果。</p>
          </div>
        </div>
      </section>

      <!-- Binlog 证据 -->
      <section class="verdict-block" aria-label="Binlog 证据">
        <div class="verdict-block__head">
          <span class="verdict-block__title">Binlog 证据</span>
        </div>
        <dl>
          <div class="verdict-line">
            <dt>DDL 自身字节</dt>
            <dd class="num">{{ fmtBytes(binlog?.ddlSelfBytes) }}</dd>
          </div>
          <div class="verdict-line">
            <dt>并发 DML 字节</dt>
            <dd class="num">{{ binlog?.concurrentDmlBytes == null ? '未采集' : fmtBytes(binlog.concurrentDmlBytes) }}</dd>
          </div>
          <div class="verdict-line">
            <dt>位点 Before</dt>
            <dd class="is-mono break-anywhere">{{ binlog?.positionBefore ?? '—' }}</dd>
          </div>
          <div class="verdict-line">
            <dt>位点 After</dt>
            <dd class="is-mono break-anywhere">{{ binlog?.positionAfter ?? '—' }}</dd>
          </div>
        </dl>
      </section>

      <!-- 可逆性 + sql_mode 绑定 -->
      <section class="verdict-block" aria-label="可逆性与 sql_mode 绑定">
        <div class="verdict-block__head">
          <span class="verdict-block__title">可逆性与数据损失</span>
          <StatusPill :tone="reversible?.reversible ? 'ok' : reversible?.reversible === false ? 'fail' : 'unknown'">
            {{ reversible?.clazz ?? '未评级' }}
          </StatusPill>
        </div>
        <dl>
          <div class="verdict-line">
            <dt>是否可逆</dt>
            <dd>{{ reversible?.reversible == null ? '未评估' : reversible.reversible ? '可逆' : '不可逆 / 需备份恢复' }}</dd>
          </div>
          <div class="verdict-line">
            <dt>截断行数估计</dt>
            <dd class="num">{{ reversible?.truncatedRowsEstimate == null ? '无截断风险证据' : reversible.truncatedRowsEstimate }}</dd>
          </div>
        </dl>
        <ul v-if="reversible?.warnings?.length" class="caveat-list">
          <li v-for="(w, i) in reversible.warnings" :key="i">{{ w }}</li>
        </ul>
        <details class="log-details" style="margin-top: 14px">
          <summary>
            <svg class="chev" viewBox="0 0 16 16" fill="none" stroke="currentColor" stroke-width="1.5" aria-hidden="true">
              <path d="M6 4l4 4-4 4" stroke-linecap="round" stroke-linejoin="round" />
            </svg>
            结论绑定的会话 sql_mode（AGENTS 规则 4）
          </summary>
          <div class="evidence" style="border-radius: 0">
            <pre class="evidence__body evidence__body--tight">{{ sqlMode || '（响应中缺少 sql_mode；此时不得给出「安全失败/可逆」的确定结论）' }}</pre>
          </div>
        </details>
      </section>
    </div>

    <div v-if="perfNull" class="callout callout--unknown callout--quiet" style="margin-top: 20px">
      <svg class="icon" viewBox="0 0 16 16" fill="none" stroke="currentColor" stroke-width="1.5" aria-hidden="true">
        <path d="M8 3.2 14.6 14H1.4L8 3.2zM8 7.4v3.1m0 2.3v.2" stroke-linecap="round" stroke-linejoin="round" />
      </svg>
      <div>
        <p class="callout__title">语句级性能字段未回填</p>
        <p>
          <code class="mono">performance.qpsAvg / qpsMin / p99Ms = null</code
          >；本语句的性能结论以「QPS 影响」节的秒级负载数据与 workload 指纹为准，不用空字段伪造语句级数字。
        </p>
      </div>
    </div>
  </article>
</template>
