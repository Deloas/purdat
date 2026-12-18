<script setup lang="ts">
/**
 * VS-8 重复测量汇总。
 *
 * 两条视觉分区必须严格分开，禁止把汇总值伪装成实测：
 *  1. 各轮原始观测（单次实测，每轮一行，runCode 可点进子 run 报告）；
 *  2. 汇总统计（中位数/min/max/极差/样本标准差，全部由第 1 区真实值计算）。
 *
 * 不可比（指纹漂移）时不渲染统计区；n<3 的指标不渲染离散度数字，只给「不评估」。
 * 本组件不持有任何历史 run 数值，全部绑定 props。
 */
import { computed } from 'vue'
import type { RepeatMeasurement, RepeatAttempt, RepeatMetricStat } from '../types'
import StatusPill from './StatusPill.vue'
import Icon from './Icon.vue'
import { fmt1, fmt2, fmtInt, fmtMs, fmtMeasuredAt } from '../lib/format'

const props = defineProps<{ rm: RepeatMeasurement }>()

/** 与后端 RepeatAggregator 的指标键对齐；标签仅用于展示。 */
const METRIC_LABELS: Record<string, string> = {
  dropPct: 'QPS 跌幅 (%)',
  baselineQps: '基线 QPS',
  troughQps: '谷底 QPS',
  recoverySeconds: '恢复用时 (s)',
  ddlWaitedClientMs: 'DDL 客户端等待 (ms)',
  peakMdlPending: 'MDL 峰值排队',
  peakLockWaits: '锁等待峰值',
  statementElapsedClientMs: '语句客户端耗时 (ms)',
  wallDurationMs: '单轮总耗时 (ms)',
}

/** 原始观测表的列顺序与取值键（wall 取 attempt 级字段，不在 metrics 内）。 */
const RAW_COLUMNS: { key: string; label: string; kind: 'pct' | 'qps' | 'seconds' | 'ms' | 'int' }[] = [
  { key: 'dropPct', label: '跌幅 %', kind: 'pct' },
  { key: 'baselineQps', label: '基线 QPS', kind: 'qps' },
  { key: 'troughQps', label: '谷底 QPS', kind: 'qps' },
  { key: 'recoverySeconds', label: '恢复 s', kind: 'seconds' },
  { key: 'ddlWaitedClientMs', label: 'DDL 等待 ms', kind: 'ms' },
  { key: 'peakMdlPending', label: 'MDL 峰值', kind: 'int' },
  { key: 'wallDurationMs', label: '单轮耗时', kind: 'ms' },
]

const comparable = computed(() => props.rm.comparabilityStatus === 'COMPARABLE')

/** 统计行按后端 stats 顺序输出；标签缺失时退回键名，保证新指标也能显示。 */
const statRows = computed<{ key: string; label: string; stat: RepeatMetricStat }[]>(() => {
  const stats = props.rm.stats
  if (!stats || !comparable.value) return []
  return Object.entries(stats).map(([key, stat]) => ({
    key,
    label: METRIC_LABELS[key] ?? key,
    stat,
  }))
})

function attemptMetric(a: RepeatAttempt, key: string): number | null {
  if (key === 'wallDurationMs') return a.wallDurationMs ?? null
  const v = a.metrics?.[key]
  return v === undefined ? null : v
}

function fmtByKind(v: number | null | undefined, kind: string): string {
  if (v === null || v === undefined) return '—'
  switch (kind) {
    case 'pct':
      return fmt1(v)
    case 'qps':
      return fmt2(v)
    case 'seconds':
      return fmt1(v)
    case 'ms':
      return fmtMs(v)
    case 'int':
      return fmtInt(v)
    default:
      return fmt2(v)
  }
}

/** 汇总统计单元格：中位数/极值按指标自身量纲格式化。 */
function fmtStat(v: number | null | undefined, key: string): string {
  if (v === null || v === undefined) return '—'
  if (key === 'dropPct' || key === 'recoverySeconds') return fmt1(v)
  if (key.endsWith('Ms')) return fmtInt(v)
  if (key.startsWith('peak')) return fmtInt(v)
  return fmt2(v)
}

function statusTone(status: string | null | undefined): 'solid-ok' | 'solid-fail' | 'unknown' {
  if (status === 'SUCCEEDED') return 'solid-ok'
  if (status === 'FAILED' || status === 'TIMEOUT') return 'solid-fail'
  return 'unknown'
}

function shortHash(h: string | null | undefined): string {
  return h ? h.slice(0, 12) : '—'
}
</script>

<template>
  <div class="repeat">
    <!-- VS-9 批次身份与测量窗口：三次重复锚定为同一批次内的连续测量 -->
    <div class="repeat__scope">
      <dl class="repeat__scope-grid">
        <div>
          <dt>批次标识（父 runCode）</dt>
          <dd class="mono break-anywhere">{{ rm.batchId ?? '—' }}</dd>
        </div>
        <div>
          <dt>批次测量窗口</dt>
          <dd class="num">
            {{ fmtMeasuredAt(rm.batchStartedAt, rm.zoneId) }}
            <span class="repeat__scope-arrow">→</span>
            {{ fmtMeasuredAt(rm.batchFinishedAt, rm.zoneId) }}
          </dd>
        </div>
        <div>
          <dt>时区</dt>
          <dd>{{ rm.zoneId ?? '未记录' }}</dd>
        </div>
      </dl>
      <div v-if="rm.comparabilityNotice" class="callout callout--warn repeat__scope-notice">
        <Icon name="info" />
        <p>{{ rm.comparabilityNotice }}</p>
      </div>
    </div>

    <!-- 顶层计数与可比性 -->
    <div class="repeat__meta">
      <dl class="dgrid dgrid--4 dgrid--quiet">
        <div class="ditem">
          <dt>请求轮数</dt>
          <dd class="dstat num">{{ rm.requestedRepeats }}</dd>
        </div>
        <div class="ditem">
          <dt>已执行轮数</dt>
          <dd class="dstat num">{{ rm.completedRepeats }}</dd>
        </div>
        <div class="ditem">
          <dt>有效样本 n</dt>
          <dd class="dstat num">{{ rm.sampleCount }}</dd>
        </div>
        <div class="ditem">
          <dt>跨轮指纹</dt>
          <dd class="dstat">
            <StatusPill :tone="comparable ? 'ok' : 'unknown'" :dashed="!comparable">
              {{ comparable ? '可比' : '不可比' }}
            </StatusPill>
          </dd>
        </div>
      </dl>
    </div>

    <!-- 不可比：明确原因，不渲染统计合并 -->
    <div v-if="!comparable" class="callout callout--warn repeat__callout">
      <div>
        <p class="callout__title">跨重复测量指纹不一致，本组结果标记为不可比，不做汇总合并</p>
        <ul v-if="rm.incomparableReasons?.length" class="repeat__reasons">
          <li v-for="(reason, i) in rm.incomparableReasons" :key="i" class="mono">{{ reason }}</li>
        </ul>
      </div>
    </div>

    <p v-if="rm.statisticBasis" class="repeat__basis muted">{{ rm.statisticBasis }}</p>

    <!-- 第 1 区：各轮原始观测（单次实测） -->
    <div class="repeat__block">
      <h3 class="repeat__h">各轮原始观测<span class="repeat__tag">单次实测 · 非汇总值</span></h3>
      <div class="table-scroll">
        <table class="data-table">
          <thead>
            <tr>
              <th scope="col">轮次</th>
              <th scope="col">子 run</th>
              <th scope="col">状态</th>
              <th scope="col">测量时刻</th>
              <th v-for="col in RAW_COLUMNS" :key="col.key" scope="col" class="is-num">{{ col.label }}</th>
              <th scope="col">克隆方式</th>
              <th scope="col">报告指纹</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="a in rm.attempts ?? []" :key="a.runCode ?? a.index">
              <td class="mono is-num">R{{ a.index }}</td>
              <td class="mono">
                <router-link v-if="a.runCode" :to="`/runs/${a.runCode}`">{{ a.runCode }}</router-link>
                <span v-else>—</span>
              </td>
              <td>
                <StatusPill :tone="statusTone(a.status)" :dashed="statusTone(a.status) === 'unknown'">
                  {{ a.status ?? '—' }}
                </StatusPill>
                <span v-if="a.errorCode" class="repeat__errcode mono">{{ a.errorCode }}</span>
              </td>
              <td class="repeat__time tnum">{{ fmtMeasuredAt(a.measuredAt) }}</td>
              <td v-for="col in RAW_COLUMNS" :key="col.key" class="is-num tnum">
                {{ fmtByKind(attemptMetric(a, col.key), col.kind) }}
              </td>
              <td>{{ a.cloneMethod ?? '—' }}</td>
              <td class="mono" :title="a.fingerprintSha256 ?? ''">{{ shortHash(a.fingerprintSha256) }}</td>
            </tr>
          </tbody>
        </table>
      </div>
    </div>

    <!-- 第 2 区：汇总统计（计算值）；不可比时后端 stats=null，整块不渲染 -->
    <div v-if="comparable && statRows.length" class="repeat__block">
      <h3 class="repeat__h">汇总统计<span class="repeat__tag repeat__tag--calc">计算值 · 非任何一次实测</span></h3>
      <div class="table-scroll">
        <table class="data-table">
          <thead>
            <tr>
              <th scope="col">指标</th>
              <th scope="col" class="is-num">n</th>
              <th scope="col" class="is-num">中位数</th>
              <th scope="col" class="is-num">最小</th>
              <th scope="col" class="is-num">最大</th>
              <th scope="col" class="is-num">极差</th>
              <th scope="col" class="is-num">样本标准差</th>
              <th scope="col">说明</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="row in statRows" :key="row.key">
              <td>{{ row.label }}</td>
              <td class="is-num tnum">{{ row.stat.n }}</td>
              <td class="is-num tnum"><strong>{{ fmtStat(row.stat.median, row.key) }}</strong></td>
              <td class="is-num tnum">{{ fmtStat(row.stat.min, row.key) }}</td>
              <td class="is-num tnum">{{ fmtStat(row.stat.max, row.key) }}</td>
              <td class="is-num tnum">
                {{ row.stat.dispersionAssessed ? fmtStat(row.stat.range, row.key) : '不评估' }}
              </td>
              <td class="is-num tnum">
                {{ row.stat.dispersionAssessed ? fmtStat(row.stat.sampleStddev, row.key) : '不评估' }}
              </td>
              <td class="repeat__note">{{ row.stat.note ?? (row.stat.dispersionAssessed ? 'n≥3，离散度已评估' : '样本不足 n<3') }}</td>
            </tr>
          </tbody>
        </table>
      </div>
      <p class="repeat__foot muted">
        极差 = 最大值 − 最小值；样本标准差分母为 n−1。n&lt;3 时按协议不输出离散度结论，仅保留中位数与区间。
      </p>
    </div>
  </div>
</template>

<style scoped>
.repeat__meta {
  margin-bottom: 18px;
}

/* VS-9 批次身份条 */
.repeat__scope {
  margin: 0 0 18px;
  padding: 14px 16px 12px;
  border: 1px solid var(--rule);
  border-left: 3px solid #c9a24b;
  border-radius: var(--r-md);
  background: var(--paper-raised);
}

.repeat__scope-grid {
  display: grid;
  grid-template-columns: minmax(0, 1.1fr) minmax(0, 1.4fr) minmax(0, 0.5fr);
  gap: 10px 24px;
  margin: 0 0 10px;
}

.repeat__scope-grid dt {
  font-size: 11px;
  letter-spacing: 0.06em;
  color: var(--ink-3);
  margin-bottom: 3px;
}

.repeat__scope-grid dd {
  margin: 0;
  font-size: 13px;
  line-height: 1.6;
}

.repeat__scope-arrow {
  color: var(--ink-4);
  margin: 0 4px;
}

.repeat__scope-notice {
  margin: 0;
  font-size: 12.5px;
}

.repeat__time {
  white-space: nowrap;
  font-size: 12px;
  color: var(--ink-2);
}

@media (max-width: 900px) {
  .repeat__scope-grid {
    grid-template-columns: 1fr;
  }
}

.repeat__callout {
  margin: 0 0 16px;
}

.repeat__reasons {
  margin: 8px 0 0;
  padding-left: 18px;
  display: grid;
  gap: 4px;
  font-size: 12px;
}

.repeat__basis {
  margin: 0 0 22px;
  font-size: 12.5px;
  line-height: 1.7;
}

.repeat__block {
  margin-top: 24px;
}

.repeat__h {
  display: flex;
  align-items: center;
  gap: 10px;
  font-size: 15px;
  margin: 0 0 10px;
}

.repeat__tag {
  font-size: 11px;
  font-weight: 500;
  letter-spacing: 0.04em;
  color: var(--ink-3);
  border: 1px solid var(--line);
  border-radius: 999px;
  padding: 2px 10px;
  white-space: nowrap;
}

.repeat__tag--calc {
  color: var(--ochre-ink, var(--accent-ink, var(--ink-2)));
  border-color: var(--accent-line, var(--line));
}

.repeat__errcode {
  display: block;
  margin-top: 4px;
  font-size: 11px;
  color: var(--fail-ink, var(--ink-3));
}

.repeat__note {
  font-size: 12px;
  color: var(--ink-3);
  max-width: 260px;
}

.repeat__foot {
  margin: 10px 2px 0;
  font-size: 12px;
}
</style>
